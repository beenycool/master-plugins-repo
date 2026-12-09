package gg.guab.items;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.UseCooldown;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The physical dart. A custom right-click item throws a low-gravity projectile
 * with a hidden {@link ItemDisplay} dart chasing it; on impact the dart pins
 * itself in the board and a short floating label drifts up and fades.
 *
 * <p>All scoring still runs through {@link DartsGame}, {@link DartsCheckout} and
 * {@link DartsStatsStore}; this class only moves the dart and paints it.</p>
 */
public final class DartsThrows implements Listener {

    private static final double MIN_SPEED = 1.2;
    private static final double MAX_SPEED = 3.2;
    private static final int MIN_TIMEOUT_TICKS = 10;
    private static final int MAX_TIMEOUT_TICKS = 100;
    private static final int LABEL_TICKS = 30;

    private final GuabItemsPlugin plugin;
    private final NamespacedKey throwerKey;
    private final NamespacedKey projectileKey;
    private final NamespacedKey pinnedKey;
    private final Map<UUID, Flight> flights = new HashMap<>();
    private final Map<UUID, List<ItemDisplay>> pinned = new HashMap<>();
    private final DisplayTracker<TextDisplay> labels = new DisplayTracker<>();
    private BukkitTask task;

    public DartsThrows(GuabItemsPlugin plugin) {
        this.plugin = plugin;
        this.throwerKey = new NamespacedKey(plugin, "darts_thrower");
        this.projectileKey = new NamespacedKey(plugin, "darts_projectile");
        this.pinnedKey = new NamespacedKey(plugin, "darts_pinned");
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        clearAll();
    }

    /** The dart players hold at the oche. Right-click throws it. */
    public ItemStack createThrower() {
        ItemStack stack = new ItemStack(Material.CARROT_ON_A_STICK);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Dart", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Right-click to throw.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Three darts a visit. Finish on a double.", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        meta.setUnbreakable(true);
        meta.setMaxStackSize(1);
        NamespacedKey model = NamespacedKey.fromString("guab:dart_hand");
        if (model != null) {
            meta.setItemModel(model);
        }
        meta.getPersistentDataContainer().set(throwerKey, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
        double seconds = Math.max(0.05, plugin.darts().config().cooldownMillis() / 1000.0);
        stack.setData(DataComponentTypes.USE_COOLDOWN, UseCooldown
                .useCooldown((float) seconds)
                .cooldownGroup(Key.key("guab", "darts"))
                .build());
        return stack;
    }

    public boolean isThrower(ItemStack stack) {
        return stack != null && !stack.getType().isAir() && stack.hasItemMeta()
                && stack.getItemMeta().getPersistentDataContainer()
                .has(throwerKey, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        if (!isThrower(player.getInventory().getItemInMainHand())) {
            return;
        }
        event.setCancelled(true);
        DartsRoom room = plugin.darts().room();
        if (!room.isInRoom(player) || !plugin.darts().isPlaying(player.getUniqueId())) {
            return;
        }
        Location centre = room.targetCentre();
        double minDistance = Math.clamp(
                plugin.getConfig().getDouble("pub.darts.throw.min-distance", 3.0), 1.0, 8.0);
        if (centre != null && player.getEyeLocation().distanceSquared(centre)
                < minDistance * minDistance) {
            plugin.darts().hint(player, Component.text("Stand back at the oche.",
                    NamedTextColor.GRAY));
            return;
        }
        if (!plugin.darts().readyToThrow(player)) {
            return;
        }
        launch(player);
    }

    private void launch(Player player) {
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection().normalize();
        double sigma = plugin.darts().wobbleSigma(player.getUniqueId());
        direction = plugin.darts().perturb(player, direction, sigma);

        double speed = Math.clamp(plugin.getConfig().getDouble("pub.darts.throw.speed", 2.35),
                MIN_SPEED, MAX_SPEED);
        World world = player.getWorld();
        Location spawn = eye.clone().add(direction.clone().multiply(0.45));
        Snowball projectile = world.spawn(spawn, Snowball.class);
        projectile.setShooter(player);
        projectile.setGravity(false);
        projectile.setSilent(true);
        projectile.setPersistent(false);
        projectile.setInvisible(true);
        projectile.setVelocity(direction.multiply(speed));
        try {
            // Air hides the vanilla snowball; the tracked ItemDisplay is the dart.
            projectile.setItem(new ItemStack(Material.AIR));
        } catch (RuntimeException ignored) {
            // Older builds render the projectile item; invisibility still helps.
        }
        projectile.getPersistentDataContainer().set(projectileKey, PersistentDataType.BYTE, (byte) 1);

        ItemDisplay display = world.spawn(spawn, ItemDisplay.class, entity -> {
            entity.setItemStack(dartItem());
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setPersistent(false);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setSilent(true);
            entity.setViewRange(1.0f);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setTeleportDuration(1);
            entity.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(),
                    new Vector3f(0.8f, 0.8f, 0.8f), new AxisAngle4f()));
        });
        orient(display, direction);
        flights.put(projectile.getUniqueId(), new Flight(projectile, display, player.getUniqueId()));
        GuabSounds.play(player, Sound.ENTITY_WIND_CHARGE_THROW,
                SoundCategory.PLAYERS, 0.5f, 1.7f);
    }

