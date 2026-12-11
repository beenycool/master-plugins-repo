package gg.guab.items;

import gg.guab.core.ActivityService;
import gg.guab.core.HudChannel;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Right-click behaviour and the guards that keep renamed/crafted lookalikes inert.
 * Beer is deliberately not handled here: vanilla consumption drives it through
 * {@link BeerDrinkListener}, so block interactions still work and the 1.1s
 * CONSUMABLE animation plays.
 *
 * <p>Gadgets are physical: the Gale Charge throws real wind, and Cloud Step is a
 * banked mid-air jump read from {@link PlayerInputEvent} rather than a potion.</p>
 */
public final class ItemListener implements Listener {

    /** The Gale Charge keeps the fall-damage multiplier at 0.25 for this long. */
    private static final long WIND_SOFT_LANDING_TICKS = 80L;

    private final GuabItemsPlugin plugin;
    private final CloudStep cloudStep = new CloudStep();
    private final NamespacedKey windFallKey;
    private final NamespacedKey cloudFallKey;
    private final Map<UUID, Long> windFallUntil = new HashMap<>();
    private final Map<UUID, Long> cloudFallUntil = new HashMap<>();
    private final Set<BukkitTask> fallTasks = new HashSet<>();

    public ItemListener(GuabItemsPlugin plugin) {
        this.plugin = plugin;
        this.windFallKey = new NamespacedKey(plugin, "wind_charge_soft_landing");
        this.cloudFallKey = new NamespacedKey(plugin, "cloud_step_soft_landing");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) {
            return;
        }

        Player player = event.getPlayer();
        PlayerInventory inventory = player.getInventory();

        // When both hands are full, the main hand wins. Cancelling and ignoring the
        // off-hand event here is what stops one physical right-click from firing twice.
        if (hand == EquipmentSlot.OFF_HAND && plugin.items().isTagged(inventory.getItemInMainHand())) {
            event.setCancelled(true);
            return;
        }

        ItemStack stack = hand == EquipmentSlot.HAND
                ? inventory.getItemInMainHand()
                : inventory.getItemInOffHand();
        ItemType type = plugin.items().typeOf(stack);
        if (type == null) {
            return;
        }

        // Beer never cancels a normal click: leaving the event alone lets
        // barrels, shelves, the bartender and dealers handle their own
        // right-click while the CONSUMABLE component starts the drink
        // animation. The actual drink is applied when PlayerItemConsumeEvent
        // fires. A pint the client cannot use (legacy, no CONSUMABLE) is drunk
        // by the plugin instead, so an old bottle is never a dead click.
        if (type == ItemType.BEER) {
            boolean wasConsumable = plugin.items().hasConsumable(stack);
            // A pint in hand should drink even when the player is aiming at the
            // bar counter, a barrel or a shelf. Sneak to use the block instead.
            if (action == Action.RIGHT_CLICK_BLOCK && !player.isSneaking()) {
                event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
                event.setUseItemInHand(org.bukkit.event.Event.Result.ALLOW);
            }
            if (plugin.items().needsCanonicalize(stack) || plugin.items().needsBeerUpgrade(stack)) {
                stack = plugin.items().canonicalize(stack);
                inventory.setItem(hand, stack);
            }
            // Server-side drinking is the reliable path: the client's native
            // CONSUMABLE use can fail to start/complete on some clients, which
            // leaves GrimAC simulating the 0.2x slow and flagging NoSlow every
            // tick. Manual drinking consumes one pint immediately and never
            // puts the client into a sustained use state.
            boolean manual = plugin.getConfig().getBoolean("beer.manual-drink", true);
            BeerUse.Path path = manual ? BeerUse.Path.MANUAL
                    : BeerUse.pathFor(true, wasConsumable);
            if (path == BeerUse.Path.MANUAL) {
                event.setCancelled(true);
                plugin.beerDrink().manualDrink(player, hand, stack);
            }
            return;
        }

        // This is one of our items, so deny the vanilla use (including wind charge
        // explosions and block interaction) for both hands before doing anything else.
        event.setCancelled(true);

