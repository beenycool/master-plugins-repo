package gg.guab.items;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import gg.guab.core.HudChannel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The dedicated darts room. Players are teleported to a railed oche, handed a
 * physical dart and throw it at the target block. The throw, flight and impact
 * visuals live in {@link DartsThrows}; scoring is still the shared
 * {@link DartsGeometry}.
 */
public final class DartsRoom implements Listener {

    private static final String WORLD_NAME = "guab_darts";
    private static final int TARGET_X = 0;
    private static final int TARGET_Y = 67;
    private static final int TARGET_Z = -6;
    public static final double BOARD_RADIUS = 1.5;
    private static final int[] GLASS_LIGHTS = {-3, 0, 3};
    private static final double[][] OCHES = {
            {0.5, 6.5}, {-2.5, 6.5}, {3.5, 6.5}, {0.5, 4.5}
    };

    private final GuabItemsPlugin plugin;
    private final NamespacedKey bowKey;
    private final NamespacedKey arrowKey;
    private final NamespacedKey signKey;
    private final NamespacedKey boardKey;
    private final NamespacedKey liveKey;
    private final Map<UUID, ReturnState> returns = new HashMap<>();
    private final Map<UUID, Integer> slots = new HashMap<>();
    private final Map<UUID, ActivityLease> leases = new HashMap<>();
    private World world;
    private ItemDisplay boardDisplay;
    private TextDisplay liveBoard;
    private boolean built;

    public DartsRoom(GuabItemsPlugin plugin) {
        this.plugin = plugin;
        this.bowKey = new NamespacedKey(plugin, "darts_bow");
        this.arrowKey = new NamespacedKey(plugin, "darts_arrow");
        this.signKey = new NamespacedKey(plugin, "darts_room_sign");
        this.boardKey = new NamespacedKey(plugin, "darts_room_board");
        this.liveKey = new NamespacedKey(plugin, "darts_room_live");
    }

    public boolean enter(Player player) {
        World roomWorld = world();
        if (roomWorld == null) {
            player.sendMessage(Component.text("[Darts] ", NamedTextColor.GOLD)
                    .append(Component.text("The darts room could not be created.", NamedTextColor.RED)));
            return false;
        }
        if (returns.containsKey(player.getUniqueId()) && isInRoom(player)) {
            return true;
        }
        // A world change without endGame leaves slots/leases behind. Never let
        // that stale state pin an oche or overwrite the real return point.
        release(player);
        int slot = nextSlot();
        if (slot == DartsSlots.NO_SLOT) {
            player.sendMessage(Component.text("[Darts] ", NamedTextColor.GOLD)
                    .append(Component.text("The darts room is full (4 players).",
                            NamedTextColor.YELLOW)));
            return false;
        }
        slots.put(player.getUniqueId(), slot);
        returns.put(player.getUniqueId(), new ReturnState(player.getLocation().clone(), player.getGameMode()));
        player.teleport(oche(roomWorld, slot));
        player.setGameMode(GameMode.ADVENTURE);
        giveKit(player);
        lease(player);
        boolean beginner = plugin.darts().config().beginnerAssist();
        player.showTitle(net.kyori.adventure.title.Title.title(
                Component.text("DARTS", NamedTextColor.GOLD),
                Component.text("Throw the dart · 3 darts · "
                        + (beginner ? "beginner assist" : "double out"), NamedTextColor.GRAY),
                net.kyori.adventure.title.Title.Times.times(
                        java.time.Duration.ofMillis(150),
                        java.time.Duration.ofMillis(1100),
                        java.time.Duration.ofMillis(350))));
        player.sendMessage(Component.text("[Darts] ", NamedTextColor.GOLD)
                .append(Component.text("Right-click the dart to throw. /darts quit to leave.",
                        NamedTextColor.GRAY)));
        return true;
    }

    public void exit(Player player) {
        ReturnState state = returns.get(player.getUniqueId());
        release(player);
        if (state != null) {
            player.teleport(state.location());
            player.setGameMode(state.gameMode());
        } else {
            Location fallback = fallback();
            if (fallback != null) {
                player.teleport(fallback);
            }
        }
        player.sendMessage(Component.text("[Darts] ", NamedTextColor.GOLD)
                .append(Component.text("Back to the pub.", NamedTextColor.GRAY)));
    }

    /**
     * Drop every trace of the room for a player without teleporting them. Safe
     * to call after a world change, when {@link #exit(Player)} would drag the
     * player back to an oche they have already left.
     */
    public void release(Player player) {
        releaseState(player.getUniqueId());
        removeKit(player);
    }