    private ItemStack dartItem() {
        ItemStack dart = new ItemStack(Material.ARROW);
        ItemMeta meta = dart.getItemMeta();
        NamespacedKey model = NamespacedKey.fromString("guab:dart");
        if (model != null) {
            meta.setItemModel(model);
        }
        dart.setItemMeta(meta);
        return dart;
    }

    private void tick() {
        if (flights.isEmpty()) {
            return;
        }
        long timeoutTicks = Math.clamp(
                plugin.getConfig().getInt("pub.darts.throw.timeout-ticks", 40),
                MIN_TIMEOUT_TICKS, MAX_TIMEOUT_TICKS);
        double drop = Math.clamp(plugin.getConfig().getDouble("pub.darts.throw.drop", 0.014),
                0.0, 0.1);
        Iterator<Map.Entry<UUID, Flight>> iterator = flights.entrySet().iterator();
        while (iterator.hasNext()) {
            Flight flight = iterator.next().getValue();
            Projectile projectile = flight.projectile;
            ItemDisplay display = flight.display;
            if (!projectile.isValid() || projectile.isDead()) {
                removeDisplay(display);
                iterator.remove();
                continue;
            }
            if (!display.isValid()) {
                projectile.remove();
                iterator.remove();
                continue;
            }
            long age = flight.ticks++;
            if (age > timeoutTicks) {
                projectile.remove();
                removeDisplay(display);
                iterator.remove();
                Player player = Bukkit.getPlayer(flight.player);
                if (player != null && player.isOnline()) {
                    plugin.darts().scoreMiss(player);
                }
                continue;
            }
            // A gentle drop sells the arc without turning the dart into a laser.
            Vector velocity = projectile.getVelocity().add(new Vector(0, -drop, 0));
            projectile.setVelocity(velocity);
            display.teleport(projectile.getLocation());
            orient(display, velocity);
        }
    }

