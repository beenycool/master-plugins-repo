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
import org.bukkit.block.data.BlockData;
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
 *
 * <p>Two boundary features keep the fight inside the arena: the smart outside
 * exit ({@link #safeOutsideSpot(Location)}) finds dry ground 2-6 blocks beyond
 * the square border for {@code /pit leave}, auto-leave, kicks, purges and
 * watchers, falling back to the configured/join exit only when no safe column
 * exists; and a one-block barrier plane at {@code anchorY - creeper.floor-depth}
 * stops anyone falling below the arena floor. The barrier is built on adoption
 * and generation (including reset and a border-size change), only replaces
 * air/liquid, and never carves solid terrain.</p>
 */
public final class CreeperArena {

    private static final double DEFAULT_CENTER = 0.5;
    private static final double DEFAULT_BORDER_SIZE = 96.0;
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
    private static final int DEFAULT_MAX_HEIGHT_VARIATION = 15;
    private static final int MIN_MAX_HEIGHT_VARIATION = 1;
    private static final int MAX_MAX_HEIGHT_VARIATION = 64;
    private static final int LOCAL_SCAN_AXIS_POINTS = 5;
    private static final int SMALL_SCAN_AXIS_POINTS = 9;
    private static final int LARGE_SCAN_AXIS_POINTS = 11;
    private static final double LARGE_SCAN_BORDER_SIZE = 256.0;
    private static final double SCAN_EDGE_INSET = 1.0;
    private static final int LOCAL_SAFE_SAMPLE_PERCENT = 84;
    private static final int FULL_SAFE_SAMPLE_PERCENT = 50;
    private static final int MAX_FULL_SCANS_PER_RING = 6;
    private static final int DEFAULT_FLOOR_DEPTH = 32;
    private static final int EXIT_HEIGHT_MARGIN = 4;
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
    private int landMinY = Integer.MIN_VALUE;
    private int landMaxY = Integer.MAX_VALUE;
    private long emptySince;
    private boolean dirty;
    private String lastHeightVariationWarning;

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

    /**
     * Maximum surface height variation for a mostly-even arena.
     *
     * <p>The limit is inclusive: a measured variation of exactly 15 is accepted
     * by a limit of 15, while 16 is rejected. It is clamped to
     * {@value #MIN_MAX_HEIGHT_VARIATION}..{@value #MAX_MAX_HEIGHT_VARIATION}
     * blocks so a missing or malformed entry can neither disable the preference
     * (an overflowed positive value) nor reject every seed with an impossible
     * target (zero, negative or non-numeric input).</p>
     */
    public int maxHeightVariation() {
        Object raw = plugin.getConfig().get("creeper.max-height-variation");
        int limit = heightVariationLimit(raw, DEFAULT_MAX_HEIGHT_VARIATION);
        warnAdjustedHeightVariation(raw, limit);
        return limit;
    }

    /**
     * Pure parsing and clamping half of {@link #maxHeightVariation()}, kept free
     * of Bukkit types for unit tests. Numeric strings are accepted because YAML
     * quoting the value should not silently fall back to the default; fractions
     * are truncated the same way Bukkit's {@code getInt} used to truncate them.
     */
    static int heightVariationLimit(Object raw, int fallback) {
        int base = clampHeightVariation(fallback);
        if (raw == null) {
            return base;
        }
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else if (raw instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if (trimmed.isEmpty()) {
                return base;
            }
            try {
                value = Double.parseDouble(trimmed);
            } catch (NumberFormatException exception) {
                return base;
            }
        } else {
            return base;
        }
        if (!Double.isFinite(value)) {
            return base;
        }
        if (value <= MIN_MAX_HEIGHT_VARIATION) {
            return MIN_MAX_HEIGHT_VARIATION;
        }
        if (value >= MAX_MAX_HEIGHT_VARIATION) {
            return MAX_MAX_HEIGHT_VARIATION;
        }
        return (int) value;
    }

    static int clampHeightVariation(int value) {
        return Math.min(MAX_MAX_HEIGHT_VARIATION,
                Math.max(MIN_MAX_HEIGHT_VARIATION, value));
    }

    /** Inclusive acceptance rule: a measured variation equal to the limit passes. */
    static boolean withinHeightLimit(int variation, int limit) {
        return variation >= 0 && variation <= Math.max(0, limit);
    }

    /**
     * Parses {@code creeper.floor-depth}. Numeric strings are accepted (YAML
     * quoting should not fall back silently); missing, blank, non-numeric,
     * non-finite, zero or negative values use the fallback. Fractions truncate
     * the same way the height-variation parser truncates them.
     */
    static int floorDepthLimit(Object raw, int fallback) {
        int base = Math.max(1, fallback);
        if (raw == null) {
            return base;
        }
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else if (raw instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if (trimmed.isEmpty()) {
                return base;
            }
            try {
                value = Double.parseDouble(trimmed);
            } catch (NumberFormatException exception) {
                return base;
            }
        } else {
            return base;
        }
        if (!Double.isFinite(value) || value <= 0.0) {
            return base;
        }
        if (value >= Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return Math.max(1, (int) value);
    }

    /**
     * The barrier plane's Y: {@code anchorY - depth}, clamped to the world's
     * minimum build height + 1 so a low anchor can never place the barrier in
     * the void outside the buildable range. Long arithmetic makes an extreme
     * depth safe.
     */
    static int floorY(int anchorY, int depth, int worldMinHeight) {
        int safeDepth = Math.max(1, depth);
        long minimum = (long) worldMinHeight + 1L;
        long candidate = (long) anchorY - (long) safeDepth;
        return (int) Math.max(minimum, candidate);
    }

    private void warnAdjustedHeightVariation(Object raw, int limit) {
        if (raw == null) {
            return;
        }
        String rendered = String.valueOf(raw);
        if (heightVariationMatches(raw, limit)) {
            lastHeightVariationWarning = null;
            return;
        }
        if (rendered.equals(lastHeightVariationWarning)) {
            return;
        }
        lastHeightVariationWarning = rendered;
        plugin.getLogger().warning("creeper.max-height-variation=" + rendered
                + " is invalid or outside " + MIN_MAX_HEIGHT_VARIATION + ".."
                + MAX_MAX_HEIGHT_VARIATION + " blocks; using " + limit + ".");
    }

    private static boolean heightVariationMatches(Object raw, int limit) {
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            return Double.isFinite(value) && value == limit;
        }
        if (raw instanceof CharSequence text) {
            try {
                double value = Double.parseDouble(text.toString().trim());
                return Double.isFinite(value) && value == limit;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    public double borderSize() {
        double configured = plugin.getConfig().getDouble("creeper.border-size", DEFAULT_BORDER_SIZE);
        if (!Double.isFinite(configured)) {
            configured = DEFAULT_BORDER_SIZE;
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

    /**
     * Barrier depth below the arena anchor Y, read from
     * {@code creeper.floor-depth}. The value is clamped by the world's minimum
     * build height when the plane is actually built.
     */
    public int floorDepth() {
        Object raw = plugin.getConfig().get("creeper.floor-depth");
        return floorDepthLimit(raw, DEFAULT_FLOOR_DEPTH);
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
                ScanPoint centre = persistedCentre(loaded);
                double cx = centre.x();
                double cz = centre.z();
                // Existing arenas are never rejected for missing the height
                // preference: they keep the original centre-safety check, and
                // the spread scan only refines the variation we log.
                LandCandidate land = validateLand(loaded, cx, cz);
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
                logExistingArena(kind, cx, cz, land);
            } else {
                applySettings(loaded, centerX, centerZ);
            }
            world = loaded;
            return loaded;
        }
        return generateWorld();
    }

    /**
     * Logs the measured variation of an existing arena. Being above the limit is
     * deliberately not a reason to discard or re-select a live world; it is only
     * a new-seed preference.
     */
    private void logExistingArena(String kind, double cx, double cz, LandCandidate land) {
        int limit = maxHeightVariation();
        String suffix = withinHeightLimit(land.variation(), limit)
                ? "."
                : " (above the " + limit + "-block preference; existing arenas are kept).";
        plugin.getLogger().info("Existing creeper " + kind + " '" + worldName()
                + "' kept at " + formatCentre(cx, cz) + " with height variation "
                + land.variation() + " blocks" + suffix);
    }

    /** Applies the chosen centre and records the validated arena. */
    private void adopt(World arena, LandCandidate land, double cx, double cz) {
        centerX = cx;
        centerZ = cz;
        applySettings(arena, cx, cz);
        arena.setSpawnLocation(land.center());
        anchor = land.center();
        landMinY = land.minY();
        landMaxY = land.maxY();
        validatedWorld = arena;
        validatedBorderSize = borderSize();
        world = arena;
        writeArenaMarker(arena);
        try {
            buildFloor(arena, cx, cz);
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not build the creeper arena floor barrier in '"
                    + arena.getName() + "': " + exception.getMessage());
        }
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
     * Parses the {@code x/z} centre stored in the arena marker. Pure so the
     * fallback can be unit-tested without a live world.
     */
    static ScanPoint parseCentre(String value) {
        if (value == null) {
            return null;
        }
        int slash = value.indexOf('/');
        if (slash <= 0 || slash == value.length() - 1) {
            return null;
        }
        try {
            double x = Double.parseDouble(value.substring(0, slash).trim());
            double z = Double.parseDouble(value.substring(slash + 1).trim());
            if (!Double.isFinite(x) || !Double.isFinite(z)) {
                return null;
            }
            return new ScanPoint(x, z);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /**
     * Centre persisted with the world border, falling back to the marker when
     * the border is missing or broken, then to the in-memory centre.
     */
    private ScanPoint persistedCentre(World arena) {
        Location persisted = arena.getWorldBorder().getCenter();
        if (persisted != null && Double.isFinite(persisted.getX())
                && Double.isFinite(persisted.getZ())) {
            return new ScanPoint(persisted.getX(), persisted.getZ());
        }
        ScanPoint marked = parseCentre(markerValue(readArenaMarker(arena), "centre"));
        return marked != null ? marked : new ScanPoint(centerX, centerZ);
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
            ScanPoint centre = persistedCentre(existing);
            double cx = centre.x();
            double cz = centre.z();
            applySettings(existing, cx, cz);
            // Same rule as an already-loaded world: a height mismatch never
            // retires an existing arena, it only refines the logged variation.
            LandCandidate land = validateLand(existing, cx, cz);
            boolean biomeOk = biomeAcceptable(existing, cx, cz);
            if (land != null && biomeOk) {
                adopt(existing, land, cx, cz);
                String kind = desertPreferred() && !isDesert(existing, cx, cz)
                        ? "desert fallback" : "arena";
                logExistingArena(kind, cx, cz, land);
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
            boolean desertFound = false;
            if (desertPreferred()) {
                Location desert = locateDesert(created);
                if (desert != null) {
                    desertSeen = true;
                    desertFound = true;
                    DesertCandidate candidate = findDesertCentre(created, desert, limit);
                    if (candidate != null) {
                        cx = candidate.centerX();
                        cz = candidate.centerZ();
                        land = candidate.land();
                        desertCentre = true;
                    } else {
                        // A desert with no safe patch is still better as a
                        // normal-terrain fallback than failing outright.
                        plugin.getLogger().warning("Creeper arena seed " + seed
                                + " has a desert at " + formatCentre(desert.getX(), desert.getZ())
                                + " but no safe desert patch; trying the default centre as a fallback.");
                        land = evaluateLand(created, DEFAULT_CENTER, DEFAULT_CENTER);
                    }
                } else {
                    // No desert in this seed: keep its normal land as a last
                    // resort, but try the remaining seeds for a desert first.
                    land = evaluateLand(created, DEFAULT_CENTER, DEFAULT_CENTER);
                }
            } else {
                land = evaluateLand(created, DEFAULT_CENTER, DEFAULT_CENTER);
            }
            boolean acceptable = land != null && withinHeightLimit(land.variation(), limit)
                    && (!desertPreferred() || desertCentre);
            if (acceptable) {
                adopt(created, land, cx, cz);
                plugin.getLogger().info("Creeper arena seed " + seed + " accepted: "
                        + (desertCentre ? "desert centre " + formatCentre(cx, cz) + ", " : "")
                        + "full-arena variation " + land.variation() + " blocks, limit "
                        + limit + " (" + land.minY() + "-" + land.maxY() + ").");
                return created;
            }
            if (land != null) {
                fallbacks.add(new SeedCandidate(seed, cx, cz, land.variation(),
                        land.minY(), land.maxY(), desertCentre));
                if (desertPreferred() && !desertCentre) {
                    if (desertFound) {
                        plugin.getLogger().info("Creeper arena seed " + seed
                                + " has no safe desert patch; keeping its normal land as a fallback.");
                    } else {
                        plugin.getLogger().info("Creeper arena seed " + seed
                                + " has no desert within " + BIOME_SEARCH_RADIUS
                                + " blocks; trying another seed.");
                    }
                } else {
                    plugin.getLogger().warning("Creeper arena seed attempt " + attempt + "/"
                            + ARENA_SEED_ATTEMPTS + " (seed " + seed
                            + ") is uneven (full-arena variation " + land.variation()
                            + " blocks, limit " + limit + "); discarding it.");
                }
            } else {
                plugin.getLogger().warning("Creeper arena seed attempt " + attempt + "/"
                        + ARENA_SEED_ATTEMPTS + " (seed " + seed
                        + ") produced no safe land across the full arena; retrying with a fresh seed.");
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
                            + candidate.seed() + ", full-arena variation "
                            + land.variation() + ").");
                } else if (!desertSeen) {
                    plugin.getLogger().warning("No desert within " + BIOME_SEARCH_RADIUS
                            + " blocks of any creeper arena seed; using the flattest "
                            + "normal-terrain fallback (seed " + candidate.seed()
                            + ", full-arena variation " + land.variation() + ").");
                } else if (candidate.desertCentre()) {
                    plugin.getLogger().warning("No usable desert arena met the " + limit
                            + "-block height target; using the flattest desert fallback (seed "
                            + candidate.seed() + ", full-arena variation "
                            + land.variation() + ").");
                } else {
                    plugin.getLogger().warning("No usable desert arena met the " + limit
                            + "-block height target; using the flattest normal-terrain fallback "
                            + "(seed " + candidate.seed() + ", full-arena variation "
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
     * candidate measured over the full arena square. Candidates must still be
     * desert at the centre column. The limit is inclusive, so a full-arena
     * variation of exactly {@code limit} is accepted.
     */
    private DesertCandidate findDesertCentre(World arena, Location desert, int limit) {
        double baseX = Math.floor(desert.getX()) + 0.5;
        double baseZ = Math.floor(desert.getZ()) + 0.5;
        DesertCandidate best = searchDesertRing(arena, baseX, baseZ,
                DESERT_CENTRE_RADIUS, DESERT_SEARCH_STEP, limit, null);
        if (best != null && withinHeightLimit(best.land().variation(), limit)) {
            return best;
        }
        DesertCandidate wider = searchDesertRing(arena, baseX, baseZ,
                DESERT_WIDE_RADIUS, DESERT_WIDE_STEP, limit, best);
        return wider != null ? wider : best;
    }

    /**
     * Shortlists a desert ring with the cheap 5x5 centre probe, then measures
     * only the most promising handful across the whole square. The cap keeps a
     * wide search bounded: a 128-block ring contains up to 81 candidates and a
     * full spread scan loads chunks far outside the 48x48 local probe. The
     * returned fallback is fully measured, so callers never rank or log a local
     * variation as if it covered the arena.
     */
    private DesertCandidate searchDesertRing(World arena, double baseX, double baseZ,
                                             double radius, double step, int limit,
                                             DesertCandidate best) {
        List<DesertCandidate> shortlist = new ArrayList<>();
        for (ScanPoint offset : centreSpiral(radius, step)) {
            double cx = baseX + offset.x();
            double cz = baseZ + offset.z();
            if (!isDesert(arena, cx, cz)) {
                continue;
            }
            LandCandidate local = probeLand(arena, cx, cz);
            if (local == null) {
                continue;
            }
            shortlist.add(new DesertCandidate(cx, cz, local));
        }
        shortlist.sort(Comparator.comparingInt(
                (DesertCandidate candidate) -> candidate.land().variation()));
        DesertCandidate flattest = best;
        int measured = 0;
        for (DesertCandidate candidate : shortlist) {
            if (measured >= MAX_FULL_SCANS_PER_RING) {
                break;
            }
            measured++;
            LandCandidate full = evaluateLand(arena, candidate.centerX(), candidate.centerZ());
            if (full == null) {
                continue;
            }
            DesertCandidate result = new DesertCandidate(
                    candidate.centerX(), candidate.centerZ(), full);
            if (withinHeightLimit(full.variation(), limit)) {
                return result;
            }
            if (flattest == null
                    || full.variation() < flattest.land().variation()) {
                flattest = result;
            }
        }
        return flattest;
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
        landMinY = Integer.MIN_VALUE;
        landMaxY = Integer.MAX_VALUE;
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
     * The primary leave destination: a dry, solid column 2-6 blocks beyond the
     * nearest square border edge, with two passable blocks above and a surface
     * height inside the arena band. Returns {@code null} when the ring is
     * ocean/void/lava or otherwise unsafe; callers then fall back to the
     * configured/join exit.
     */
    public Location safeOutsideSpot(Location from) {
        if (from == null || from.getWorld() == null) {
            return null;
        }
        World arena = Bukkit.getWorld(worldName());
        if (arena == null || !arena.equals(from.getWorld())) {
            return null;
        }
        double radius = borderRadius();
        if (!PitExitFinder.finite(centerX, centerZ, radius) || radius <= 0.0) {
            return null;
        }
        try {
            PitExitFinder.Spot spot = PitExitFinder.find(from.getX(), from.getZ(),
                    centerX, centerZ, borderSize(),
                    (x, z) -> {
                        Location surface = surfaceAt(arena, x, z);
                        return surface == null ? null : surface.getBlockY();
                    },
                    exitBand(arena));
            if (spot == null) {
                return null;
            }
            return new Location(arena, spot.x(), spot.feetY(), spot.z(),
                    from.getYaw(), from.getPitch());
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not scan the creeper arena outside exit: "
                    + exception.getMessage());
            return null;
        }
    }

    /**
     * The arena's sane surface band for an outside exit. The validated land
     * sample range is preferred; without one, the anchor +/- the height
     * preference (with a margin) is used. Both ends are kept inside the world's
     * buildable height.
     */
    private PitExitFinder.YBand exitBand(World arena) {
        int anchorLevel = anchorY(arena);
        int spread = Math.max(8, maxHeightVariation() + 8);
        int min;
        int max;
        if (landMinY != Integer.MIN_VALUE && landMaxY != Integer.MAX_VALUE) {
            min = landMinY - EXIT_HEIGHT_MARGIN;
            max = landMaxY + EXIT_HEIGHT_MARGIN;
        } else {
            min = anchorLevel - spread;
            max = anchorLevel + spread;
        }
        if (arena != null) {
            min = Math.max(min, arena.getMinHeight() + 1);
            max = Math.min(max, arena.getMaxHeight() - 2);
        }
        return min <= max ? new PitExitFinder.YBand(min, max) : null;
    }

    /** The anchor Y, or the centre surface / sea level before the first adopt. */
    private int anchorY(World arena) {
        if (anchor != null) {
            return anchor.getBlockY();
        }
        if (arena != null) {
            Location centre = surfaceAt(arena, centerX, centerZ);
            if (centre != null) {
                return centre.getBlockY();
            }
            return arena.getSeaLevel();
        }
        return 0;
    }

    /**
     * Builds the one-block barrier plane at the floored Y across the square
     * border. Only air and liquid are replaced; solid terrain is never carved
     * or overwritten. The covering chunks are loaded once, the block writes use
     * {@code applyPhysics=false}, and any player already below the plane is
     * moved to the smart outside spot instead of being trapped.
     */
    private void buildFloor(World arena, double cx, double cz) {
        if (arena == null) {
            return;
        }
        int barrierY = floorY(anchorY(arena), floorDepth(), arena.getMinHeight());
        double radius = borderRadius();
        if (!Double.isFinite(radius) || radius <= 0.0) {
            return;
        }
        int minX = (int) Math.floor(cx - radius);
        int maxX = (int) Math.floor(cx + radius);
        int minZ = (int) Math.floor(cz - radius);
        int maxZ = (int) Math.floor(cz + radius);
        for (int chunkX = Math.floorDiv(minX, 16);
             chunkX <= Math.floorDiv(maxX, 16); chunkX++) {
            for (int chunkZ = Math.floorDiv(minZ, 16);
                 chunkZ <= Math.floorDiv(maxZ, 16); chunkZ++) {
                arena.getChunkAt(chunkX, chunkZ);
            }
        }
        BlockData barrier = Material.BARRIER.createBlockData();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Block block = arena.getBlockAt(x, barrierY, z);
                Material type = block.getType();
                if (type.isAir() || block.isLiquid()) {
                    block.setBlockData(barrier, false);
                }
            }
        }
        for (Player player : new ArrayList<>(arena.getPlayers())) {
            if (player.getLocation().getY() >= barrierY + 1.0) {
                continue;
            }
            Location target = safeOutsideSpot(player.getLocation());
            if (target == null) {
                target = exitTarget();
            }
            if (target == null || isArenaWorld(target.getWorld())) {
                target = Bukkit.getWorlds().getFirst().getSpawnLocation();
            }
            player.teleport(target);
            player.setFallDistance(0);
        }
        plugin.getLogger().info("Creeper arena floor barrier at Y " + barrierY
                + " (" + floorDepth() + " blocks below the anchor).");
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
        landMinY = Integer.MIN_VALUE;
        landMaxY = Integer.MAX_VALUE;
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
        landMinY = Integer.MIN_VALUE;
        landMaxY = Integer.MAX_VALUE;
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
     * Cheap local probe used to shortlist desert candidates. The centre must be
     * safe and at least 84% of a 5x5 grid (the historical 21-of-25 rule) must be
     * safe dry land. Its variation only covers that local patch, so it is never
     * used to accept a seed or to report a final fallback.
     */
    private LandCandidate probeLand(World arena, double cx, double cz) {
        double radius = Math.min(24.0, borderSize() * 0.15);
        double step = Math.max(4.0, radius / 2.0);
        Location centre = surfaceAt(arena, cx, cz);
        if (centre == null) {
            return null;
        }
        int safe = 0;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int half = LOCAL_SCAN_AXIS_POINTS / 2;
        for (int ix = -half; ix <= half; ix++) {
            for (int iz = -half; iz <= half; iz++) {
                Location surface = surfaceAt(arena, cx + ix * step, cz + iz * step);
                if (surface == null) {
                    continue;
                }
                safe++;
                min = Math.min(min, surface.getBlockY());
                max = Math.max(max, surface.getBlockY());
            }
        }
        if (safe < requiredSafeSamples(LOCAL_SCAN_AXIS_POINTS * LOCAL_SCAN_AXIS_POINTS,
                LOCAL_SAFE_SAMPLE_PERCENT)) {
            return null;
        }
        return new LandCandidate(centre, Math.max(0, max - min), min, max);
    }

    /**
     * Full-arena evaluation used to accept new seeds. The centre still has to
     * pass the local safety probe, then a bounded 9x9/11x11 grid spread across
     * the whole square measures the variation. At least half of the spread
     * columns must be safe land; otherwise the measurement is not representative
     * and the seed is rejected rather than silently accepting a bad patch.
     */
    private LandCandidate evaluateLand(World arena, double cx, double cz) {
        LandCandidate local = probeLand(arena, cx, cz);
        if (local == null) {
            return null;
        }
        return spreadLand(arena, cx, cz, local.center());
    }

    /**
     * Validation for an existing arena. Height is only a new-seed preference, so
     * this keeps the original local safety rule and uses the spread scan only to
     * report a more accurate variation. A spread that cannot be measured falls
     * back to the local range rather than retiring a live world.
     */
    private LandCandidate validateLand(World arena, double cx, double cz) {
        LandCandidate local = probeLand(arena, cx, cz);
        if (local == null) {
            return null;
        }
        LandCandidate spread = spreadLand(arena, cx, cz, local.center());
        return spread != null ? spread : local;
    }

    private LandCandidate spreadLand(World arena, double cx, double cz, Location centre) {
        List<ScanPoint> grid = fullArenaGrid(borderSize());
        if (grid.isEmpty()) {
            return null;
        }
        int safe = 0;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (ScanPoint offset : grid) {
            Location surface = surfaceAt(arena, cx + offset.x(), cz + offset.z());
            if (surface == null) {
                continue;
            }
            safe++;
            min = Math.min(min, surface.getBlockY());
            max = Math.max(max, surface.getBlockY());
        }
        if (safe < requiredSafeSamples(grid.size(), FULL_SAFE_SAMPLE_PERCENT)) {
            return null;
        }
        return new LandCandidate(centre, Math.max(0, max - min), min, max);
    }

    /**
     * Offsets covering the whole arena square with a bounded sparse grid: 9x9 up
     * to a 256-block border and 11x11 above it, so at most 121 columns are read
     * even at the 1024-block maximum. The odd axis makes the centre an exact
     * sample, and the outermost points sit one block inside the border so the
     * scan never reads just outside it. Pure and deterministic for tests.
     */
    static List<ScanPoint> fullArenaGrid(double borderSize) {
        if (!Double.isFinite(borderSize) || borderSize <= 0.0) {
            return List.of();
        }
        int axis = borderSize <= LARGE_SCAN_BORDER_SIZE
                ? SMALL_SCAN_AXIS_POINTS : LARGE_SCAN_AXIS_POINTS;
        double inset = Math.min(SCAN_EDGE_INSET, borderSize / 4.0);
        double span = Math.max(0.0, borderSize - inset * 2.0);
        double step = axis > 1 ? span / (axis - 1) : 0.0;
        double middle = (axis - 1) / 2.0;
        List<ScanPoint> points = new ArrayList<>(axis * axis);
        for (int ix = 0; ix < axis; ix++) {
            for (int iz = 0; iz < axis; iz++) {
                points.add(new ScanPoint((ix - middle) * step, (iz - middle) * step));
            }
        }
        return List.copyOf(points);
    }

    /**
     * Rounded-up safe-sample requirement. At 84% of 25 this preserves the
     * historical 21-of-25 centre rule; half of 81/121 keeps the full-arena
     * measurement meaningful without rejecting a dry centre over a distant pond.
     */
    static int requiredSafeSamples(int totalSamples, int percent) {
        if (totalSamples <= 0) {
            return 1;
        }
        int bounded = Math.max(0, Math.min(100, percent));
        long required = ((long) totalSamples * bounded + 99L) / 100L;
        return (int) Math.max(1L, Math.min(totalSamples, required));
    }

    /** A safe centre plus the measured surface height range. */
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
        // MOTION_BLOCKING_NO_LEAVES includes fluids, so water and lava surface
        // as unsafe ground, and ignores leaves so a canopy never counts as the
        // floor. The map is top-down, so caves below the surface are ignored,
        // and the forced chunk load above makes unloaded columns real terrain.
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

    /**
     * The arena world spawn, but only while it is dry, solid ground inside the
     * border. The in-memory anchor is preferred; when it is missing, stale or
     * outside a moved border, the world spawn is tried, and finally the
     * validated centre is re-probed so a broken anchor cannot strand the pit.
     */
    public Location safeSpawnLocation() {
        World arena = Bukkit.getWorld(worldName());
        if (arena == null) {
            return null;
        }
        double radius = borderRadius();
        // Prefer the validated candidate. World#getSpawnLocation can be
        // rewritten/clamped by the server and is not a reliable anchor.
        Location spawn = usableSpawn(anchor, arena, radius);
        if (spawn == null) {
            spawn = usableSpawn(arena.getSpawnLocation(), arena, radius);
        }
        if (spawn == null) {
            spawn = usableSpawn(surfaceAt(arena, centerX, centerZ), arena, radius);
            if (spawn != null) {
                anchor = spawn;
            }
        }
        return spawn;
    }

    /** A location that is safe dry land and inside this arena's border. */
    private Location usableSpawn(Location spawn, World arena, double radius) {
        if (spawn == null || !arena.equals(spawn.getWorld()) || !isSafeSpawn(spawn)) {
            return null;
        }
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
