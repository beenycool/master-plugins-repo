package gg.guab.items;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import gg.guab.core.HudChannel;
import io.papermc.paper.entity.PlayerPostEffects;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Finished-drink handling. Pints normally drink through the server-side manual
 * path so the client never enters a sustained use state; a legacy pint that
 * still carries CONSUMABLE arrives here through {@link PlayerItemConsumeEvent}.
 *
 * <p>Chat stays quiet: a pint never prints two lines. The occasional flavour
 * line is a single action-bar toast, and the Baileys and Lime is a 1.5s
 * sequence rather than a paragraph.</p>
 */
public final class BeerDrinkListener implements Listener {

    /** Only one in five pints says anything at all. */
    private static final int FLAVOUR_CHANCE = 20;
    private static final Key INVERT = Key.key("minecraft:invert");

    private final GuabItemsPlugin plugin;
    private final Set<UUID> lethalDeaths = new HashSet<>();
    private final Set<UUID> inverted = new HashSet<>();
    private final Set<BukkitTask> baileysTasks = new HashSet<>();

    public BeerDrinkListener(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Cancel the cursed-pint sequence and restore every inverted screen. */
    public void stop() {
        for (BukkitTask task : new ArrayList<>(baileysTasks)) {
            task.cancel();
        }
        baileysTasks.clear();
        for (UUID id : new ArrayList<>(inverted)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                invert(player, false);
            }
        }
        inverted.clear();
        lethalDeaths.clear();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (plugin.items().isMilk(item)) {
            handleMilk(event);
            return;
        }
        if (plugin.items().typeOf(item) != ItemType.BEER) {
            return;
        }
        handleBeer(event);
    }

    private void handleMilk(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (!player.hasPermission("guab.pub.use")) {
            event.setCancelled(true);
            return;
        }
        plugin.pub().soberUp(player);
        actionBar(player, Component.text("The milk sobers you up.", NamedTextColor.WHITE));
    }

    private void handleBeer(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.SPECTATOR) {
            event.setCancelled(true);
            return;
        }
        if (!player.hasPermission("guab.pub.use")) {
            event.setCancelled(true);
            actionBar(player, Component.text("You cannot use Guab items.", NamedTextColor.RED));
            return;
        }

        long remaining = plugin.cooldowns().remainingMillis(player.getUniqueId(), ItemType.BEER);
        if (remaining > 0L) {
            event.setCancelled(true);
            syncClientCooldown(player, remaining);
            actionBar(player, Component.text("Beer ready in "
                    + String.format(Locale.ROOT, "%.1f", remaining / 1000.0) + "s",
                    NamedTextColor.GRAY));
            return;
        }

