package gg.guab.items;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.MainHand;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Wetherspoons barman: an immovable mannequin behind the bar with a pint in
 * his off hand. Right-clicking him opens the two-step bar menu; he cannot be
 * hurt, pushed or set on fire, and he quietly watches whoever walks up.
 */
public final class Bartender implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final String KEY = "pub_bartender";
    private static final String SKIN_NAME = "Spoons_Bartend";
    /** How far a turn per gaze tick; keeps the head movement subtle. */
    private static final float GAZE_STEP = 0.30f;

    private final GuabItemsPlugin plugin;
    private final NamespacedKey bartenderKey;
    private Mannequin bartender;
    private BukkitTask gazeTask;

    public Bartender(GuabItemsPlugin plugin) {
        this.plugin = plugin;
        this.bartenderKey = new NamespacedKey(plugin, KEY);
    }

    public void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        reload();
    }

    public void reload() {
        removeAll();
        if (!plugin.getConfig().getBoolean("pub.bartender.enabled", true)) {
            return;
        }
        String worldName = plugin.getConfig().getString("pub.bartender.world", "guab_casino");
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            plugin.getLogger().warning("Bartender world is not loaded: " + worldName);
            return;
        }
        Location location = new Location(world,
                plugin.getConfig().getDouble("pub.bartender.x", -16.5),
                plugin.getConfig().getDouble("pub.bartender.y", 65.0),
                plugin.getConfig().getDouble("pub.bartender.z", -14.5),
                (float) plugin.getConfig().getDouble("pub.bartender.yaw", 0.0),
                (float) plugin.getConfig().getDouble("pub.bartender.pitch", 0.0));
        String name = plugin.getConfig().getString("pub.bartender.name", "&6Wetherspoons Bartender");
        this.bartender = world.spawn(location, Mannequin.class, mannequin -> {
            mannequin.customName(LEGACY.deserialize(name));
            mannequin.setCustomNameVisible(true);
            mannequin.setDescription(Component.text("Right-click to order", NamedTextColor.GRAY));
            try {
                mannequin.setProfile(ResolvableProfile.resolvableProfile()
                        .name(SKIN_NAME)
                        .build());
            } catch (RuntimeException ignored) {
                // A name-only profile can be rejected on some builds; the default skin is fine.
            }
            mannequin.setImmovable(true);
            mannequin.setAI(false);
            mannequin.setInvulnerable(true);
            mannequin.setSilent(true);
            mannequin.setPersistent(false);
            mannequin.setRemoveWhenFarAway(false);
            mannequin.setCollidable(false);
            mannequin.setCanPickupItems(false);
            mannequin.setGravity(false);
            mannequin.setMainHand(MainHand.RIGHT);
            mannequin.getEquipment().setItemInOffHand(
                    plugin.items().createBeer(plugin.beer().houseBrand(), 1));
            mannequin.getPersistentDataContainer().set(bartenderKey, PersistentDataType.BYTE, (byte) 1);
        });
        startGaze();
        plugin.getLogger().info("Bartender spawned at " + worldName + " "
                + location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ() + ".");
    }

    public void stop() {
        stopGaze();
        removeAll();
    }

    private void startGaze() {
        stopGaze();
        if (bartender == null || !bartender.isValid()) {
            return;
        }
        gazeTask = Bukkit.getScheduler().runTaskTimer(plugin, this::gaze, 40L, 8L);
    }

    private void stopGaze() {
        if (gazeTask != null) {
            gazeTask.cancel();
            gazeTask = null;
        }
    }

    /** Turn the mannequin's head a little towards the nearest customer. */
    private void gaze() {
        Mannequin mannequin = bartender;
        if (mannequin == null || !mannequin.isValid()) {
            stopGaze();
            return;
        }
        double radius = Math.max(1.0, plugin.getConfig().getDouble("pub.bartender.look-radius", 5.0));
        Player nearest = null;
        double best = radius * radius;
        for (Player player : mannequin.getWorld().getPlayers()) {
            if (player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            double distance = player.getLocation().distanceSquared(mannequin.getLocation());
            if (distance < best) {
                best = distance;
                nearest = player;
            }
        }
        if (nearest == null) {
            return;
        }
        Location eye = mannequin.getEyeLocation();
        Vector direction = nearest.getEyeLocation().toVector().subtract(eye.toVector());
        if (direction.lengthSquared() < 1.0E-4) {
            return;
        }
        Location aim = eye.clone().setDirection(direction);
        Location current = mannequin.getLocation();
        float yaw = turn(current.getYaw(), aim.getYaw(), GAZE_STEP);
        float pitch = current.getPitch()
                + (Math.clamp(aim.getPitch(), -22.0f, 12.0f) - current.getPitch()) * GAZE_STEP;
        if (Math.abs(yaw - current.getYaw()) < 0.4f && Math.abs(pitch - current.getPitch()) < 0.4f) {
            return;
        }
        mannequin.setRotation(yaw, pitch);
    }

    /** Shortest-way yaw interpolation, so 350° to 10° turns two degrees. */
    static float turn(float from, float to, float amount) {
        float delta = ((to - from + 540.0f) % 360.0f) - 180.0f;
        return from + delta * amount;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !isBartender(event.getRightClicked())) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        GuabSounds.play(player, Sound.ENTITY_VILLAGER_YES, 0.8f, 1.0f);
        List<String> messages = plugin.getConfig().getStringList("pub.bartender.messages");
        if (!messages.isEmpty() && ThreadLocalRandom.current().nextInt(100) < 45) {
            String line = messages.get(ThreadLocalRandom.current().nextInt(messages.size()));
            player.sendMessage(Component.text("[Spoons] ", NamedTextColor.GOLD)
                    .append(LEGACY.deserialize(line)));
        }
        if (plugin.getConfig().getBoolean("pub.bartender.menu", true)) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> plugin.beerMenu().open(player));
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (isBartender(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onCombust(EntityCombustEvent event) {
        if (isBartender(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    private boolean isBartender(Entity entity) {
        return entity instanceof Mannequin
                && entity.getPersistentDataContainer().has(bartenderKey, PersistentDataType.BYTE);
    }

    private void removeAll() {
        for (World world : Bukkit.getWorlds()) {
            for (Mannequin mannequin : world.getEntitiesByClass(Mannequin.class)) {
                if (mannequin.getPersistentDataContainer().has(bartenderKey, PersistentDataType.BYTE)) {
                    mannequin.remove();
                }
            }
            // Upgrade path: remove a villager bartender left by an older build.
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                if (villager.getPersistentDataContainer().has(bartenderKey, PersistentDataType.BYTE)) {
                    villager.remove();
                }
            }
        }
        bartender = null;
    }
}
