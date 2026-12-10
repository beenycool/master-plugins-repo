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
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.BiomeSearchResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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

    private static final double DEFAULT_CENTER = 0.5;
    private static final int BIOME_SEARCH_RADIUS = 2048;
    private static final double DESERT_CENTRE_RADIUS = 64.0;
    private static final double DESERT_WIDE_RADIUS = 128.0;
    private static final double DESERT_SEARCH_STEP = 16.0;
    private static final double DESERT_WIDE_STEP = 32.0;
    private static final int SPAWN_ATTEMPTS = 64;
    private static final int ARENA_SEED_ATTEMPTS = 8;
    private static final double BORDER_SCAN_STEP = 8.0;
    private static final double MIN_BORDER_SIZE = 16.0;
    private static final double MAX_BORDER_SIZE = 1024.0;
    private static final int MAX_SCAN_POINTS = 65_536;
    private static final String ARENA_MARKER = ".guab-creeper-arena";
    private static final Set<Material> AIR_MATERIALS = Set.of(
            Material.AIR,
            Material.CAVE_AIR,
            Material.VOID_AIR);
    private static final Set<Material> UNSAFE_GROUND = Set.of(
            Material.WATER,
            Material.LAVA,
            Material.MAGMA_BLOCK,
            Material.CACTUS,
            Material.POWDER_SNOW,
            Material.FIRE,
            Material.SWEET_BERRY_BUSH,
            Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE);

    private final GuabMinigamesPlugin plugin;
    private World world;
    private Location anchor;
    private World validatedWorld;
    private double validatedBorderSize;
    private double centerX = DEFAULT_CENTER;
    private double centerZ = DEFAULT_CENTER;
    private long emptySince;
    private boolean dirty;

    public CreeperArena(GuabMinigamesPlugin plugin) {
        this.plugin = plugin;
    }

    public String worldName() {
        String configured = plugin.getConfig().getString("creeper.world", "guab_creeper");
        return configured == null || configured.isBlank() ? "guab_creeper" : configured.trim();
    }

    /**
     * Preferred arena biome. {@code desert} relocates the centre to the nearest
     * desert; {@code any} keeps the historical 0.5/0.5 normal-terrain centre.
     */
    public String biome() {
        String configured = plugin.getConfig().getString("creeper.biome", "desert");
        if (configured == null || configured.isBlank()) {
            return "desert";
        }
        return configured.trim().toLowerCase(Locale.ROOT);
    }

    public boolean desertPreferred() {
        // Anything other than the explicit "any" opt-out keeps the desert
        // default, including a missing or misspelled value.
        return !"any".equals(biome());
    }

    /** Horizontal centre of the arena border. */
    public double centerX() {
        return centerX;
    }

    /** Horizontal centre of the arena border. */
    public double centerZ() {
        return centerZ;
    }

    /** Biome under the current centre, for status displays. */
    public String centerBiomeName() {
        World arena = world != null ? world : Bukkit.getWorld(worldName());
        if (arena == null) {
            return "unknown";
        }
        return arena.getBiome((int) Math.floor(centerX), (int) Math.floor(centerZ))
                .getKey().toString();
    }

    /** Maximum surface height variation for a mostly-even arena. */
    public int maxHeightVariation() {
        return Math.max(1, plugin.getConfig().getInt("creeper.max-height-variation", 15));
    }

    public double borderSize() {
        double configured = plugin.getConfig().getDouble("creeper.border-size", 180.0);
        if (!Double.isFinite(configured)) {
            configured = 180.0;
        }
        return Math.min(MAX_BORDER_SIZE, Math.max(MIN_BORDER_SIZE, configured));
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
     * True when the arena exists on disk, whether or not Bukkit has loaded it
     * yet. Paper 26.3 keeps every world as a dimension of the level root
     * ({@code world/dimensions/minecraft/<name>}) instead of a top-level
     * folder, so both layouts are checked.
     */
    public boolean existsOnDisk() {
        if (Files.isDirectory(legacyFolder(worldName()))) {
            return true;
        }
        Path dimension = dimensionFolder(worldName());
        return dimension != null && Files.isDirectory(dimension);
    }

    /**
     * Returns the loaded arena world, creating it (and applying every rule)
     * when it is not loaded yet.
     *
     * <p>Every world is validated against the inner land probes before it is
     * handed out. A seed that puts the arena heart under an ocean used to be
     * accepted and spawned players on the water surface; such a world is now
     * unloaded without saving, deleted and replaced. Existing worlds (including
     * one loaded at plugin enable) take the same path. Several seeds are tried
     * before the pit is declared unavailable.</p>
     */
    public synchronized World ensureWorld() {
        World loaded = Bukkit.getWorld(worldName());
        if (loaded != null) {
            if (loaded != validatedWorld || borderSize() != validatedBorderSize) {
                // The border centre is persisted with the world. Reuse it so a
                // desert arena generated at, say, x=1200 validates after a restart.
                Location persisted = loaded.getWorldBorder().getCenter();
                double cx = centerX;
                double cz = centerZ;
                if (persisted != null && Double.isFinite(persisted.getX())
                        && Double.isFinite(persisted.getZ())) {
                    cx = persisted.getX();
                    cz = persisted.getZ();
                }
                LandCandidate land = evaluateLand(loaded, cx, cz);
                boolean biomeOk = biomeAcceptable(loaded, cx, cz);
                if (land == null || !biomeOk) {
                    plugin.getLogger().warning("Creeper arena '" + worldName()
                            + "' has no safe " + (desertPreferred() ? "desert " : "")
                            + "land; discarding it and generating a new seed.");
                    if (!discardWorld(loaded)) {
                        return null;
                    }
                    return generateWorld();
                }
                adopt(loaded, land, cx, cz);
                String kind = desertPreferred() && !isDesert(loaded, cx, cz)
                        ? "desert fallback" : "arena";
                if (land.variation() > maxHeightVariation()) {
                    plugin.getLogger().info("Existing creeper " + kind + " '" + worldName()
                            + "' kept at " + formatCentre(cx, cz) + " with height variation "
                            + land.variation() + " blocks (above the "
                            + maxHeightVariation() + "-block preference).");
                } else {
                    plugin.getLogger().info("Existing creeper " + kind + " '" + worldName()
                            + "' kept at " + formatCentre(cx, cz) + " with height variation "
                            + land.variation() + " blocks.");
                }
            } else {
                applySettings(loaded, centerX, centerZ);
            }
            world = loaded;
            return loaded;
        }
        return generateWorld();
    }

    /** Applies the chosen centre and records the validated arena. */
    private void adopt(World arena, LandCandidate land, double cx, double cz) {
        centerX = cx;
        centerZ = cz;
        applySettings(arena, cx, cz);
        arena.setSpawnLocation(land.center());
        anchor = land.center();
        validatedWorld = arena;
        validatedBorderSize = borderSize();
        world = arena;
        writeArenaMarker(arena);
    }

    /** Marks the folder as belonging to this arena, so deletion can verify it. */
    private void writeArenaMarker(World arena) {
        Path marker = arena.getWorldFolder().toPath().resolve(ARENA_MARKER);
        String content = "world=" + arena.getName() + System.lineSeparator()
                + "centre=" + formatCentre(centerX, centerZ) + System.lineSeparator()
                + "biome=" + markerBiome(arena, centerX, centerZ) + System.lineSeparator();
        try {
            Files.writeString(marker, content);
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not write creeper arena marker " + marker
                    + ": " + exception.getMessage());
        }
    }

    /** The biome label stored in the marker for the current arena centre. */
    private String markerBiome(World arena, double cx, double cz) {
        if (isDesert(arena, cx, cz)) {
            return "desert";
        }
        return desertPreferred() ? "desert-fallback" : "any";
    }

    /**
     * Desert arenas must have desert at the persisted centre. A non-desert
     * world is only accepted when it carries the marker from a generation that
     * deliberately fell back after finding no desert in any seed.
     */
    private boolean biomeAcceptable(World arena, double cx, double cz) {
        if (!desertPreferred() || isDesert(arena, cx, cz)) {
            return true;
        }
        return "desert-fallback".equals(markerValue(readArenaMarker(arena), "biome"));
    }

    private String readArenaMarker(World arena) {
        Path marker = arena.getWorldFolder().toPath().resolve(ARENA_MARKER);
        if (!Files.isRegularFile(marker)) {
            return null;
        }
        try {
            return Files.readString(marker);
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not read creeper arena marker " + marker
                    + ": " + exception.getMessage());
            return null;
        }
    }

    /** Tiny key=value reader for the arena marker, kept pure for tests. */
    static String markerValue(String content, String key) {
        if (content == null || key == null) {
            return null;
        }
        for (String line : content.split("\\R")) {
            int equals = line.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            if (line.substring(0, equals).trim().equals(key)) {
                String value = line.substring(equals + 1).trim();
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    /**
     * Creates fresh seeds until one has safe land, discarding ocean-only and
     * uneven attempts. No rejected world is kept loaded: Paper returns an
     * already-registered world for a duplicate name, so a kept fallback would
     * be deleted out from under the next attempt. The flattest seed is recorded
     * instead and rebuilt from scratch only if no seed meets the target.
     */
    private World generateWorld() {
        if (existsOnDisk()) {
            // An unloaded folder is the old arena, not one of the fresh seeds:
            // load it only to validate it, then delete it before the seed loop.
            World existing = createWorld(ThreadLocalRandom.current().nextLong());
            if (existing == null) {
                return null;
            }
            Location persisted = existing.getWorldBorder().getCenter();
            double cx = centerX;
            double cz = centerZ;
            if (persisted != null && Double.isFinite(persisted.getX())
                    && Double.isFinite(persisted.getZ())) {
                cx = persisted.getX();
                cz = persisted.getZ();
            }
            applySettings(existing, cx, cz);
            LandCandidate land = evaluateLand(existing, cx, cz);
            boolean biomeOk = biomeAcceptable(existing, cx, cz);
            if (land != null && biomeOk) {
                adopt(existing, land, cx, cz);
                plugin.getLogger().info("Existing creeper arena '" + worldName()
                        + "' kept at " + formatCentre(cx, cz) + " with height variation "
                        + land.variation() + " blocks.");
                return existing;
            }
            plugin.getLogger().warning("Existing creeper arena '" + worldName()
                    + "' has no safe " + (desertPreferred() ? "desert " : "")
                    + "land; discarding it.");
            if (!discardWorld(existing)) {
                return null;
            }
        }
        int limit = maxHeightVariation();
        List<SeedCandidate> fallbacks = new ArrayList<>();
        boolean desertSeen = false;
        for (int attempt = 1; attempt <= ARENA_SEED_ATTEMPTS; attempt++) {
            long seed = ThreadLocalRandom.current().nextLong();
            World created = createWorld(seed);
            if (created == null) {
                if (fallbacks.isEmpty()) {
                    return null;
                }
                break;
            }
            applySettings(created, DEFAULT_CENTER, DEFAULT_CENTER);
            LandCandidate land;
            double cx = DEFAULT_CENTER;
            double cz = DEFAULT_CENTER;
            boolean desertCentre = false;
            if (desertPreferred()) {
                Location desert = locateDesert(created);
                if (desert != null) {
                    desertSeen = true;
                    DesertCandidate candidate = findDesertCentre(created, desert, limit);
                    if (candidate != null) {
                        cx = candidate.centerX();
                        cz = candidate.centerZ();
                        land = candidate.land();
                        desertCentre = true;
                    } else {
                        land = null;
                    }
                } else {
                    // No desert in this seed: keep its normal land as a last
                    // resort, but try the remaining seeds for a desert first.
                    land = evaluateLand(created, DEFAULT_CENTER, DEFAULT_CENTER);
                }
            } else {
                land = evaluateLand(created, DEFAULT_CENTER, DEFAULT_CENTER);
            }
            boolean acceptable = land != null && land.variation() <= limit
                    && (!desertPreferred() || desertCentre);
            if (acceptable) {
                adopt(created, land, cx, cz);
                plugin.getLogger().info("Creeper arena seed " + seed + " accepted: "
                        + (desertCentre ? "desert centre " + formatCentre(cx, cz) + ", " : "")
                        + "height variation " + land.variation() + " blocks ("
                        + land.minY() + "-" + land.maxY() + ").");
                return created;
            }
            if (land != null) {
                fallbacks.add(new SeedCandidate(seed, cx, cz, land.variation(),
                        land.minY(), land.maxY(), desertCentre));
                if (desertPreferred() && !desertCentre) {
                    plugin.getLogger().info("Creeper arena seed " + seed
                            + " has no desert within " + BIOME_SEARCH_RADIUS
                            + " blocks; trying another seed.");
                } else {
                    plugin.getLogger().warning("Creeper arena seed attempt " + attempt + "/"
                            + ARENA_SEED_ATTEMPTS + " (seed " + seed
                            + ") is uneven (variation " + land.variation()
                            + " blocks); discarding it.");
                }
            } else {
                plugin.getLogger().warning("Creeper arena seed attempt " + attempt + "/"
                        + ARENA_SEED_ATTEMPTS + " (seed " + seed
                        + ") produced no safe land; retrying with a fresh seed.");
            }
            if (!discardWorld(created)) {
                plugin.getLogger().severe("Could not discard rejected creeper arena world '"
                        + worldName() + "'; aborting generation.");
                return null;
            }
        }
        for (SeedCandidate candidate : rankFallbacks(fallbacks)) {
            World created = createWorld(candidate.seed());
            if (created == null) {
                continue;
            }
            applySettings(created, candidate.centerX(), candidate.centerZ());
            LandCandidate land = evaluateLand(created, candidate.centerX(), candidate.centerZ());
            boolean biomeOk = !candidate.desertCentre()
                    || isDesert(created, candidate.centerX(), candidate.centerZ());
            if (land != null && biomeOk) {
                adopt(created, land, candidate.centerX(), candidate.centerZ());
                if (!desertPreferred()) {
                    plugin.getLogger().warning("No seed met the " + limit
                            + "-block height target; using the flattest fallback (seed "
                            + candidate.seed() + ", variation " + land.variation() + ").");
                } else if (!desertSeen) {
                    plugin.getLogger().warning("No desert within " + BIOME_SEARCH_RADIUS
                            + " blocks of any creeper arena seed; using the flattest "
                            + "normal-terrain fallback (seed " + candidate.seed()
                            + ", variation " + land.variation() + ").");
                } else if (candidate.desertCentre()) {
                    plugin.getLogger().warning("No desert seed met the " + limit
                            + "-block height target; using the flattest desert fallback (seed "
                            + candidate.seed() + ", variation " + land.variation() + ").");
                } else {
                    plugin.getLogger().warning("No desert seed met the " + limit
                            + "-block height target; using the flattest normal-terrain fallback "
                            + "(seed " + candidate.seed() + ", variation "
                            + land.variation() + ").");
                }
                return created;
            }
            if (!discardWorld(created)) {
                return null;
            }
        }
        plugin.getLogger().severe("Could not generate a creeper arena with safe land in "
                + ARENA_SEED_ATTEMPTS + " seeds for '" + worldName() + "'.");
        return null;
    }

    /**
     * All seed attempts that were not accepted, flattest first. Only the seed
     * and probe coordinates are kept; the worlds themselves are deleted
     * immediately so a later attempt can reuse the name.
     */
    static List<SeedCandidate> rankFallbacks(List<SeedCandidate> candidates) {
        List<SeedCandidate> ranked = new ArrayList<>();
        if (candidates != null) {
            for (SeedCandidate candidate : candidates) {
                if (candidate != null) {
                    ranked.add(candidate);
                }
            }
        }
        ranked.sort(Comparator.comparingInt(SeedCandidate::variation));
        return List.copyOf(ranked);
    }

    /**
     * Finds the nearest desert to the arena origin. A missing desert is not
     * fatal: generation tries the remaining seeds, then falls back to the
     * historical 0.5 centre with one warning.
     */
    private Location locateDesert(World arena) {
        try {
            // The sample intervals matter: the Location/Biome convenience
            // overload probes every 8 blocks and blocks the server thread for
            // over a minute at a 2048-block radius. Paper's BiomeSearchResult
            // form with 32/64 intervals is the same search, ~16x cheaper.
            BiomeSearchResult found = arena.locateNearestBiome(
                    new Location(arena, 0.0, 64.0, 0.0),
                    BIOME_SEARCH_RADIUS, 32, 64, Biome.DESERT);
            if (found != null) {
                return found.getLocation();
            }
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Creeper arena desert search failed: "
                    + exception.getMessage());
        }
        return null;
    }

    /**
     * Samples a square spiral around the located desert point (nearest first,
     * then a wider ring if the desert is hilly) and returns the flattest safe
     * candidate. Candidates must still be desert at the centre column.
     */
    private DesertCandidate findDesertCentre(World arena, Location desert, int limit) {
        double baseX = Math.floor(desert.getX()) + 0.5;
        double baseZ = Math.floor(desert.getZ()) + 0.5;
        DesertCandidate best = searchDesertRing(arena, baseX, baseZ,
                DESERT_CENTRE_RADIUS, DESERT_SEARCH_STEP, limit, null);
        if (best != null && best.land().variation() <= limit) {
            return best;
        }
        DesertCandidate wider = searchDesertRing(arena, baseX, baseZ,
                DESERT_WIDE_RADIUS, DESERT_WIDE_STEP, limit, best);
        return wider != null ? wider : best;
    }

    private DesertCandidate searchDesertRing(World arena, double baseX, double baseZ,
                                             double radius, double step, int limit,
                                             DesertCandidate best) {
        for (ScanPoint offset : centreSpiral(radius, step)) {
            double cx = baseX + offset.x();
            double cz = baseZ + offset.z();
            if (!isDesert(arena, cx, cz)) {
                continue;
            }
            LandCandidate land = evaluateLand(arena, cx, cz);
            if (land == null) {
                continue;
            }
            DesertCandidate candidate = new DesertCandidate(cx, cz, land);
            if (land.variation() <= limit) {
                return candidate;
            }
            if (best == null || land.variation() < best.land().variation()) {
                best = candidate;
            }
        }
        return best;
    }

    private static boolean isDesert(World arena, double x, double z) {
        return Biome.DESERT.equals(arena.getBiome(
                (int) Math.floor(x), (int) Math.floor(z)));
    }

    private static String formatCentre(double x, double z) {
        return String.format(Locale.ROOT, "%.1f/%.1f", x, z);
    }

    private World createWorld(long seed) {
        try {
            World created = new WorldCreator(worldName())
                    .environment(World.Environment.NORMAL)
                    .type(WorldType.NORMAL)
                    .generatorSettings("{}")
                    .generateStructures(false)
                    .seed(seed)
                    .createWorld();
            if (created == null) {
                plugin.getLogger().severe("Could not create creeper arena world '"
                        + worldName() + "'.");
            }
            return created;
        } catch (RuntimeException exception) {
            plugin.getLogger().severe("Could not create creeper arena world '"
                    + worldName() + "': " + exception.getMessage());
            return null;
        }
    }

    /**
     * Moves anyone inside to the pit exit, unloads the world without saving and
     * deletes its folder so the next generation starts clean.
     */
    private boolean discardWorld(World arena) {
        Path folder = arena.getWorldFolder().toPath().toAbsolutePath().normalize();
        evacuate(arena);
        if (!Bukkit.unloadWorld(arena, false)) {
            plugin.getLogger().warning("Could not unload creeper arena world '"
                    + arena.getName() + "'; keeping it.");
            return false;
        }
        world = null;
        validatedWorld = null;
        validatedBorderSize = 0.0;
        centerX = DEFAULT_CENTER;
        centerZ = DEFAULT_CENTER;
        anchor = null;
        emptySince = 0L;
        dirty = false;
        return deleteWorldFolders(arena.getName(), folder);
    }

    private void evacuate(World arena) {
        for (Player player : new ArrayList<>(arena.getPlayers())) {
            Location target = exitTarget();
            if (target == null || isArenaWorld(target.getWorld())) {
                target = Bukkit.getWorlds().getFirst().getSpawnLocation();
            }
            player.teleport(target);
            player.setFallDistance(0);
        }
    }

    @SuppressWarnings("removal")
    private void applySettings(World arena, double cx, double cz) {
        arena.setAutoSave(false);
        arena.setDifficulty(Difficulty.HARD);
        arena.setPVP(true);

        WorldBorder border = arena.getWorldBorder();
        border.setCenter(cx, cz);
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
        Path folder = current == null
                ? dimensionFolder(worldName())
                : current.getWorldFolder().toPath().toAbsolutePath().normalize();
        if (current != null) {
            evacuate(current);
            if (!Bukkit.unloadWorld(current, false)) {
                plugin.getLogger().warning("Could not unload creeper arena world '"
                        + current.getName() + "'; reset aborted.");
                emptySince = System.currentTimeMillis();
                return false;
            }
        }
        world = null;
        validatedWorld = null;
        validatedBorderSize = 0.0;
        centerX = DEFAULT_CENTER;
        centerZ = DEFAULT_CENTER;
        anchor = null;
        emptySince = 0L;
        dirty = false;
        if (!deleteWorldFolders(worldName(), folder)) {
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

    /** Server root, where legacy per-world folders live. */
    private Path serverRoot() {
        return Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
    }

    /** Legacy Bukkit layout: {@code <server>/<worldName>}. */
    private Path legacyFolder(String name) {
        return serverRoot().resolve(name).normalize();
    }

    /**
     * Paper 26.3 layout: worlds are dimensions of the level root, at
     * {@code <levelRoot>/dimensions/<namespace>/<key>}. Returns {@code null}
     * when no world is loaded yet (early startup).
     */
    private Path dimensionFolder(String name) {
        if (Bukkit.getWorlds().isEmpty()) {
            return null;
        }
        World main = Bukkit.getWorlds().getFirst();
        Path root = levelRoot(main);
        var key = new WorldCreator(name).key();
        return root.resolve("dimensions")
                .resolve(key.getNamespace())
                .resolve(key.getKey())
                .normalize();
    }

    /**
     * Paper 26.3 also stores the overworld as a dimension
     * ({@code <levelRoot>/dimensions/minecraft/overworld}), so the main world
     * folder is one level below the folder that holds every dimension. On
     * older layouts the main world folder is itself the level root.
     */
    private static Path levelRoot(World main) {
        Path folder = main.getWorldFolder().toPath().toAbsolutePath().normalize();
        Path namespace = folder.getParent();
        Path dimensions = namespace == null ? null : namespace.getParent();
        if (dimensions != null && dimensions.getFileName() != null
                && "dimensions".equals(dimensions.getFileName().toString())) {
            Path root = dimensions.getParent();
            if (root != null) {
                return root;
            }
        }
        return folder;
    }

    /** Deletes the world's actual folder plus any stale legacy folder. */
    private boolean deleteWorldFolders(String name, Path actual) {
        if (!isSafeWorldName(name)) {
            plugin.getLogger().warning("Refusing to delete creeper arena folders for unsafe world name: "
                    + name);
            return false;
        }
        boolean ok = true;
        if (actual != null) {
            ok = deleteFolder(actual);
        }
        Path legacy = legacyFolder(name);
        if (!legacy.equals(actual)) {
            ok = deleteFolder(legacy) && ok;
        }
        return ok;
    }

    private boolean deleteFolder(Path target) {
        Path base = serverRoot();
        Path normalized = target.toAbsolutePath().normalize();
        if (normalized.equals(base) || !normalized.startsWith(base)) {
            plugin.getLogger().warning("Refusing to delete suspicious world path: " + normalized);
            return false;
        }
        if (isProtectedWorldPath(normalized, protectedWorldFolders())) {
            plugin.getLogger().warning("Refusing to delete a loaded world or level folder: "
                    + normalized);
            return false;
        }
        if (!isExpectedArenaFolder(normalized)) {
            plugin.getLogger().warning("Refusing to delete a folder that is not the creeper arena: "
                    + normalized);
            return false;
        }
        if (!Files.exists(normalized)) {
            return true;
        }
        AtomicBoolean failed = new AtomicBoolean();
        try (Stream<Path> walk = Files.walk(normalized)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    failed.set(true);
                    plugin.getLogger().warning("Could not delete " + path + ": " + exception.getMessage());
                }
            });
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not walk arena world folder " + normalized + ": "
                    + exception.getMessage());
            return false;
        }
        return !failed.get();
    }

    /**
     * A world name must be a single folder component. Anything that can escape
     * the server root, or address its parent, is refused before any path work.
     */
    static boolean isSafeWorldName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        if (name.equals(".") || name.equals("..")) {
            return false;
        }
        if (name.indexOf('\0') >= 0
                || name.indexOf('/') >= 0
                || name.indexOf('\\') >= 0
                || name.contains("..")) {
            return false;
        }
        return true;
    }

    /** True when the path is exactly one of the protected world/level folders. */
    static boolean isProtectedWorldPath(Path target, Collection<Path> protectedFolders) {
        if (target == null) {
            return true;
        }
        Path normalized = target.toAbsolutePath().normalize();
        if (protectedFolders == null) {
            return false;
        }
        for (Path folder : protectedFolders) {
            if (folder != null
                    && normalized.equals(folder.toAbsolutePath().normalize())) {
                return true;
            }
        }
        return false;
    }

    /** Every loaded world folder, the server root and the main level root. */
    private Set<Path> protectedWorldFolders() {
        Set<Path> protectedFolders = new HashSet<>();
        protectedFolders.add(serverRoot());
        for (World candidate : Bukkit.getWorlds()) {
            protectedFolders.add(candidate.getWorldFolder().toPath()
                    .toAbsolutePath().normalize());
        }
        if (!Bukkit.getWorlds().isEmpty()) {
            Path mainLevel = levelRoot(Bukkit.getWorlds().getFirst());
            protectedFolders.add(mainLevel.toAbsolutePath().normalize());
            protectedFolders.add(mainLevel.resolve("dimensions")
                    .toAbsolutePath().normalize());
        }
        return protectedFolders;
    }

    /**
     * The folder must be the configured arena's legacy path, its exact Paper
     * dimension path, or carry the marker written when the arena was adopted.
     */
    private boolean isExpectedArenaFolder(Path folder) {
        String name = worldName();
        return isExpectedArenaFolder(folder, legacyFolder(name), dimensionFolder(name),
                Files.isRegularFile(folder.resolve(ARENA_MARKER)));
    }

    /** Pure half of the folder-ownership guard, exposed for tests. */
    static boolean isExpectedArenaFolder(Path folder, Path legacy, Path dimension,
                                         boolean markerPresent) {
        if (folder == null) {
            return false;
        }
        Path normalized = folder.toAbsolutePath().normalize();
        if (legacy != null && normalized.equals(legacy.toAbsolutePath().normalize())) {
            return true;
        }
        if (dimension != null
                && normalized.equals(dimension.toAbsolutePath().normalize())) {
            return true;
        }
        return markerPresent;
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
        anchor = null;
        validatedWorld = null;
        validatedBorderSize = 0.0;
        centerX = DEFAULT_CENTER;
        centerZ = DEFAULT_CENTER;
        emptySince = 0L;
        dirty = false;
    }

    /**
     * Picks a dry, solid surface inside the inner 60% of the border, keeping the
     * configured distance from every other fighter.
     *
     * <p>If the inner zone is all liquid (an island around the edge of an ocean
     * seed), the whole square border is scanned as a deterministic spiral, outer
     * ring first. The first pass honours the fighter distance; the second pass
     * relaxes it. There is no raw highest-block fallback any more: {@code null}
     * means the caller must not spawn anyone into the arena.</p>
     */
    public Location randomSpawn(Collection<? extends Player> fighters) {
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
            double x = centerX + (random.nextDouble() * 2.0 - 1.0) * radius;
            double z = centerZ + (random.nextDouble() * 2.0 - 1.0) * radius;
            if (!isAcceptable(x, z, borderSize(), centerX, centerZ, points, minSpawnDistance())) {
                continue;
            }
            Location surface = surfaceAt(arena, x, z);
            if (surface != null) {
                return surface;
            }
        }
        List<ScanPoint> border = borderSpiral(borderSize(), BORDER_SCAN_STEP, centerX, centerZ);
        for (int pass = 0; pass < 2; pass++) {
            boolean keepDistance = pass == 0;
            for (ScanPoint point : border) {
                if (keepDistance
                        && !clearOfFighters(point.x(), point.z(), points, minSpawnDistance())) {
                    continue;
                }
                Location surface = surfaceAt(arena, point.x(), point.z());
                if (surface != null) {
                    return surface;
                }
            }
        }
        plugin.getLogger().warning("Creeper arena '" + worldName()
                + "' has no safe land surface in the whole border scan.");
        return null;
    }

    /**
     * Evaluates a candidate arena around an explicit centre. A 5x5 grid is
     * sampled out to a quarter of the border; the centre must be safe, and at
     * least 21 of the 25 columns must be safe land. The result carries the
     * surface height range so the caller can prefer a mostly-even patch. The
     * same probe validates existing worlds (at their persisted border centre)
     * and ranks new desert candidates.
     */
    private LandCandidate evaluateLand(World arena, double cx, double cz) {
        double radius = Math.min(24.0, borderSize() * 0.15);
        double step = Math.max(4.0, radius / 2.0);
        Location centre = surfaceAt(arena, cx, cz);
        if (centre == null) {
            return null;
        }
        int safe = 0;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int ix = -2; ix <= 2; ix++) {
            for (int iz = -2; iz <= 2; iz++) {
                Location surface = surfaceAt(arena, cx + ix * step, cz + iz * step);
                if (surface == null) {
                    continue;
                }
                safe++;
                min = Math.min(min, surface.getBlockY());
                max = Math.max(max, surface.getBlockY());
            }
        }
        if (safe < 21) {
            return null;
        }
        return new LandCandidate(centre, Math.max(0, max - min), min, max);
    }

    /** A safe centre plus the surface height range of its 5x5 sample. */
    record LandCandidate(Location center, int variation, int minY, int maxY) {
    }

    /** A seed that missed the height target, kept only as probe coordinates. */
    record SeedCandidate(long seed, double centerX, double centerZ,
                         int variation, int minY, int maxY, boolean desertCentre) {
    }

    /** A flat desert patch and its probe result. */
    private record DesertCandidate(double centerX, double centerZ, LandCandidate land) {
    }

    private static Location surfaceAt(World world, double x, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        // A freshly created world has only its spawn chunks. Force generation
        // before reading the heightmap, otherwise every unscanned column probes
        // as an empty/void column and the whole border looks like ocean.
        world.getChunkAt(blockX >> 4, blockZ >> 4);
        int y = world.getHighestBlockYAt(blockX, blockZ, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block ground = world.getBlockAt(new Location(world, Math.floor(x), y, Math.floor(z)));
        Block feet = ground.getRelative(BlockFace.UP);
        Block head = feet.getRelative(BlockFace.UP);
        if (!isSafeSurface(ground.getType(), ground.getType().isSolid(), ground.isLiquid(),
                feet.isPassable(), head.isPassable(), feet.isLiquid(), head.isLiquid())) {
            return null;
        }
        return new Location(world, Math.floor(x) + 0.5, feet.getY(), Math.floor(z) + 0.5);
    }

    /**
     * Pure dry-land predicate shared by live block probes and unit tests. The
     * ground must be a solid, non-liquid block and not a hazard; the feet and
     * head spaces must be passable and free of liquid.
     */
    static boolean isSafeSurface(Material groundType, boolean groundSolid, boolean groundLiquid,
                                 boolean feetPassable, boolean headPassable,
                                 boolean feetLiquid, boolean headLiquid) {
        if (groundType == null || AIR_MATERIALS.contains(groundType) || groundLiquid || !groundSolid) {
            return false;
        }
        if (UNSAFE_GROUND.contains(groundType)) {
            return false;
        }
        return feetPassable && headPassable && !feetLiquid && !headLiquid;
    }

    /** True when the exact block under {@code location} is still a safe surface. */
    public boolean isSafeSpawn(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        World level = location.getWorld();
        Block ground = level.getBlockAt(location.getBlockX(), location.getBlockY() - 1,
                location.getBlockZ());
        Block feet = ground.getRelative(BlockFace.UP);
        Block head = feet.getRelative(BlockFace.UP);
        return isSafeSurface(ground.getType(), ground.getType().isSolid(), ground.isLiquid(),
                feet.isPassable(), head.isPassable(), feet.isLiquid(), head.isLiquid());
    }

    /** The arena world spawn, but only while it is still dry land. */
    public Location safeSpawnLocation() {
        World arena = Bukkit.getWorld(worldName());
        if (arena == null) {
            return null;
        }
        // Prefer the validated candidate. World#getSpawnLocation can be
        // rewritten/clamped by the server and is not a reliable anchor.
        Location spawn = anchor;
        if (spawn == null || !arena.equals(spawn.getWorld()) || !isSafeSpawn(spawn)) {
            spawn = arena.getSpawnLocation();
        }
        if (!isSafeSpawn(spawn)) {
            return null;
        }
        double radius = borderRadius();
        if (Math.abs(spawn.getX() - centerX) > radius
                || Math.abs(spawn.getZ() - centerZ) > radius) {
            return null;
        }
        return spawn;
    }

    /**
     * Deterministic square spiral covering the arena around an explicit centre,
     * used for both world validation and the spawn fallback. The first ring sits
     * {@code step} blocks inside the border; each further ring moves {@code step}
     * blocks inward. Each ring is walked clockwise from its north-west corner
     * and ends with the centre point. The point count is capped so malformed
     * configuration cannot allocate an unbounded list.
     */
    static List<ScanPoint> borderSpiral(double borderSize, double step,
                                        double centreX, double centreZ) {
        if (!Double.isFinite(borderSize) || borderSize <= 0.0
                || !Double.isFinite(step) || step <= 0.0
                || !Double.isFinite(centreX) || !Double.isFinite(centreZ)) {
            return List.of();
        }
        double half = borderSize / 2.0;
        List<ScanPoint> points = new ArrayList<>();
        outer:
        for (int ring = 1; ring * step < half; ring++) {
            double inset = ring * step;
            double minX = centreX - half + inset;
            double maxX = centreX + half - inset;
            double minZ = centreZ - half + inset;
            double maxZ = centreZ + half - inset;
            int perSide = (int) Math.floor(Math.min(maxX - minX, maxZ - minZ) / step);
            if (perSide < 1) {
                continue;
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(minX + index * step, minZ));
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(maxX, minZ + index * step));
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(maxX - index * step, maxZ));
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(minX, maxZ - index * step));
            }
        }
        ScanPoint centre = new ScanPoint(centreX, centreZ);
        if (points.size() < MAX_SCAN_POINTS && !points.contains(centre)) {
            points.add(centre);
        }
        return List.copyOf(points);
    }

    /**
     * Square spiral of offsets around the located desert point, nearest first.
     * Used to find a flat patch without wandering away from the desert.
     */
    static List<ScanPoint> centreSpiral(double radius, double step) {
        if (!Double.isFinite(radius) || radius < 0.0
                || !Double.isFinite(step) || step <= 0.0) {
            return List.of();
        }
        List<ScanPoint> points = new ArrayList<>();
        points.add(new ScanPoint(0.0, 0.0));
        int rings = (int) Math.floor(radius / step);
        outer:
        for (int ring = 1; ring <= rings; ring++) {
            double offset = ring * step;
            int perSide = ring * 2;
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(-offset + index * step, -offset));
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(offset, -offset + index * step));
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(offset - index * step, offset));
            }
            for (int index = 0; index < perSide; index++) {
                if (points.size() >= MAX_SCAN_POINTS) {
                    break outer;
                }
                points.add(new ScanPoint(-offset, offset - index * step));
            }
        }
        return List.copyOf(points);
    }

    /** Horizontal coordinate produced by {@link #borderSpiral(double, double, double, double)}. */
    record ScanPoint(double x, double z) {
    }

    /** Inside the inner 60% of the border radius (30% of the border width). */
    static boolean insideSpawnZone(double x, double z, double borderSize,
                                   double centreX, double centreZ) {
        if (!Double.isFinite(x) || !Double.isFinite(z)
                || !Double.isFinite(borderSize) || borderSize <= 0.0
                || !Double.isFinite(centreX) || !Double.isFinite(centreZ)) {
            return false;
        }
        double radius = borderSize * 0.3;
        return Math.abs(x - centreX) <= radius && Math.abs(z - centreZ) <= radius;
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
                                double centreX, double centreZ,
                                List<Fighter> fighters, double minDistance) {
        return insideSpawnZone(x, z, borderSize, centreX, centreZ)
                && clearOfFighters(x, z, fighters, minDistance);
    }

    /** Horizontal position of a fighter, kept free of Bukkit types for tests. */
    public record Fighter(double x, double z) {
    }
}