    private void releaseState(UUID player) {
        returns.remove(player);
        slots.remove(player);
        releaseLease(player);
    }

    /**
     * Release every tracked player, including those who left the room world
     * before their leg ended. Used as the shutdown backstop: no oche, return
     * point or {@link ActivityLease} may survive disable.
     */
    public void releaseAll() {
        for (UUID player : trackedPlayers(slots.keySet(), returns.keySet(), leases.keySet())) {
            releaseState(player);
            Player online = Bukkit.getPlayer(player);
            if (online != null) {
                removeKit(online);
            }
        }
        slots.clear();
        returns.clear();
        leases.clear();
    }

    /** Union of every map an occupant can appear in; package-private for tests. */
    static Set<UUID> trackedPlayers(Collection<UUID> slots,
                                    Collection<UUID> returns,
                                    Collection<UUID> leases) {
        Set<UUID> tracked = new HashSet<>(slots);
        tracked.addAll(returns);
        tracked.addAll(leases);
        return tracked;
    }

    /** Called on disconnect: keep the return point for the next login. */
    public void handleQuit(Player player) {
        release(player);
    }

    /**
     * Claim the player for the darts activity so the pub quiz, pranks and other
     * ambient chatter stay out of the room.
     */
    private void lease(Player player) {
        releaseLease(player.getUniqueId());
        ActivityService service = Bukkit.getServicesManager().load(ActivityService.class);
        if (service == null) {
            return;
        }
        // A dart leg must stay uninterrupted: no prank, no natural rickroll and
        // no kill-plane rescue while the player is on the oche.
        ActivityService.ActivityFlags flags = new ActivityService.ActivityFlags(
                true, true, true, false, false, false, "Darts");
        leases.put(player.getUniqueId(), service.lease(plugin, player.getUniqueId(),
                ActivityService.Activity.DARTS, flags));
    }

    private void releaseLease(UUID player) {
        ActivityLease lease = leases.remove(player);
        if (lease != null) {
            lease.close();
        }
    }

    public boolean isInRoom(Player player) {
        return player.getWorld().getName().equals(WORLD_NAME);
    }

    public Location targetCentre() {
        World roomWorld = world();
        if (roomWorld == null) {
            return null;
        }
        return DartsGeometry.centre(new Location(roomWorld, TARGET_X, TARGET_Y, TARGET_Z), BlockFace.SOUTH);
    }