        // Rebuild a hand-edited pint before its brand is read, so the consume
        // event uses the same canonical item the rest of the plugin sees.
        // Component upgrades happen on join/hand/click instead: changing the
        // event item here would have to preserve vanilla's stack decrement.
        ItemStack stack = event.getItem();
        if (plugin.items().needsCanonicalize(stack)) {
            stack = plugin.items().canonicalize(stack);
            event.setItem(stack);
        }
        drink(player, stack);
    }

    /**
     * Server-side drink for a pint the client could not use (no CONSUMABLE).
     * The client never enters Minecraft's item-use state for these, so the
     * plugin has to apply the pint and take one from the hand itself.
     */
    public void manualDrink(Player player, EquipmentSlot hand, ItemStack stack) {
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        ItemStack current = player.getInventory().getItem(hand);
        if (current == null || plugin.items().typeOf(current) != ItemType.BEER) {
            return;
        }
        stack = current;
        if (!player.hasPermission("guab.pub.use")) {
            actionBar(player, Component.text("You cannot use Guab items.", NamedTextColor.RED));
            return;
        }
        long remaining = plugin.cooldowns().remainingMillis(player.getUniqueId(), ItemType.BEER);
        if (remaining > 0L) {
            syncClientCooldown(player, remaining);
            actionBar(player, Component.text("Beer ready in "
                    + String.format(Locale.ROOT, "%.1f", remaining / 1000.0) + "s",
                    NamedTextColor.GRAY));
            return;
        }
        BeerBrand brand = plugin.items().beerBrandOf(stack);
        if (brand == null) {
            brand = plugin.beer().houseBrand();
        }
        consumeOne(player, hand, stack);
        applyDrink(player, brand);
    }

    private void drink(Player player, ItemStack stack) {
        BeerBrand brand = plugin.items().beerBrandOf(stack);
        if (brand == null) {
            brand = plugin.beer().houseBrand();
        }
        applyDrink(player, brand);
    }

    /**
     * Shared finish for both paths: cooldown, the style's extra effects, the
     * drunk meter and the pint feedback. Vanilla has already consumed the item on
     * the vanilla path; the manual path takes one from the hand before calling
     * this.
     */
    private void applyDrink(Player player, BeerBrand brand) {
        BeerStyle style = brand.style();
        long cooldown = plugin.config().beerCooldownMillis();
        plugin.cooldowns().start(player.getUniqueId(), ItemType.BEER, cooldown);
        syncClientCooldown(player, cooldown);

        if (style.lethal()) {
            baileysAndLime(player);
            return;
        }

        // beer.styles.<id>.effects is still an extra list, applied in addition to
        // the built-in signature in beer.effects.
        for (ItemsConfig.BeerEffect effect : style.effects()) {
            player.addPotionEffect(new PotionEffect(effect.type(), effect.durationTicks(),
                    effect.amplifier(), false, true, true));
        }
        plugin.pub().recordDrink(player, brand);
        GuabSounds.play(player, GuabSounds.DRINK_CLINK, 0.8f, 1.0f);
        GuabSounds.play(player, Sound.ENTITY_PLAYER_BURP, SoundCategory.PLAYERS, 0.55f, 0.9f);
        mouthBubbles(player);
        DrunkEffects.pintRing(player);
        if (ThreadLocalRandom.current().nextInt(100) < FLAVOUR_CHANCE) {
            actionBar(player, Component.text(style.randomMessage(), NamedTextColor.GRAY));
        }
    }

    /** A small fizz at the mouth, never a screen-filling fountain. */
    private void mouthBubbles(Player player) {
        var eye = player.getEyeLocation();
        var mouth = eye.clone().add(eye.getDirection().multiply(0.35)).add(0, -0.12, 0);
        player.getWorld().spawnParticle(Particle.BUBBLE_POP, mouth, 6, 0.12, 0.08, 0.12, 0.0);
        player.getWorld().spawnParticle(Particle.SPLASH, mouth, 3, 0.08, 0.04, 0.08, 0.0);
    }

    /**
     * Use the material cooldown, not the item's USE_COOLDOWN component. The
     * client and GrimAC both resolve a glass-bottle cooldown to the same
     * minecraft:glass_bottle group, so the "using item" state is cleared
     * cleanly when a pint is clicked while still cooling down. The legacy
     * guab:beer group is kept in sync too, so a pint that still carries the
     * old USE_COOLDOWN component cannot desync a client that has not been
     * upgraded yet.
     */
    private void syncClientCooldown(Player player, long millis) {
        int ticks = BeerUse.cooldownTicks(millis);
        player.setCooldown(ItemType.BEER.material(), ticks);
        player.setCooldown(Key.key("guab", "beer"), ticks);
    }

    /** Take one pint and leave the configured empty bottle in its place. */
    private void consumeOne(Player player, EquipmentSlot hand, ItemStack stack) {
        int amount = stack.getAmount();
        ItemStack remainder = plugin.config().beerReturnEmptyBottle()
                ? new ItemStack(Material.GLASS_BOTTLE)
                : null;
        if (amount > 1) {
            ItemStack left = stack.clone();
            left.setAmount(amount - 1);
            player.getInventory().setItem(hand, left);
            if (remainder != null) {
                player.getInventory().addItem(remainder).values()
                        .forEach(leftover -> player.getWorld()
                                .dropItemNaturally(player.getLocation(), leftover));
            }
            return;
        }
        player.getInventory().setItem(hand, remainder);
    }

    /**
     * The cursed pint: curdle, invert the screen, a fake lightning bolt and then
     * the floor. Thirty ticks, no essay.
     */
    private void baileysAndLime(Player player) {
        GuabSounds.play(player, Sound.BLOCK_BREWING_STAND_BREW, SoundCategory.PLAYERS, 0.8f, 0.5f);
        player.getWorld().spawnParticle(Particle.BUBBLE_POP,
                player.getLocation().add(0, 1.1, 0), 14, 0.3, 0.35, 0.3, 0.0);
        actionBar(player, Component.text("The Baileys curdles.", NamedTextColor.LIGHT_PURPLE));

        runLater(10L, () -> {
            if (alive(player)) {
                invert(player, true);
            }
        });
        runLater(20L, () -> {
            if (!alive(player)) {
                return;
            }
            player.getWorld().strikeLightningEffect(player.getLocation());
            GuabSounds.play(player, Sound.ENTITY_LIGHTNING_BOLT_THUNDER,
                    SoundCategory.PLAYERS, 0.9f, 1.1f);
        });
        runLater(30L, () -> {
            if (!alive(player)) {
                return;
            }
            invert(player, false);
            plugin.pub().recordLethalDrink(player);
            lethalDeaths.add(player.getUniqueId());
            player.setHealth(0.0);
        });
    }

    /** Track the 10/20/30-tick sequence so disable can cancel it and restore the screen. */
    private void runLater(long delay, Runnable action) {
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            baileysTasks.remove(holder[0]);
            action.run();
        }, delay);
        baileysTasks.add(holder[0]);
    }

    private boolean alive(Player player) {
        return player.isOnline() && !player.isDead();
    }

    /** Add or remove the vanilla invert post effect, guarded for older clients. */
    private void invert(Player player, boolean on) {
        if (on) {
            inverted.add(player.getUniqueId());
        } else {
            inverted.remove(player.getUniqueId());
        }
        try {
            PlayerPostEffects effects = player.postEffects();
            if (on) {
                effects.add(INVERT);
            } else {
                effects.remove(INVERT);
            }
            effects.update();
        } catch (Throwable ignored) {
            // The API is unavailable on this server build; the lightning still lands.
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        invert(event.getEntity(), false);
        if (lethalDeaths.remove(event.getEntity().getUniqueId())) {
            event.deathMessage(Component.text(event.getEntity().getName()
                    + " drank a Baileys and Lime. It was fatal.", NamedTextColor.RED));
        }
    }

    /** A bed wake after a heavy session leaves a short hangover. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWake(PlayerBedLeaveEvent event) {
        plugin.pub().wakeUp(event.getPlayer());
    }

    /** Respawning after Drunk+ does the same, whether or not a bed was involved. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerPostRespawnEvent event) {
        plugin.pub().wakeUp(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lethalDeaths.remove(event.getPlayer().getUniqueId());
        invert(event.getPlayer(), false);
    }

    private void actionBar(Player player, Component message) {
        HudChannel channel = plugin.hudChannel();
        if (channel != null) {
            channel.send(player, message, HudChannel.PRIORITY_POINTS, 30);
            return;
        }
        if (plugin.preferences() != null
                && !plugin.preferences().actionbar(player.getUniqueId())) {
            return;
        }
        player.sendActionBar(message);
    }
}
