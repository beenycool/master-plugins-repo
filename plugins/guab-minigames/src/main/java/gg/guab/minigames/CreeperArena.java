package gg.guab.minigames;

import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRules;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Owns the disposable {@code guab_creeper} arena world.
 *
 * <p>The world is real vanilla terrain, so explosions and water behave normally.
 * It is regenerated from scratch on {@code /pit reset} and automatically once it
 * has been empty for the configured number of seconds. Chunk autosave is off;
 * nothing here is meant to survive.</p>
 */
public final class CreeperArena {

    private static final double CENTER = 0.5;
    private static final int SPAWN_ATTEMPTS = 64;

    private final GuabMinigamesPlugin plugin;
    private World world;
    private long emptySince;
    private boolean dirty;

    public CreeperArena(GuabMinigamesPlugin plugin) {
        this.plugin = plugin;
    }

    public String worldName() {
        String configured = plugin.getConfig().getString("creeper.world", "guab_creeper");
        return configured == null || configured.isBlank() ? "guab_creeper" : configured.trim();
    }

    public double borderSize() {
        return Math.max(16.0, plugin.getConfig().getDouble("creeper.border-size", 180.0));
    }

    public double borderRadius() {
        return borderSize() / 2.0;
    }

    public int spawnProtectionSeconds() {
        return Math.max(1, plugin.getConfig().getInt("creeper.spawn-protection-seconds", 4));
    }

    public double minSpawnDistance() {
        return Math.max(0.0, plugin.getConfig().getDouble("creeper.min-spawn-distance", 18.0));
    }

    public int fuseTicks() {
        return Math.max(1, plugin.getConfig().getInt("creeper.fuse-ticks", 30));
    }

    public int tntFuseTicks() {
        return Math.max(1, plugin.getConfig().getInt("creeper.tnt-fuse-ticks", 40));
    }

    public int emptyResetSeconds() {
        return Math.max(0, plugin.getConfig().getInt("creeper.empty-reset-seconds", 120));
    }

    public World world() {
        return world;
    }

    public boolean isArenaWorld(World candidate) {
        return candidate != null && candidate.getName().equalsIgnoreCase(worldName());
    }

    /**
     * Returns the loaded arena world, creating it (and applying every rule)
     * when it is not loaded yet. Returns {@code null} when the world cannot be
     * created, which the caller must treat as "pit unavailable".
     */
    public synchronized World ensureWorld() {
        World loaded = Bukkit.getWorld(worldName());
        if (loaded == null) {
            try {
                loaded = new WorldCreator(worldName())
                        .environment(World.Environment.NORMAL)
                        .type(WorldType.NORMAL)
                        .generateStructures(false)
                        .seed(ThreadLocalRandom.current().nextLong())
                        .createWorld();
            } catch (RuntimeException exception) {
                plugin.getLogger().severe("Could not create creeper arena world '"
                        + worldName() + "': " + exception.getMessage());
                return null;
            }
        }
        if (loaded == null) {
            plugin.getLogger().severe("Could not create creeper arena world '" + worldName() + "'.");
            return null;
        }
        applySettings(loaded);
        world = loaded;
        return loaded;
    }