    boolean isTarget(Block block) {
        return block.getWorld().getName().equals(WORLD_NAME)
                && block.getX() >= TARGET_X - 1 && block.getX() <= TARGET_X + 1
                && block.getY() >= TARGET_Y - 1 && block.getY() <= TARGET_Y + 1
                && block.getZ() == TARGET_Z
                && block.getType() == Material.TARGET;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Never leave a stale darts bow/arrow stack in an inventory after a
        // restart or a reconnect. A live game gets a fresh kit below.
        removeKit(player);
        if (!isInRoom(player)) {
            return;
        }
        if (plugin.darts().isPlaying(player.getUniqueId())) {
            giveKit(player);
            return;
        }
        ReturnState state = returns.get(player.getUniqueId());
        release(player);
        Location destination = state == null ? fallback() : state.location();
        if (destination != null) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.teleport(destination);
                player.setGameMode(state == null ? GameMode.SURVIVAL : state.gameMode());
            });
        }
    }

    /**
     * Remove every player from the room and strip the kit. Used on plugin
     * disable so visitors are not stranded in guab_darts.
     */
    public void ejectVisitors() {
        World roomWorld = Bukkit.getWorld(WORLD_NAME);
        if (roomWorld != null) {
            for (Player player : new java.util.ArrayList<>(roomWorld.getPlayers())) {
                ReturnState state = returns.get(player.getUniqueId());
                release(player);
                Location destination = state == null ? fallback() : state.location();
                if (destination != null) {
                    player.teleport(destination);
                    if (state != null) {
                        player.setGameMode(state.gameMode());
                    }
                }
                HudChannel channel = plugin.hudChannel();
                if (channel != null) {
                    channel.send(player, Component.empty(),
                            HudChannel.PRIORITY_HINT, 2);
                } else {
                    player.sendActionBar(Component.empty());
                }
            }
        }
        returns.clear();
        slots.clear();
    }

    public World world() {
        if (world != null) {
            return world;
        }
        World existing = Bukkit.getWorld(WORLD_NAME);
        if (existing == null) {
            existing = new WorldCreator(WORLD_NAME)
                    .type(WorldType.FLAT)
                    .generateStructures(false)
                    .environment(World.Environment.NORMAL)
                    .createWorld();
        }
        if (existing == null) {
            return null;
        }
        world = existing;
        world.setDifficulty(Difficulty.PEACEFUL);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.ENTITY_DROPS, false);
        world.setGameRule(GameRules.BLOCK_DROPS, false);
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        world.setGameRule(GameRules.PVP, false);
        world.setStorm(false);
        world.setTime(6000L);
        world.setSpawnLocation(spawn(world));
        if (!built) {
            build(world);
            built = true;
        }
        return world;
    }

    private Location spawn(World roomWorld) {
        return oche(roomWorld, 0);
    }

    private int nextSlot() {
        return DartsSlots.nextFreeSlot(slots.values(), OCHES.length);
    }

    private Location oche(World roomWorld, int slot) {
        double[] point = OCHES[Math.floorMod(slot, OCHES.length)];
        // Floor blocks sit at y=65, so players stand on y=66.
        return new Location(roomWorld, point[0], 66.0, point[1], 180.0f, 0.0f);
    }

    private Location fallback() {
        World casino = Bukkit.getWorld("guab_casino");
        if (casino != null) {
            return casino.getSpawnLocation();
        }
        if (Bukkit.getWorlds().isEmpty()) {
            return null;
        }
        return Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    private void build(World roomWorld) {
        for (int x = -6; x <= 6; x++) {
            for (int y = 64; y <= 70; y++) {
                for (int z = -7; z <= 8; z++) {
                    boolean shell = x == -6 || x == 6 || y == 64 || y == 70 || z == -7 || z == 8;
                    roomWorld.getBlockAt(x, y, z).setType(shell
                            ? Material.POLISHED_DEEPSLATE : Material.AIR, false);
                }
            }
        }
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 7; z++) {
                roomWorld.getBlockAt(x, 65, z).setType(
                        z == 4 && Math.abs(x) <= 4 ? Material.RED_CARPET : Material.DARK_OAK_PLANKS, false);
            }
        }
        for (int x : GLASS_LIGHTS) {
            for (int z : GLASS_LIGHTS) {
                roomWorld.getBlockAt(x, 70, z).setType(Material.SEA_LANTERN, false);
            }
        }
        for (int x = TARGET_X - 1; x <= TARGET_X + 1; x++) {
            for (int y = TARGET_Y - 1; y <= TARGET_Y + 1; y++) {
                roomWorld.getBlockAt(x, y, TARGET_Z).setType(Material.TARGET, false);
            }
        }
        // One low physical rail per oche instead of teleporting players back.
        for (int slot = OCHES.length - 1; slot >= 0; slot--) {
            buildOche(roomWorld, slot);
        }
        cleanupSigns(roomWorld);
        spawnBoardDisplay(roomWorld);
        spawnLiveBoard(roomWorld);
        sign(roomWorld, new Location(roomWorld, 0.5, 68.0, 6.0),
                Component.text("DARTS", NamedTextColor.GOLD)
                        .append(Component.newline())
                        .append(Component.text("Right-click to throw", NamedTextColor.WHITE))
                        .append(Component.newline())
                        .append(Component.text("3 darts · double out", NamedTextColor.GRAY))
                        .append(Component.newline())
                        .append(Component.text("/darts quit to leave", NamedTextColor.DARK_GRAY)));
        sign(roomWorld, new Location(roomWorld, 0.5, TARGET_Y + 2.4, -5.4),
                Component.text("WETHERSPOONS DARTS", NamedTextColor.GOLD));
        roomWorld.getChunkAt(0, 0).load();
        roomWorld.getChunkAt(TARGET_X >> 4, TARGET_Z >> 4).load();
    }

    /**
     * A one-block oak rail around an oche. It replaces the old
     * PlayerMoveEvent cage with real blocks: the eye line sits just above the
     * rail, so the board stays clear while the player cannot wander off the
     * throwing spot. The rail is part of the room build, set once.
     */
    private void buildOche(World roomWorld, int slot) {
        double[] point = OCHES[Math.floorMod(slot, OCHES.length)];
        int x = (int) Math.floor(point[0]);
        int z = (int) Math.floor(point[1]);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                roomWorld.getBlockAt(x + dx, 66, z + dz).setType(Material.OAK_FENCE, false);
            }
        }
    }

    private void sign(World roomWorld, Location location, Component text) {
        TextDisplay display = roomWorld.spawn(location, TextDisplay.class, entity -> {
            entity.text(text);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setSeeThrough(false);
            entity.setShadowed(true);
            entity.setPersistent(false);
            entity.setViewRange(1.0f);
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
            entity.getPersistentDataContainer().set(signKey, PersistentDataType.BYTE, (byte) 1);
        });
        display.setPersistent(false);
    }

    private void cleanupSigns(World roomWorld) {
        for (var entity : roomWorld.getNearbyEntities(new Location(roomWorld, 0.5, 66, 0), 12, 12, 12)) {
            if (entity instanceof TextDisplay text
                    && text.getPersistentDataContainer().has(signKey, PersistentDataType.BYTE)) {
                text.remove();
            }
            if (entity.getPersistentDataContainer().has(boardKey, PersistentDataType.BYTE)
                    || entity.getPersistentDataContainer().has(liveKey, PersistentDataType.BYTE)) {
                entity.remove();
            }
        }
        boardDisplay = null;
        liveBoard = null;
    }

    private void spawnBoardDisplay(World roomWorld) {
        Location location = new Location(roomWorld, 0.5, TARGET_Y + 0.5, -4.97);
        boardDisplay = roomWorld.spawn(location, ItemDisplay.class, display -> {
            ItemStack item = new ItemStack(Material.PAPER);
            ItemMeta meta = item.getItemMeta();
            NamespacedKey model = NamespacedKey.fromString("guab:dartboard");
            if (model != null) {
                meta.setItemModel(model);
            }
            item.setItemMeta(meta);
            display.setItemStack(item);
            display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            // Fixed keeps the rings flush against the wall so the visual board
            // and the arrow impact positions share the same plane.
            display.setBillboard(Display.Billboard.FIXED);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setPersistent(false);
            display.setViewRange(1.0f);
            display.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(),
                    new Vector3f(3.0f, 3.0f, 1.0f), new AxisAngle4f()));
            display.getPersistentDataContainer().set(boardKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    private void spawnLiveBoard(World roomWorld) {
        Location location = new Location(roomWorld, 0.5, 68.2, 2.5);
        liveBoard = roomWorld.spawn(location, TextDisplay.class, display -> {
            display.text(Component.text("DARTS  ·  LIVE HITS", NamedTextColor.GOLD)
                    .append(Component.newline())
                    .append(Component.text("Waiting for players", NamedTextColor.GRAY)));
            display.setBillboard(Display.Billboard.CENTER);
            display.setSeeThrough(false);
            display.setShadowed(true);
            display.setPersistent(true);
            display.setViewRange(1.0f);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(120, 0, 0, 0));
            display.getPersistentDataContainer().set(liveKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    /** Remove the shared live board display, e.g. on shutdown, so it does not leak. */
    public void removeLiveBoard() {
        if (liveBoard != null) {
            liveBoard.remove();
            liveBoard = null;
        }
    }

    /** Redraw the shared hit board between the oches and the target. */
    public void updateLiveBoard(Collection<DartsGame> games) {
        World roomWorld = world();
        if (roomWorld == null) {
            return;
        }
        if (liveBoard == null || !liveBoard.isValid()) {
            spawnLiveBoard(roomWorld);
        }
        if (liveBoard == null || !liveBoard.isValid()) {
            return;
        }
        Component text = Component.text("DARTS  ·  LIVE HITS", NamedTextColor.GOLD);
        if (games.isEmpty()) {
            text = text.append(Component.newline())
                    .append(Component.text("Waiting for players", NamedTextColor.GRAY));
        } else {
            for (DartsGame game : games) {
                String hit = game.lastHit() == null ? "—" : game.lastHit().label();
                text = text.append(Component.newline())
                        .append(Component.text(game.playerName(), NamedTextColor.WHITE))
                        .append(Component.text("  " + game.score() + " left  ·  " + hit,
                                NamedTextColor.GRAY));
            }
        }
        liveBoard.text(text);
    }

    private void giveKit(Player player) {
        removeKit(player);
        ItemStack dart = plugin.dartThrows().createThrower();
        player.getInventory().addItem(dart).values()
                .forEach(leftover -> player.getWorld().dropItemNaturally(player.getLocation(), leftover));
    }

    private void removeKit(Player player) {
        PlayerInventory inventory = player.getInventory();
        DartsThrows darts = plugin.dartThrows();
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (item == null) {
                continue;
            }
            if ((darts != null && darts.isThrower(item)) || isLegacyKit(item)) {
                inventory.setItem(slot, null);
            }
        }
    }

    /** Cleans up the pre-Cloud-Step bow/arrow kit from an older build. */
    private boolean isLegacyKit(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return false;
        }
        var data = stack.getItemMeta().getPersistentDataContainer();
        return data.has(bowKey, PersistentDataType.BYTE)
                || data.has(arrowKey, PersistentDataType.BYTE);
    }

    private record ReturnState(Location location, GameMode gameMode) {
    }
}