    private void orient(ItemDisplay display, Vector direction) {
        if (direction.lengthSquared() < 1.0E-6) {
            return;
        }
        Location aim = display.getLocation().clone().setDirection(direction);
        display.setRotation(aim.getYaw(), aim.getPitch());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball projectile)
                || !projectile.getPersistentDataContainer()
                .has(projectileKey, PersistentDataType.BYTE)) {
            return;
        }
        Flight flight = flights.remove(projectile.getUniqueId());
        if (flight != null) {
            removeDisplay(flight.display);
        }
        Player player = flight != null
                ? Bukkit.getPlayer(flight.player)
                : (projectile.getShooter() instanceof Player shooter ? shooter : null);
        Location point = projectile.getLocation().clone();
        projectile.remove();
        if (player == null || !player.isOnline()) {
            return;
        }
        DartsRoom room = plugin.darts().room();
        if (!room.isInRoom(player) || !plugin.darts().isPlaying(player.getUniqueId())) {
            return;
        }
        Block hit = event.getHitBlock();
        boolean onTarget = hit != null && event.getHitBlockFace() == BlockFace.SOUTH
                && room.isTarget(hit);
        if (onTarget) {
            World world = point.getWorld();
            if (world != null) {
                world.playSound(point, "guab:dart_thud", 0.8f, 1.0f);
            }
            plugin.darts().scoreArrow(player, point);
        } else {
            World world = point.getWorld();
            if (world != null) {
                world.playSound(point, "guab:dart_miss", 0.7f, 0.9f);
            }
            plugin.darts().scoreMiss(player, point);
        }
    }

    /** Pins a visible dart in the board until the visit ends. */
    public void pinDart(UUID owner, Location point) {
        World world = point.getWorld();
        if (world == null) {
            return;
        }
        // Nudge the dart off the board face so it reads in front of the display.
        Location location = point.clone().add(0, 0, 0.12);
        ItemDisplay dart = world.spawn(location, ItemDisplay.class, entity -> {
            entity.setItemStack(dartItem());
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setPersistent(false);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setSilent(true);
            entity.setViewRange(1.0f);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(),
                    new Vector3f(0.75f, 0.75f, 0.75f), new AxisAngle4f()));
            entity.getPersistentDataContainer().set(pinnedKey, PersistentDataType.BYTE, (byte) 1);
        });
        pinned.computeIfAbsent(owner, id -> new ArrayList<>()).add(dart);
    }

    /** Removes the darts pinned by a player, e.g. when their visit ends. */
    public void clearVisit(UUID owner) {
        List<ItemDisplay> darts = pinned.remove(owner);
        if (darts == null) {
            return;
        }
        for (ItemDisplay dart : darts) {
            removeDisplay(dart);
        }
    }

    /** Removes any floating labels still drifting up for a player. */
    public void clearLabels(UUID owner) {
        for (TextDisplay label : labels.removeAll(owner)) {
            removeDisplay(label);
        }
    }

    /** A floating "T20" / "BULL 50" / "BUST" that drifts up and fades. */
    public void floatLabel(UUID owner, Location point, String label, NamedTextColor colour) {
        World world = point.getWorld();
        if (world == null || label == null) {
            return;
        }
        Location start = point.clone().add(0, 0.18, 0.18);
        TextDisplay display = world.spawn(start, TextDisplay.class, entity -> {
            entity.text(Component.text(label, colour));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setSeeThrough(true);
            entity.setShadowed(true);
            entity.setPersistent(false);
            entity.setViewRange(1.0f);
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            entity.setLineWidth(120);
            entity.setAlignment(TextDisplay.TextAlignment.CENTER);
            entity.setBrightness(new Display.Brightness(15, 15));
        });
        labels.track(owner, display);
        double rise = 0.35;
        Bukkit.getScheduler().runTaskTimer(plugin, new org.bukkit.scheduler.BukkitRunnable() {
            private int elapsed;

            @Override
            public void run() {
                if (!display.isValid() || elapsed >= LABEL_TICKS) {
                    labels.drop(owner, display);
                    removeDisplay(display);
                    cancel();
                    return;
                }
                elapsed++;
                Location next = start.clone().add(0, rise * elapsed / LABEL_TICKS, 0);
                display.teleport(next);
                int fadeStart = LABEL_TICKS - 10;
                if (elapsed >= fadeStart) {
                    int opacity = Math.max(0, 220 * (LABEL_TICKS - elapsed) / 10);
                    display.setTextOpacity((byte) opacity);
                }
            }
        }, 1L, 1L);
        world.spawnParticle(Particle.CRIT, point, 6, 0.1, 0.1, 0.1, 0.02);
    }

    public void clearAll() {
        for (Flight flight : new ArrayList<>(flights.values())) {
            if (flight.projectile != null && flight.projectile.isValid()) {
                flight.projectile.remove();
            }
            removeDisplay(flight.display);
        }
        flights.clear();
        for (UUID id : new ArrayList<>(pinned.keySet())) {
            clearVisit(id);
        }
        for (TextDisplay label : labels.drain()) {
            removeDisplay(label);
        }
    }

    private void removeDisplay(org.bukkit.entity.Entity display) {
        if (display != null && display.isValid()) {
            display.remove();
        }
    }

    private static final class Flight {
        private final Projectile projectile;
        private final ItemDisplay display;
        private final UUID player;
        private int ticks;

        private Flight(Projectile projectile, ItemDisplay display, UUID player) {
            this.projectile = projectile;
            this.display = display;
            this.player = player;
        }
    }
}