        if (player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (!player.hasPermission("guab.items.use")) {
            actionBar(player, Component.text("You cannot use Guab items.", NamedTextColor.RED));
            return;
        }
        // A venue that owns the player (battle pit, cinema, casino table or
        // wedding) also suppresses the Gale Charge. Resolve the service
        // null-safely so an older core without ActivityService still works.
        if (type == ItemType.WIND_CHARGE && suppressesPranks(player)) {
            actionBar(player, Component.text("The gale fizzles out here.", NamedTextColor.GRAY));
            return;
        }

        long remaining = plugin.cooldowns().remainingMillis(player.getUniqueId(), type);
        if (remaining > 0L) {
            actionBar(player, Component.text(type.plainName() + " ready in "
                    + String.format(Locale.ROOT, "%.1f", remaining / 1000.0) + "s", NamedTextColor.GRAY));
            return;
        }

        switch (type) {
            case WIND_CHARGE -> useWindCharge(player);
            case JUMP_BOOST -> bankCloudStep(player);
        }

        long cooldown = type == ItemType.WIND_CHARGE
                ? plugin.config().windChargeCooldownMillis()
                : plugin.config().cloudStepCooldownMillis();
        plugin.cooldowns().start(player.getUniqueId(), type, cooldown);

        boolean consume = type != ItemType.WIND_CHARGE || plugin.config().windChargeConsume();
        if (consume) {
            consumeOne(player, hand);
        }
    }

    private void useWindCharge(Player player) {
        ItemsConfig config = plugin.config();

        Vector look = player.getEyeLocation().getDirection().normalize();
        Vector launch = look.multiply(config.windChargePower());
        launch.setY(Math.max(launch.getY(), 0.0) + config.windChargeVerticalBoost());
        player.setVelocity(launch);
        player.setFallDistance(0.0f);

        double radiusSquared = config.windChargeRadius() * config.windChargeRadius();
        ActivityService activity = activityService();
        for (Player nearby : player.getWorld().getPlayers()) {
            if (nearby.equals(player) || nearby.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            // Do not shove a player out of a live minigame, cinema show, casino
            // hand or wedding; those activities ask prank effects to stay away.
            if (activity != null && activity.suppresses(nearby.getUniqueId(),
                    ActivityService.ActivityFlags::suppressPranks)) {
                continue;
            }
            if (player.getLocation().distanceSquared(nearby.getLocation()) > radiusSquared) {
                continue;
            }
            Vector push = nearby.getLocation().toVector().subtract(player.getLocation().toVector());
            push.setY(0.0);
            if (push.lengthSquared() < 0.0001) {
                continue;
            }
            push.normalize().multiply(config.windChargeKnockback());
            push.setY(config.windChargeKnockbackVertical());
            nearby.setVelocity(nearby.getVelocity().add(push));
            nearby.setFallDistance(0.0f);
        }

        // A real gale: the wind burst particles and the charge's own burst sound.
        player.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL,
                player.getLocation(), 1, 0.0, 0.0, 0.0, 0.0);
        player.getWorld().spawnParticle(Particle.GUST,
                player.getLocation().add(0, 0.9, 0), 3, 0.4, 0.3, 0.4, 0.02);
        GuabSounds.play(player, Sound.ENTITY_WIND_CHARGE_WIND_BURST,
                SoundCategory.PLAYERS, 1.0f, 1.0f);
        softLanding(player, windFallKey, windFallUntil, 0.25, WIND_SOFT_LANDING_TICKS);
        player.setCooldown(Material.WIND_CHARGE,
                (int) Math.min(Integer.MAX_VALUE / 50, config.windChargeCooldownMillis() / 50L));
        actionBar(player, Component.text("Gale Charge!", NamedTextColor.AQUA));
    }

    private void bankCloudStep(Player player) {
        UUID id = player.getUniqueId();
        int charges = plugin.config().cloudStepCharges();
        cloudStep.grant(id, charges);
        GuabSounds.play(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                SoundCategory.PLAYERS, 0.7f, 1.4f);
        actionBar(player, Component.text("Cloud Step · " + cloudStep.charges(id)
                + " jump" + (cloudStep.charges(id) == 1 ? "" : "s") + " banked",
                NamedTextColor.GREEN));
    }

