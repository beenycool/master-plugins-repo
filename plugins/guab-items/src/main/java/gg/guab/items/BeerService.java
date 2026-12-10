package gg.guab.items;

import gg.guab.core.ActivityService;
import gg.guab.core.HudChannel;
import gg.guab.core.PlayerPreferencesStore;
import gg.guab.core.PointsService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Firework;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Shared pour/charge/give logic for the tap, the menu, /beer and /round.
 */
public final class BeerService implements Listener {

    /** The paid rickroll contract is deliberately rare: five minutes per buyer. */
    private static final long RICKROLL_COOLDOWN_MILLIS = 5L * 60L * 1000L;

    private final GuabItemsPlugin plugin;
    private final Map<UUID, LastOrder> lastOrders = new HashMap<>();
    private final Map<UUID, Long> rickrollReadyAt = new HashMap<>();
    private final DisplayTracker<ItemDisplay> pourDisplays = new DisplayTracker<>();
    private final PendingPurchases pendingPurchases = new PendingPurchases();

    public BeerService(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Removes any poured pint still sitting on the bar, e.g. on plugin disable. */
    public void stop() {
        for (PendingPurchases.Purchase purchase : pendingPurchases.drainAll()) {
            refund(purchase.player(), purchase.paid(), "Pub (refund)");
        }
        for (ItemDisplay pint : pourDisplays.drain()) {
            if (pint != null && pint.isValid()) {
                pint.remove();
            }
        }
    }

    /** A paid pint whose pour was still in flight is refunded, never lost. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        for (PendingPurchases.Purchase purchase : pendingPurchases.take(event.getPlayer().getUniqueId())) {
            refund(purchase.player(), purchase.paid(), "Pub (refund)");
        }
    }

    public boolean purchase(Player player, BeerStyle style, int amount, int unitPrice, boolean requirePub) {
        return purchase(player, plugin.beer().randomBrand(style), amount, unitPrice, requirePub);
    }

    public boolean purchase(Player player, BeerBrand brand, int amount, int unitPrice, boolean requirePub) {
        if (!player.isOnline()) {
            return false;
        }
        if (brand == null) {
            error(player, "That beer is off the menu.");
            return false;
        }
        if (plugin.pub() != null) {
            unitPrice = plugin.pub().pubPrice(unitPrice);
        }
        if (!player.hasPermission("guab.pub.use")) {
            error(player, "You are not old enough to drink here.");
            return false;
        }
        if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            error(player, "A spectator cannot order a pint.");
            return false;
        }
        amount = Math.clamp(amount, 1, 64);
        if (requirePub && !inPub(player) && !player.hasPermission("guab.pub.menu.remote")) {
            error(player, "Order at the bar. The pub is over there.");
            return false;
        }

        long total = (long) Math.max(0, unitPrice) * amount;
        if (total > 0) {
            PointsService points = points();
            if (points == null) {
                tillUnavailable("beer order");
                error(player, "The till refused the fee.");
                return false;
            }
            if (!points.take(player.getUniqueId(), total, "Pub (beer)")) {
                error(player, "That comes to " + total
                        + (total == 1 ? " point" : " points") + " and you cannot cover it.");
                return false;
            }
        }

        pour(player, brand, amount, total);
        lastOrders.put(player.getUniqueId(), new LastOrder(brand.id(), amount));
        return true;
    }

    /** Replays the last successful /beer order, optionally with a new amount. */
    public boolean purchaseAgain(Player player, Integer amountOverride) {
        LastOrder last = lastOrders.get(player.getUniqueId());
        if (last == null) {
            error(player, "You have not ordered yet. Try /beer list.");
            return false;
        }
        BeerBrand brand = plugin.beer().findBrand(last.brandId());
        if (brand == null) {
            brand = plugin.beer().brandFor(last.brandId());
        }
        if (brand == null) {
            error(player, "That beer is off the menu now. Try /beer list.");
            return false;
        }
        int amount = amountOverride == null ? last.amount() : Math.clamp(amountOverride, 1, 64);
        return purchase(player, brand, amount, brand.style().price(), true);
    }

    public boolean buyMilk(Player player, boolean requirePub) {
        if (!player.isOnline()) {
            return false;
        }
        if (!plugin.getConfig().getBoolean("beer.milk.enabled", true)) {
            error(player, "The milk is off tonight.");
            return false;
        }
        if (!player.hasPermission("guab.pub.use")) {
            error(player, "You are not allowed to buy milk.");
            return false;
        }
        if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            error(player, "A spectator cannot buy milk.");
            return false;
        }
        if (plugin.pub() != null && plugin.pub().drunkUnits(player.getUniqueId()) <= 0.05) {
            error(player, "You're already sober. Save your points.");
            return false;
        }
        if (requirePub && !inPub(player) && !player.hasPermission("guab.pub.menu.remote")) {
            error(player, "Order at the bar. The pub is over there.");
            return false;
        }
        int cost = Math.max(0, plugin.getConfig().getInt("beer.milk.cost", 5));
        if (cost > 0) {
            PointsService points = points();
            if (points == null || !points.take(player.getUniqueId(), cost, "Pub (milk)")) {
                error(player, "Milk is " + cost + " points and you cannot cover it.");
                return false;
            }
        }
        player.getInventory().addItem(plugin.items().createMilk()).values()
                .forEach(leftover -> player.getWorld().dropItemNaturally(player.getLocation(), leftover));
        GuabSounds.play(player, Sound.ENTITY_COW_MILK, SoundCategory.PLAYERS, 1.0f, 1.0f);
        player.sendMessage(prefix().append(Component.text(
                "Poured a pint of milk" + (cost > 0 ? " for " + cost + " points." : " for free.")
                        + " Drink it to sober up.", NamedTextColor.WHITE)));
        return true;
    }