    @SuppressWarnings("removal")
    private void applySettings(World arena) {
        arena.setAutoSave(false);
        arena.setDifficulty(Difficulty.HARD);
        arena.setPVP(true);

        WorldBorder border = arena.getWorldBorder();
        border.setCenter(CENTER, CENTER);
        border.setSize(borderSize());
        border.setWarningDistance(0);
        border.setWarningTimeTicks(0);
        border.setDamageBuffer(0.0);
        border.setDamageAmount(0.0);

        arena.setGameRule(GameRules.SPAWN_MOBS, false);
        arena.setGameRule(GameRules.SPAWN_MONSTERS, false);
        arena.setGameRule(GameRules.SPAWN_PATROLS, false);
        arena.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        arena.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        arena.setGameRule(GameRules.SPAWN_WARDENS, false);
        arena.setGameRule(GameRules.ADVANCE_TIME, false);
        arena.setGameRule(GameRules.ADVANCE_WEATHER, false);
        arena.setGameRule(GameRules.BLOCK_DROPS, false);
        arena.setGameRule(GameRules.KEEP_INVENTORY,
                plugin.getConfig().getBoolean("battlepit.keep-inventory", true));
        arena.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        arena.setGameRule(GameRules.SHOW_DEATH_MESSAGES, false);
        // Random ticks and fire spread are the two things that keep a crater
        // field changing after the fight has moved on. Blocks still explode.
        arena.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        arena.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        // Explicit even though they are the vanilla defaults: a stale level.dat
        // must not stop creepers from blowing holes in the terrain.
        arena.setGameRule(GameRules.MOB_GRIEFING, true);
        arena.setGameRule(GameRules.TNT_EXPLODES, true);
        arena.setGameRule(GameRules.ENDER_PEARLS_VANISH_ON_DEATH, false);

        arena.setTime(6000L);
        arena.setStorm(false);
        arena.setThundering(false);
    }

    /**
     * Unloads the world without saving, deletes its folder and generates a new
     * one with a fresh seed. Any player still inside is moved to the main world
     * spawn first so the unload can succeed.
     */
    public synchronized boolean reset() {
        World current = Bukkit.getWorld(worldName());
        if (current != null) {
            for (Player player : new ArrayList<>(current.getPlayers())) {
                Location target = exitTarget();
                if (target == null || isArenaWorld(target.getWorld())) {
                    target = Bukkit.getWorlds().getFirst().getSpawnLocation();
                }
                player.teleport(target);
                player.setFallDistance(0);
            }
            if (!Bukkit.unloadWorld(current, false)) {
                plugin.getLogger().warning("Could not unload creeper arena world '"
                        + current.getName() + "'; reset aborted.");
                emptySince = System.currentTimeMillis();
                return false;
            }
        }
        world = null;
        emptySince = 0L;
        dirty = false;
        if (!deleteFolder(worldName())) {
            return false;
        }
        boolean regenerated = ensureWorld() != null;
        if (regenerated) {
            plugin.getLogger().info("Creeper arena '" + worldName() + "' regenerated.");
        }
        return regenerated;
    }