    /**
     * A fresh jump press while airborne spends a banked charge. Holding the key
     * only ever spends one, and flying/spectating never spends any.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInput(PlayerInputEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        boolean pressed = cloudStep.jumpPressed(id,
                event.getInput().isJump(), player.isOnGround());
        if (!pressed || cloudStep.charges(id) <= 0) {
            return;
        }
        if (player.getGameMode() == GameMode.SPECTATOR || player.isFlying()
                || player.isGliding() || player.isInsideVehicle()) {
            return;
        }
        if (!cloudStep.consume(id)) {
            return;
        }
        double lift = plugin.config().cloudStepJumpVelocity();
        Vector velocity = player.getVelocity();
        player.setVelocity(new Vector(velocity.getX(), lift, velocity.getZ()));
        player.setFallDistance(0.0f);
        player.getWorld().spawnParticle(Particle.CLOUD,
                player.getLocation(), 12, 0.3, 0.05, 0.3, 0.02);
        GuabSounds.play(player, Sound.ENTITY_BREEZE_JUMP, SoundCategory.PLAYERS, 0.8f, 1.2f);
        softLanding(player, cloudFallKey, cloudFallUntil, 0.0,
                plugin.config().cloudStepSoftLandingMillis() / 50L);
        int left = cloudStep.charges(id);
        actionBar(player, Component.text("Cloud Step · " + left
                + (left == 1 ? " jump left" : " jumps left"), NamedTextColor.AQUA));
    }

    /**
     * Writes a temporary {@link Attribute#FALL_DAMAGE_MULTIPLIER} modifier and
     * removes it when the window expires. A second use extends the window rather
     * than letting the first timer cut the new one short.
     */
    private void softLanding(Player player, NamespacedKey key, Map<UUID, Long> expiries,
                             double multiplier, long ticks) {
        AttributeInstance attribute = player.getAttribute(Attribute.FALL_DAMAGE_MULTIPLIER);
        if (attribute == null || ticks <= 0L) {
            return;
        }
        UUID id = player.getUniqueId();
        expiries.put(id, System.currentTimeMillis() + ticks * 50L);
        attribute.removeModifier(key);
        attribute.addTransientModifier(new AttributeModifier(
                key, multiplier - 1.0, AttributeModifier.Operation.ADD_NUMBER));
        runFallCleanup(ticks, () -> {
            Long expiry = expiries.get(id);
            if (expiry != null && expiry > System.currentTimeMillis()) {
                return; // superseded by a newer use
            }
            expiries.remove(id);
            removeModifier(player, key);
        });
    }