    public void give(Player player, BeerStyle style, int amount) {
        give(player, plugin.beer().randomBrand(style), amount);
    }

    public void give(Player player, BeerBrand brand, int amount) {
        int remaining = Math.clamp(amount, 1, 64);
        int stackSize = Math.max(1, ItemType.BEER.material().getMaxStackSize());
        while (remaining > 0) {
            int batch = Math.min(remaining, stackSize);
            ItemStack beer = plugin.items().createBeer(brand, batch);
            player.getInventory().addItem(beer).values()
                    .forEach(leftover -> player.getWorld().dropItemNaturally(player.getLocation(), leftover));
            remaining -= batch;
        }
    }

    /** The player's last successful order, or null. Drives the "same again" button. */
    public LastOrder lastOrder(UUID player) {
        return lastOrders.get(player);
    }

    /**
     * The tactile pour: a 3D pint lands on the bar counter with a bubble of foam
     * and one pour sound, then the item reaches the hand with a clink. Outside
     * the pub (or when the counter is not loaded) the pint is handed over
     * immediately so remote orders never lose the beer.
     *
     * <p>A delayed delivery records the exact charge. If the buyer is gone when
     * the task fires, the charge is refunded with reason {@code "Pub (refund)"}.
     * </p>
     */
    private void pour(Player player, BeerBrand brand, int amount, long paid) {
        Location counter = counterLocation();
        int ticks = Math.clamp(plugin.getConfig().getInt("beer.pour.display-ticks", 10), 0, 40);
        boolean visible = counter != null
                && player.getWorld().equals(counter.getWorld())
                && player.getLocation().distanceSquared(counter) <= 64.0;
        if (!visible || ticks == 0) {
            deliver(player, brand, amount);
            return;
        }
        // Two distinct sounds: the tap pours now, the pint clinks into the hand
        // when the display finishes landing. Each fires once per purchase.
        GuabSounds.play(player, GuabSounds.BEER_POUR, 1.0f, 1.0f);
        ItemDisplay pint = spawnPint(counter, brand);
        UUID owner = player.getUniqueId();
        if (pint != null) {
            pourDisplays.track(owner, pint);
        }
        PendingPurchases.Purchase purchase = pendingPurchases.hold(owner, brand, amount, paid);
        bubbles(counter);
        Bukkit.getScheduler().runTaskLater(plugin, () -> bubbles(counter), 5L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            pourDisplays.drop(owner, pint);
            if (pint != null && pint.isValid()) {
                pint.remove();
            }
        }, ticks);
        Bukkit.getScheduler().runTaskLater(plugin, () -> complete(purchase), ticks);
    }

    /**
     * Finish a delayed pour exactly once. Quit and disable drain the pending
     * record first, so a task that fires afterwards cannot deliver a refunded
     * pint as well.
     */
    private void complete(PendingPurchases.Purchase purchase) {
        if (!pendingPurchases.release(purchase)) {
            return;
        }
        Player player = Bukkit.getPlayer(purchase.player());
        if (player != null && player.isOnline()) {
            deliver(player, purchase.brand(), purchase.amount());
            return;
        }
        refund(purchase.player(), purchase.paid(), "Pub (refund)");
    }

    private void refund(UUID player, long paid, String reason) {
        if (paid <= 0L) {
            return;
        }
        PointsService points = points();
        if (points != null) {
            points.add(player, paid, reason);
        }
    }

    private void deliver(Player player, BeerBrand brand, int amount) {
        give(player, brand, amount);
        GuabSounds.play(player, GuabSounds.DRINK_CLINK, 0.9f, 1.0f);
        toast(player, "Poured " + amount + "x " + brand.displayName());
    }

    private ItemDisplay spawnPint(Location location, BeerBrand brand) {
        World world = location.getWorld();
        if (world == null) {
            return null;
        }
        try {
            return world.spawn(location, ItemDisplay.class, display -> {
                display.setItemStack(plugin.items().createBeer(brand, 1));
                display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                display.setBillboard(Display.Billboard.CENTER);
                display.setPersistent(false);
                display.setGravity(false);
                display.setInvulnerable(true);
                display.setSilent(true);
                display.setViewRange(0.9f);
                display.setTeleportDuration(2);
                display.setBrightness(new Display.Brightness(15, 15));
                display.setTransformation(new Transformation(
                        new Vector3f(), new AxisAngle4f(),
                        new Vector3f(0.7f, 0.7f, 0.7f), new AxisAngle4f()));
            });
        } catch (RuntimeException exception) {
            plugin.getLogger().fine("Could not show the poured pint: " + exception.getMessage());
            return null;
        }
    }

    private void bubbles(Location counter) {
        World world = counter.getWorld();
        if (world == null) {
            return;
        }
        world.spawnParticle(Particle.BUBBLE_POP, counter, 7, 0.16, 0.12, 0.16, 0.0);
        world.spawnParticle(Particle.CLOUD, counter.clone().add(0, 0.18, 0),
                4, 0.1, 0.03, 0.1, 0.004);
    }

    /**
     * Where the pint lands: just in front of the bartender, at bar height. The
     * bartender's yaw is the bar's facing direction.
     */
    private Location counterLocation() {
        World world = Bukkit.getWorld(plugin.getConfig()
                .getString("pub.bartender.world", "guab_casino"));
        if (world == null) {
            return null;
        }
        Location base = new Location(world,
                plugin.getConfig().getDouble("pub.bartender.x", -16.5),
                plugin.getConfig().getDouble("pub.bartender.y", 65.0),
                plugin.getConfig().getDouble("pub.bartender.z", -14.5),
                (float) plugin.getConfig().getDouble("pub.bartender.yaw", 0.0),
                (float) plugin.getConfig().getDouble("pub.bartender.pitch", 0.0));
        Vector facing = base.getDirection();
        facing.setY(0);
        if (facing.lengthSquared() < 1.0E-4) {
            facing = new Vector(0, 0, 1);
        }
        facing.normalize();
        double height = Math.clamp(plugin.getConfig().getDouble("beer.pour.height", 1.15), 0.2, 3.0);
        return base.clone().add(facing.multiply(0.95)).add(0, height, 0);
    }

    public boolean inPub(Player player) {
        Location centre = plugin.pub().centre();
        if (centre == null || !player.getWorld().equals(centre.getWorld())) {
            return false;
        }
        double radius = Math.max(2.0, plugin.getConfig().getDouble("pub.round.radius", 14.0));
        return player.getLocation().distanceSquared(centre) <= radius * radius;
    }

    /**
     * A golden round: the buyer pays once and every eligible player online gets a
     * random house pint plus a small firework. Returns false before charging when
     * the buyer cannot cover the price or the till is unavailable.
     */
    public boolean buyGoldenRound(Player buyer, int cost) {
        if (!buyer.isOnline()) {
            return false;
        }
        if (!buyer.hasPermission("guab.pub.use")) {
            error(buyer, "You are not old enough to call a round.");
            return false;
        }
        if (buyer.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            error(buyer, "A spectator cannot call a round.");
            return false;
        }
        int price = Math.max(0, cost);
        if (price > 0) {
            PointsService points = points();
            if (points == null) {
                tillUnavailable("golden round");
                error(buyer, "The till refused the fee.");
                return false;
            }
            if (!points.take(buyer.getUniqueId(), price, "Pub (golden round)")) {
                error(buyer, "A golden round costs " + price
                        + " points and you cannot cover it.");
                return false;
            }
        }

        List<Player> recipients = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getGameMode() == org.bukkit.GameMode.SPECTATOR
                    || !online.hasPermission("guab.pub.use")) {
                continue;
            }
            recipients.add(online);
        }
        for (Player recipient : recipients) {
            give(recipient, plugin.beer().randomHouseBrand(), 1);
            goldenConfetti(recipient);
        }

        Bukkit.broadcast(prefix().append(Component.text(
                buyer.getName() + " calls a Golden Round — " + recipients.size()
                        + (recipients.size() == 1 ? " pint" : " pints") + " on the house!",
                NamedTextColor.GOLD)));
        return true;
    }

    private void goldenConfetti(Player player) {
        Location location = player.getLocation().add(0, 1.0, 0);
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        Firework firework = world.spawn(location, Firework.class, entity -> {
            FireworkMeta meta = entity.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.BALL)
                    .withColor(Color.YELLOW, Color.ORANGE)
                    .withFade(Color.WHITE)
                    .trail(true)
                    .flicker(true)
                    .build());
            meta.setPower(0);
            entity.setFireworkMeta(meta);
        });
        firework.detonate();
        world.spawnParticle(Particle.FIREWORK, location, 16, 0.4, 0.5, 0.4, 0.05);
    }

    /**
     * A paid rickroll contract. Charges the buyer, then dispatches the existing
     * rickroll command for an online target from the console.
     *
     * <p>The buyer is charged before dispatch because the show starts inside the
     * command; a failed dispatch is refunded with reason
     * {@code "Pub (rickroll refund)"}. Opt-out and the known uninterruptible
     * activities (cinema, battle pit, darts) are checked before any charge.</p>
     *
     * <p>Residual race: Bukkit only reports whether the command was handled,
     * not the rickroll plugin's STARTED/QUEUED/ALREADY_ACTIVE result. A target
     * whose show is active but has not yet taken its CINEMA lease (or who is
     * refused by a queue rule) can therefore still be charged, because the
     * plugin gives no result back to the console dispatcher. The activity
     * pre-check covers every show that has reached its lease.</p>
     */
    public boolean hireRickroll(Player buyer, String targetName, int cost) {
        if (!buyer.isOnline()) {
            return false;
        }
        if (!buyer.hasPermission("guab.pub.use")) {
            error(buyer, "You are not old enough to hire a rickroll.");
            return false;
        }
        if (buyer.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            error(buyer, "A spectator cannot hire a rickroll.");
            return false;
        }
        String name = targetName == null ? "" : targetName.trim();
        if (name.isEmpty()) {
            error(buyer, "Type the name of an online player first.");
            return false;
        }
        Player target = Bukkit.getPlayerExact(name);
        if (target == null || !target.isOnline()) {
            error(buyer, "No online player called " + name + ".");
            return false;
        }
        if (target.getUniqueId().equals(buyer.getUniqueId())) {
            error(buyer, "You cannot rickroll yourself. That is just a mirror.");
            return false;
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("GuabRickroll")) {
            plugin.getLogger().warning(
                    "GuabRickroll is not enabled; paid rickroll contract unavailable.");
            error(buyer, "The cinema is closed.");
            return false;
        }
        PlayerPreferencesStore preferences = plugin.preferences();
        if (preferences != null && preferences.rickrollOptOut(target.getUniqueId())) {
            error(buyer, target.getName() + " has opted out of rickrolls.");
            return false;
        }
        if (inProtectedActivity(target)) {
            error(buyer, target.getName() + " is busy and cannot be rickrolled right now.");
            return false;
        }

        long now = System.currentTimeMillis();
        long readyAt = rickrollReadyAt.getOrDefault(buyer.getUniqueId(), 0L);
        if (now < readyAt) {
            long seconds = (readyAt - now + 999L) / 1000L;
            error(buyer, "The contract desk is busy for another " + seconds + "s.");
            return false;
        }

        int price = Math.max(0, cost);
        PointsService points = points();
        if (price > 0) {
            if (points == null) {
                tillUnavailable("rickroll contract");
                error(buyer, "The till refused the fee.");
                return false;
            }
            if (!points.take(buyer.getUniqueId(), price, "Pub (rickroll)")) {
                error(buyer, "That contract comes to " + price
                        + " points and you cannot cover it.");
                return false;
            }
        }

        boolean dispatched;
        try {
            // Console passes the rickroll plugin's admin gate.
            dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    "rickroll test " + target.getName());
            if (!dispatched) {
                // Older builds exposed the target directly rather than under test.
                dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                        "rickroll " + target.getName());
            }
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Paid rickroll failed: " + exception.getMessage());
            dispatched = false;
        }
        if (!dispatched) {
            refund(buyer.getUniqueId(), price, "Pub (rickroll refund)");
            error(buyer, "The rickroll desk is closed; your points were refunded.");
            return false;
        }

        rickrollReadyAt.put(buyer.getUniqueId(), now + RICKROLL_COOLDOWN_MILLIS);
        buyer.sendMessage(prefix().append(Component.text(
                "Contract accepted: " + target.getName()
                        + " is getting the full cinema treatment.",
                NamedTextColor.LIGHT_PURPLE)));
        return true;
    }

    /** Cinema, battle pit and darts must never have a paid show dropped into them. */
    private boolean inProtectedActivity(Player target) {
        ActivityService activity = Bukkit.getServicesManager().load(ActivityService.class);
        if (activity == null) {
            return false;
        }
        UUID id = target.getUniqueId();
        return activity.isActive(id, ActivityService.Activity.CINEMA)
                || activity.isActive(id, ActivityService.Activity.BATTLE_PIT)
                || activity.isActive(id, ActivityService.Activity.DARTS)
                || activity.suppresses(id, ActivityService.ActivityFlags::suppressRickroll);
    }

    public static String priceLabel(int amount, int unitPrice) {
        return amount + "x " + String.format(Locale.ROOT, "%d", unitPrice * amount);
    }

    private PointsService points() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        return registration == null ? null : registration.getProvider();
    }

    /** Keeps the technical cause in the log; the player only sees the till. */
    private void tillUnavailable(String purchase) {
        plugin.getLogger().warning(
                "PointsService unavailable; cannot charge for " + purchase + ".");
    }

    private Component prefix() {
        return Component.text("[Spoons] ", NamedTextColor.GOLD);
    }

    private void error(Player player, String message) {
        player.sendMessage(prefix().append(Component.text(message, NamedTextColor.RED)));
    }

    /** One short action-bar line; never a second chat scroll. */
    private void toast(Player player, String message) {
        Component line = Component.text(message, NamedTextColor.GOLD);
        HudChannel channel = plugin.hudChannel();
        if (channel != null) {
            channel.send(player, line, HudChannel.PRIORITY_HINT, 30);
            return;
        }
        if (plugin.preferences() != null
                && !plugin.preferences().actionbar(player.getUniqueId())) {
            return;
        }
        player.sendActionBar(line);
    }

    /** The last pint a player bought, replayed by the "same again" button. */
    public record LastOrder(String brandId, int amount) {
    }
}