    private Location exitTarget() {
        BattlePit pit = plugin.pit();
        if (pit != null) {
            return pit.exit();
        }
        return Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    private boolean deleteFolder(String name) {
        Path base = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path target = base.resolve(name).normalize();
        if (target.equals(base) || !target.startsWith(base)) {
            plugin.getLogger().warning("Refusing to delete suspicious world path: " + target);
            return false;
        }
        if (!Files.exists(target)) {
            return true;
        }
        AtomicBoolean failed = new AtomicBoolean();
        try (Stream<Path> walk = Files.walk(target)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    failed.set(true);
                    plugin.getLogger().warning("Could not delete " + path + ": " + exception.getMessage());
                }
            });
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not walk arena world folder " + target + ": "
                    + exception.getMessage());
            return false;
        }
        return !failed.get();
    }

    /** Marks the arena as used so the empty timer can retire it later. */
    public void markUsed() {
        dirty = true;
        emptySince = 0L;
    }

    /** Called once per second by the pit tick. */
    public void tickEmpty(boolean empty) {
        if (!dirty || world == null) {
            return;
        }
        int seconds = emptyResetSeconds();
        if (seconds <= 0) {
            return;
        }
        if (!empty) {
            emptySince = 0L;
            return;
        }
        long now = System.currentTimeMillis();
        if (emptySince == 0L) {
            emptySince = now;
            return;
        }
        if (now - emptySince >= seconds * 1000L) {
            plugin.getLogger().info("Creeper arena has been empty; regenerating.");
            reset();
        }
    }

    public void stop() {
        world = null;
        emptySince = 0L;
        dirty = false;
    }

    /**
     * Picks a dry, solid surface inside the inner 60% of the border, keeping the
     * configured distance from every other fighter. Falls back to the surface at
     * 0,0 when no random candidate passes.
     */
    public Location randomSpawn(java.util.Collection<? extends Player> fighters) {
        World arena = ensureWorld();
        if (arena == null) {
            return null;
        }
        List<Fighter> points = new ArrayList<>();
        if (fighters != null) {
            for (Player fighter : fighters) {
                if (fighter != null) {
                    points.add(new Fighter(fighter.getLocation().getX(), fighter.getLocation().getZ()));
                }
            }
        }
        double radius = borderSize() * 0.3;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < SPAWN_ATTEMPTS; attempt++) {
            double x = CENTER + (random.nextDouble() * 2.0 - 1.0) * radius;
            double z = CENTER + (random.nextDouble() * 2.0 - 1.0) * radius;
            if (!isAcceptable(x, z, borderSize(), points, minSpawnDistance())) {
                continue;
            }
            Location surface = surfaceAt(arena, x, z);
            if (surface != null) {
                return surface;
            }
        }
        Location fallback = surfaceAt(arena, CENTER, CENTER);
        if (fallback == null) {
            fallback = new Location(arena, CENTER,
                    arena.getHighestBlockYAt(0, 0, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1.0, CENTER);
        }
        return fallback;
    }

    private static Location surfaceAt(World world, double x, double z) {
        Location probe = new Location(world, x, 0.0, z);
        int y = world.getHighestBlockYAt(probe, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block ground = world.getBlockAt(new Location(world, Math.floor(x), y, Math.floor(z)));
        if (ground.isEmpty() || ground.isLiquid() || !ground.getType().isSolid()) {
            return null;
        }
        if (ground.getType() == Material.MAGMA_BLOCK
                || ground.getType() == Material.CACTUS
                || ground.getType() == Material.POWDER_SNOW
                || ground.getType() == Material.FIRE
                || ground.getType() == Material.SWEET_BERRY_BUSH
                || ground.getType() == Material.CAMPFIRE
                || ground.getType() == Material.SOUL_CAMPFIRE) {
            return null;
        }
        Block feet = ground.getRelative(BlockFace.UP);
        Block head = feet.getRelative(BlockFace.UP);
        if (feet.isLiquid() || head.isLiquid() || !feet.isPassable() || !head.isPassable()) {
            return null;
        }
        return new Location(world, Math.floor(x) + 0.5, feet.getY(), Math.floor(z) + 0.5);
    }

    /** Inside the inner 60% of the border radius (30% of the border width). */
    static boolean insideSpawnZone(double x, double z, double borderSize) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(borderSize) || borderSize <= 0.0) {
            return false;
        }
        double radius = borderSize * 0.3;
        return Math.abs(x - CENTER) <= radius && Math.abs(z - CENTER) <= radius;
    }

    static boolean clearOfFighters(double x, double z, List<Fighter> fighters, double minDistance) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(minDistance) || minDistance < 0.0) {
            return false;
        }
        if (fighters == null) {
            return true;
        }
        double limit = minDistance * minDistance;
        for (Fighter fighter : fighters) {
            if (fighter == null) {
                continue;
            }
            double dx = x - fighter.x();
            double dz = z - fighter.z();
            if (dx * dx + dz * dz < limit) {
                return false;
            }
        }
        return true;
    }

    static boolean isAcceptable(double x, double z, double borderSize,
                                List<Fighter> fighters, double minDistance) {
        return insideSpawnZone(x, z, borderSize) && clearOfFighters(x, z, fighters, minDistance);
    }

    /** Horizontal position of a fighter, kept free of Bukkit types for tests. */
    public record Fighter(double x, double z) {
    }
}
