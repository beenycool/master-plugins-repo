package gg.guab.gambling;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;

/**
 * Builds the walk-in casino hall. The hall is deliberately empty inside each painted
 * plot: MineGames builds its own slots, chicken board and arena where
 * an admin stands, so we only supply the room, the lights and the marked stations.
 */
public final class CasinoVenue {

    private static final int HALF_WIDTH = 25;
    private static final int HALF_DEPTH = 17;
    private static final int HEIGHT = 9;
    private static final int PUB_MIN_DX = -24;
    private static final int PUB_MAX_DX = -16;
    private static final int PUB_MIN_DZ = -16;
    private static final int PUB_MAX_DZ = -10;

    private final GuabGamblingPlugin plugin;
    private World world;

    public CasinoVenue(GuabGamblingPlugin plugin) {
        this.plugin = plugin;
    }

    public World world() {
        String name = plugin.config().worldName();
        World loaded = Bukkit.getWorld(name);
        if (world != null && world.equals(loaded)) {
            return world;
        }
        World existing = loaded;
        if (existing != null) {
            world = existing;
        } else {
            World created = new WorldCreator(name)
                    .type(WorldType.FLAT)
                    .generateStructures(false)
                    .environment(World.Environment.NORMAL)
                    .createWorld();
            if (created == null) {
                throw new IllegalStateException("Could not create the casino world " + name);
            }
            world = created;
        }
        world.setDifficulty(Difficulty.EASY);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.PVP, false);
        world.setStorm(false);
        world.setTime(6000L);
        world.setSpawnLocation(spawn());
        return world;
    }

    public Location spawn() {
        CasinoConfig config = plugin.config();
        return new Location(world(), config.spawnX() + 0.5, config.spawnY(), config.spawnZ() + 0.5, 180.0f, 0.0f);
    }

    public boolean isCasinoWorld(World other) {
        return other != null && other.getName().equals(plugin.config().worldName());
    }

    /** Rebuild the room from scratch. Safe to run repeatedly. */
    public int build() {
        return build(false);
    }

    /**
     * Rebuild the room. Admin setup hints on the station signs are only written
     * when {@code guides} is true; the finished venue shows clean labels.
     */
    public int build(boolean guides) {
        World world = world();
        CasinoConfig config = plugin.config();
        int cx = config.x();
        int cy = config.y();
        int cz = config.z();

        // Clear the volume first so a rebuild never leaves stale blocks.
        for (int dx = -HALF_WIDTH; dx <= HALF_WIDTH; dx++) {
            for (int dz = -HALF_DEPTH; dz <= HALF_DEPTH; dz++) {
                if (inPub(dx, dz)) {
                    continue;
                }
                for (int dy = 0; dy <= HEIGHT; dy++) {
                    set(world, cx + dx, cy + dy, cz + dz, Material.AIR);
                }
            }
        }

        // Checkerboard floor and lit ceiling.
        for (int dx = -HALF_WIDTH; dx <= HALF_WIDTH; dx++) {
            for (int dz = -HALF_DEPTH; dz <= HALF_DEPTH; dz++) {
                if (inPub(dx, dz)) {
                    continue;
                }
                boolean dark = Math.floorMod(dx + dz, 2) == 0;
                set(world, cx + dx, cy, cz + dz, dark ? Material.POLISHED_BLACKSTONE : Material.POLISHED_DEEPSLATE);
            }
        }
        for (int dx = -HALF_WIDTH; dx <= HALF_WIDTH; dx++) {
            for (int dz = -HALF_DEPTH; dz <= HALF_DEPTH; dz++) {
                if (inPub(dx, dz)) {
                    continue;
                }
                boolean light = Math.floorMod(dx, 6) == 0 && Math.floorMod(dz, 6) == 0;
                set(world, cx + dx, cy + HEIGHT, cz + dz, light ? Material.SEA_LANTERN : Material.SMOOTH_QUARTZ);
            }
        }

        // Walls with quartz panels and deepslate pillars.
        for (int dy = 1; dy < HEIGHT; dy++) {
            for (int dx = -HALF_WIDTH; dx <= HALF_WIDTH; dx++) {
                boolean pillar = Math.floorMod(dx, 5) == 0;
                Material material = pillar ? Material.POLISHED_BLACKSTONE : Material.SMOOTH_QUARTZ;
                if (!inPubX(dx)) {
                    set(world, cx + dx, cy + dy, cz - HALF_DEPTH, material);
                }
                set(world, cx + dx, cy + dy, cz + HALF_DEPTH, material);
            }
            for (int dz = -HALF_DEPTH; dz <= HALF_DEPTH; dz++) {
                boolean pillar = Math.floorMod(dz, 5) == 0;
                Material material = pillar ? Material.POLISHED_BLACKSTONE : Material.SMOOTH_QUARTZ;
                if (!inPubZ(dz)) {
                    set(world, cx - HALF_WIDTH, cy + dy, cz + dz, material);
                }
                set(world, cx + HALF_WIDTH, cy + dy, cz + dz, material);
            }
        }
        for (int dx = -HALF_WIDTH; dx <= HALF_WIDTH; dx++) {
            for (int dz = -HALF_DEPTH; dz <= HALF_DEPTH; dz++) {
                boolean edgeX = dx == -HALF_WIDTH || dx == HALF_WIDTH;
                boolean edgeZ = dz == -HALF_DEPTH || dz == HALF_DEPTH;
                boolean pubWall = (dx == -HALF_WIDTH && inPubZ(dz))
                        || (dz == -HALF_DEPTH && inPubX(dx));
                if ((edgeX || edgeZ) && !pubWall) {
                    set(world, cx + dx, cy + HEIGHT - 1, cz + dz, Material.GOLD_BLOCK);
                }
            }
        }

        // Red carpet runner down the aisles, kept off the play areas.
        for (int dz = -HALF_DEPTH + 1; dz <= HALF_DEPTH - 1; dz++) {
            if (!inPub(-24, dz)) {
                set(world, cx - 24, cy + 1, cz + dz, Material.RED_CARPET);
            }
            if (!inPub(24, dz)) {
                set(world, cx + 24, cy + 1, cz + dz, Material.RED_CARPET);
            }
        }
        for (int dx = -8; dx <= 8; dx++) {
            if (!inPub(dx, -16)) {
                set(world, cx + dx, cy + 1, cz - 16, Material.RED_CARPET);
            }
        }

        // Plots. Each ring is painted on the floor; the interior stays clear for MineGames.
        plot(world, cx, cy, cz, -15, 0, 15, 15, Material.ORANGE_CONCRETE);
        plot(world, cx, cy, cz, -15, 12, 9, 9, Material.YELLOW_CONCRETE);
        plot(world, cx, cy, cz, 19, -10, 5, 5, Material.LIME_CONCRETE);
        plot(world, cx, cy, cz, 19, -5, 5, 5, Material.LIME_CONCRETE);
        plot(world, cx, cy, cz, 19, 0, 5, 5, Material.LIME_CONCRETE);
        plot(world, cx, cy, cz, 19, 7, 5, 5, Material.LIGHT_BLUE_CONCRETE);
        plot(world, cx, cy, cz, 0, -12, 7, 5, Material.CYAN_CONCRETE);

        // The mines station needs a beacon block under the player's feet.
        set(world, cx + 19, cy, cz + 7, Material.BEACON);
        set(world, cx + 19, cy + 1, cz + 7, Material.AIR);

        // The blackjack table is built relative to the configured dealer so
        // `/bj setdealer` and a rebuild always agree on where it stands.
        buildBlackjackTable();

        // Signs sit just outside each plot so they never take up a station's floor space.
        // Setup commands are only printed with `/casino build --guides`.
        station(world, cx + 16, cy + 1, cz - 10, "SLOTS", guides,
                "stand on pad", "/slotsadmin create 3 1");
        station(world, cx + 16, cy + 1, cz - 5, "SLOTS", guides,
                "stand on pad", "/slotsadmin create 3 1");
        station(world, cx + 16, cy + 1, cz, "SLOTS", guides,
                "stand on pad", "/slotsadmin create 3 1");
        station(world, cx + 14, cy + 1, cz + 7, "MINES", guides,
                "stand on beacon", "/minegameadmin create");
        station(world, cx - 10, cy + 1, cz + 12, "CHICKEN", guides,
                "stand on pad", "/chickenadmin create 7");
        station(world, cx - 9, cy + 1, cz, "ARENA", guides,
                "arena origin", "/fightadmin create 9 2");

        placeBlackjackSign(guides);

        // Bar along the north wall.
        for (int dx = -8; dx <= 8; dx++) {
            set(world, cx + dx, cy + 1, cz - 15, Material.BARREL);
            if (Math.abs(dx) % 4 == 0) {
                set(world, cx + dx, cy + 2, cz - 15, Material.LANTERN);
            }
        }

        world.setSpawnLocation(spawn());
        return (HALF_WIDTH * 2 + 1) * (HALF_DEPTH * 2 + 1) * (HEIGHT + 1);
    }

    /** The venue's clean (or admin-guide) BLACKJACK sign, beside the dealer. */
    public void placeBlackjackSign(boolean guides) {
        Location dealer = dealerOrigin();
        if (dealer == null || dealer.getWorld() == null) {
            return;
        }
        int signX = (int) Math.floor(dealer.getX()) + 3;
        int signZ = (int) Math.floor(dealer.getZ()) - 1;
        station(dealer.getWorld(), signX, (int) Math.floor(dealer.getY()), signZ, "BLACKJACK",
                guides, "right-click the seat", "/bj");
    }

    /** Dark-oak trim around a curved green-felt blackjack table. */
    public void buildBlackjackTable() {
        Location dealer = dealerOrigin();
        if (dealer == null || dealer.getWorld() == null) {
            return;
        }
        World world = dealer.getWorld();
        int bx = (int) Math.floor(dealer.getX());
        int by = (int) Math.floor(dealer.getY());
        int bz = (int) Math.floor(dealer.getZ());
        double radians = Math.toRadians(dealer.getYaw());
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                double offsetX = bx + dx + 0.5 - dealer.getX();
                double offsetZ = bz + dz + 0.5 - dealer.getZ();
                double localX = offsetX * cos + offsetZ * sin;
                double localZ = -offsetX * sin + offsetZ * cos;
                double radius = Math.hypot(localX, localZ);
                double angle = Math.toDegrees(Math.atan2(localX, localZ));
                if (radius < 1.15 || radius > 2.8 || Math.abs(angle) > 82.0) {
                    continue;
                }
                boolean trim = radius < 1.45 || radius > 2.5;
                set(world, bx + dx, by, bz + dz, trim ? Material.DARK_OAK_PLANKS : Material.GREEN_WOOL);
                set(world, bx + dx, by + 1, bz + dz, Material.AIR);
                set(world, bx + dx, by + 2, bz + dz, Material.AIR);
            }
        }
    }

    /** Remove a table built at {@code at} before the dealer is moved somewhere else. */
    public void clearBlackjackTable(Location at) {
        if (at == null || at.getWorld() == null) {
            return;
        }
        World world = at.getWorld();
        int bx = (int) Math.floor(at.getX());
        int by = (int) Math.floor(at.getY());
        int bz = (int) Math.floor(at.getZ());
        double radians = Math.toRadians(at.getYaw());
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                double offsetX = bx + dx + 0.5 - at.getX();
                double offsetZ = bz + dz + 0.5 - at.getZ();
                double localX = offsetX * cos + offsetZ * sin;
                double localZ = -offsetX * sin + offsetZ * cos;
                double radius = Math.hypot(localX, localZ);
                double angle = Math.toDegrees(Math.atan2(localX, localZ));
                if (radius > 3.2 || Math.abs(angle) > 88.0) {
                    continue;
                }
                for (int dy = 0; dy <= 2; dy++) {
                    set(world, bx + dx, by + dy, bz + dz, Material.AIR);
                }
            }
        }
    }

    private Location dealerOrigin() {
        String worldName = plugin.getConfig().getString("blackjack.dealer.world",
                plugin.config().worldName());
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }
        return new Location(world,
                plugin.getConfig().getDouble("blackjack.dealer.x", -5.5),
                plugin.getConfig().getDouble("blackjack.dealer.y", 65.0),
                plugin.getConfig().getDouble("blackjack.dealer.z", -13.0),
                (float) plugin.getConfig().getDouble("blackjack.dealer.yaw", 0.0),
                0.0f);
    }

    private static boolean inPub(int dx, int dz) {
        return inPubX(dx) && inPubZ(dz);
    }

    private static boolean inPubX(int dx) {
        return dx >= PUB_MIN_DX && dx <= PUB_MAX_DX;
    }

    private static boolean inPubZ(int dz) {
        return dz >= PUB_MIN_DZ && dz <= PUB_MAX_DZ;
    }

    private void plot(World world, int cx, int cy, int cz, int offsetX, int offsetZ, int width, int depth, Material edge) {
        int minX = offsetX - width / 2;
        int maxX = minX + width - 1;
        int minZ = offsetZ - depth / 2;
        int maxZ = minZ + depth - 1;
        for (int dx = minX; dx <= maxX; dx++) {
            for (int dz = minZ; dz <= maxZ; dz++) {
                boolean border = dx == minX || dx == maxX || dz == minZ || dz == maxZ;
                if (border) {
                    set(world, cx + dx, cy, cz + dz, edge);
                }
            }
        }
    }

    private void station(World world, int x, int y, int z, String title, boolean guides,
                         String hint, String command) {
        Block block = world.getBlockAt(x, y, z);
        block.setType(Material.OAK_SIGN, false);
        if (block.getState() instanceof Sign sign) {
            var side = sign.getSide(Side.FRONT);
            side.line(0, Component.text(title, NamedTextColor.GOLD));
            if (guides) {
                side.line(1, Component.text(hint, NamedTextColor.WHITE));
                String[] parts = command.split(" ", 2);
                side.line(2, Component.text(parts[0], NamedTextColor.GRAY));
                side.line(3, Component.text(parts.length > 1 ? parts[1] : "", NamedTextColor.GRAY));
            } else {
                side.line(1, Component.empty());
                side.line(2, Component.empty());
                side.line(3, Component.empty());
            }
            sign.update(true, false);
        }
    }

    private void set(World world, int x, int y, int z, Material material) {
        Block block = world.getBlockAt(x, y, z);
        if (block.getType() != material) {
            block.setType(material, false);
        }
    }
}