    /** Track the fall-damage expiry so disable can clear every transient modifier. */
    private void runFallCleanup(long delay, Runnable action) {
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            fallTasks.remove(holder[0]);
            action.run();
        }, delay);
        fallTasks.add(holder[0]);
    }

    private void removeModifier(Player player, NamespacedKey key) {
        AttributeInstance current = player.getAttribute(Attribute.FALL_DAMAGE_MULTIPLIER);
        if (current != null) {
            current.removeModifier(key);
        }
    }

    /** Cancel timers and strip every soft-landing modifier still active. */
    public void stop() {
        for (BukkitTask task : new ArrayList<>(fallTasks)) {
            task.cancel();
        }
        fallTasks.clear();
        Set<UUID> tracked = new HashSet<>(windFallUntil.keySet());
        tracked.addAll(cloudFallUntil.keySet());
        for (UUID id : tracked) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                continue;
            }
            removeModifier(player, windFallKey);
            removeModifier(player, cloudFallKey);
        }
        windFallUntil.clear();
        cloudFallUntil.clear();
    }

    private void consumeOne(Player player, EquipmentSlot hand) {
        PlayerInventory inventory = player.getInventory();
        ItemStack stack = inventory.getItem(hand);
        if (stack == null || stack.getType().isAir()) {
            return;
        }
        int amount = stack.getAmount();
        if (amount <= 1) {
            inventory.setItem(hand, null);
        } else {
            stack.setAmount(amount - 1);
            inventory.setItem(hand, stack);
        }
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

    /** Null-safe resolve; an older or half-disabled core just leaves pranks alone. */
    private ActivityService activityService() {
        try {
            return Bukkit.getServicesManager().load(ActivityService.class);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private boolean suppressesPranks(Player player) {
        ActivityService activity = activityService();
        return activity != null && activity.suppresses(player.getUniqueId(),
                ActivityService.ActivityFlags::suppressPranks);
    }

    /** Refresh old pints on login so their names, models and components update. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        canonicalizeBeers(event.getPlayer().getInventory());
        canonicalizeBeers(event.getPlayer().getEnderChest());
        // A disconnect can leave a client-side glass-bottle cooldown behind.
        // Clear both the current material group and the legacy custom group so
        // the first pint after login cannot be refused by the client while
        // Grim still thinks a use started.
        event.getPlayer().setCooldown(ItemType.BEER.material(), 0);
        event.getPlayer().setCooldown(Key.key("guab", "beer"), 0);
    }

    /** Rebuild every pint on login, matching the old name/model refresh. */
    private void canonicalizeBeers(Inventory inventory) {
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (item != null && plugin.items().typeOf(item) == ItemType.BEER) {
                inventory.setItem(slot, plugin.items().canonicalize(item));
            }
        }
    }

    /** Upgrade a pint as soon as it is selected, before the next right-click. */
    @EventHandler
    public void onHeld(PlayerItemHeldEvent event) {
        PlayerInventory inventory = event.getPlayer().getInventory();
        int slot = event.getNewSlot();
        ItemStack item = inventory.getItem(slot);
        if (item != null && (plugin.items().needsBeerUpgrade(item)
                || plugin.items().needsCanonicalize(item))) {
            inventory.setItem(slot, plugin.items().canonicalize(item));
        }
    }

    /** Covers pints moved straight into the hand or offhand from a container. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            upgradeBeers(player.getInventory());
        }
    }

    private void upgradeBeers(Inventory inventory) {
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (item != null && (plugin.items().needsBeerUpgrade(item)
                    || plugin.items().needsCanonicalize(item))) {
                inventory.setItem(slot, plugin.items().canonicalize(item));
            }
        }
    }

    /**
     * Interactive blocks keep their own right-click (barrels, chests, doors,
     * the tap and the display shelves). A solid wall, table or air click is a
     * drink for a legacy pint that the client cannot consume.
     */
    private boolean blockTakesClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return false;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return false;
        }
        Material type = block.getType();
        return type.isInteractable() || type == Material.BARRIER || type == Material.BARREL;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        removeModifier(event.getPlayer(), windFallKey);
        removeModifier(event.getPlayer(), cloudFallKey);
        // Keep the server-side gadget and beer cooldowns across a reconnect:
        // clearing them let a relog skip the Wind Charge/Cloud Step cooldown
        // and the pint cooldown. Expired entries fall out lazily on the next
        // use. Banked Cloud Step charges are still dropped so feathers cannot
        // become persistent flight.
        cloudStep.clear(id);
        windFallUntil.remove(id);
        cloudFallUntil.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        ItemStack result = event.getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }

        if (plugin.items().isTagged(result)) {
            ItemStack first = event.getInventory().getItem(0);
            ItemType firstType = plugin.items().typeOf(first);
            ItemType resultType = plugin.items().typeOf(result);
            if (firstType == null || resultType != firstType) {
                // A normal item must never gain our tag from the second anvil slot.
                ItemStack cleaned = result.clone();
                plugin.items().stripTag(cleaned);
                plugin.items().stripFakeName(cleaned);
                event.setResult(cleaned);
                return;
            }
            if (result.getAmount() > first.getAmount()) {
                // Never let an anvil turn one genuine item into more than the left
                // input held.
                ItemStack capped = result.clone();
                capped.setAmount(first.getAmount());
                event.setResult(plugin.items().canonicalize(capped));
                return;
            }
            // Genuine item: reset any anvil rename back to the canonical name/lore.
            event.setResult(plugin.items().canonicalize(result));
            return;
        }

        if (plugin.items().hasFakeName(result)) {
            ItemStack cleaned = result.clone();
            plugin.items().stripFakeName(cleaned);
            event.setResult(cleaned);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }

        if (plugin.items().isTagged(result)) {
            // No Guab item has a recipe. A tagged result means a recipe copied or
            // forged the tag, so deny the craft outright.
            event.getInventory().setResult(null);
            return;
        }

        if (plugin.items().hasFakeName(result)) {
            ItemStack cleaned = result.clone();
            plugin.items().stripFakeName(cleaned);
            event.getInventory().setResult(cleaned);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(CraftItemEvent event) {
        if (plugin.items().isTagged(event.getCurrentItem())) {
            event.setCancelled(true);
        }
    }
}
