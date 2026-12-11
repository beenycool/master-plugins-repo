package gg.guab.minigames;

import gg.guab.core.ActivityLease;
import gg.guab.core.ActivityService;
import gg.guab.core.CooldownMap;
import gg.guab.core.GuabFx;
import gg.guab.core.GuabGlyphs;
import gg.guab.core.HudChannel;
import gg.guab.core.PointsService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Creeper Pit: a free-for-all in the disposable {@code guab_creeper} world.
 * Kills pay points, deaths cost points, and every respawn is immediate with a
 * fresh charged-creeper loadout.
 *
 * <p>Leaving tries the smart outside exit first: {@link CreeperArena#safeOutsideSpot}
 * finds dry ground 2-6 blocks beyond the square border, which keeps the player
 * out of the fight without dropping them into water, lava or the void. The
 * configured {@code battlepit.exit} (or the join spot with
 * {@code battlepit.exit-mode: join}) is the fallback only, used when no safe
 * outside column exists. Auto-leave teleports a fighter who is still in the
 * arena world; a player another plugin moved out of the world is never yanked.</p>
 */
public final class BattlePit implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    static final String METADATA_KEY = "guab.battlepit";
    private static final long KILL_CREDIT_MILLIS = 10_000L;
    static final String USE_PERMISSION = "guab.battlepit.use";
    static final String SPECTATE_PERMISSION = "guab.battlepit.spectate";
    /** Height above the verified arena spawn for a spectator vantage. */
    private static final double WATCH_HEIGHT = 8.0;

    private final GuabMinigamesPlugin plugin;
    private final CreeperArena arena;
    private final Set<UUID> fighters = new LinkedHashSet<>();
    private final Set<UUID> watchers = new LinkedHashSet<>();
    private final Map<UUID, GameModeState> savedGameModes = new HashMap<>();
    private final Map<UUID, Integer> streaks = new HashMap<>();
    private final Map<UUID, SessionStats> sessionStats = new HashMap<>();
    private final Map<UUID, Location> joinLocations = new HashMap<>();
    private final Map<UUID, Long> protectedUntil = new HashMap<>();
    private final Map<UUID, AttackCredit> lastAttackers = new HashMap<>();
    private final Map<UUID, ActivityLease> activityLeases = new HashMap<>();
    private final CooldownMap<UUID> joinCooldowns = new CooldownMap<>();
    private final SavedInventoryStore savedInventories;
    private final PitStatsStore careerStats;
    private BukkitTask task;
    private int autosaveTicks;

    public BattlePit(GuabMinigamesPlugin plugin, CreeperArena arena) {
        this.plugin = plugin;
        this.arena = arena;
        this.savedInventories = new SavedInventoryStore(
                new File(plugin.getDataFolder(), "saved-inventories.yml"), plugin.getLogger());
        this.careerStats = new PitStatsStore(plugin);
    }

    public void start() {
        if (persistStats()) {
            careerStats.load();
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        // Record the live streak champion before anything is cleared, so a restart cannot erase it.
        announceStreakChampion();
        if (persistStats()) {
            careerStats.save();
        }
        for (UUID id : new ArrayList<>(watchers)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                Location target = exitTarget(id);
                if (target != null) {
                    player.teleport(target);
                    player.setFallDistance(0);
                }
                if (shouldStripKit(true, outsideArena(target))) {
                    stripKitGear(player);
                }
            }
            releaseActivity(id);
        }
        watchers.clear();
        for (UUID id : new ArrayList<>(fighters)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                Location target = exitTarget(id);
                releaseRespawnHold(player);
                clearMetadata(player);
                clearBountyGlow(player);
                CreeperKit.clearEffects(player);
                restore(player);
                restoreGameMode(player);
                if (shouldStripKit(true, outsideArena(target))) {
                    stripKitGear(player);
                }
                if (target != null) {
                    player.teleport(target);
                    player.setFallDistance(0);
                }
            }
            releaseActivity(id);
        }
        fighters.clear();
        streaks.clear();
        protectedUntil.clear();
        joinLocations.clear();
        lastAttackers.clear();
        activityLeases.clear();
        savedGameModes.clear();
    }

    public boolean inPit(Player player) {
        return player != null && fighters.contains(player.getUniqueId());
    }

    /** True while a staff spectator is in a watching session. */
    public boolean isWatching(Player player) {
        return player != null && watchers.contains(player.getUniqueId());
    }

    /**
     * Pure join decision: only staff already in spectator watch the pit.
     * Everyone else, including staff arriving in survival or creative, fights.
     */
    static boolean shouldWatch(GameMode mode, boolean staff) {
        return staff && mode == GameMode.SPECTATOR;
    }

    /**
     * A fighter whose mode changes mid-session: spectator staff convert to a
     * watcher in place, everyone else is ejected.
     */
    static boolean shouldConvertToWatcher(GameMode mode, boolean staff) {
        return shouldWatch(mode, staff);
    }

    /** Watchers must stay in spectator; anything else ends the watching session. */
    static boolean shouldEndWatch(GameMode mode) {
        return mode != GameMode.SPECTATOR;
    }

    /** A spectate-only group may watch without {@code guab.battlepit.use}. */
    static boolean mayJoin(boolean use, boolean spectate, GameMode mode) {
        return use || shouldWatch(mode, spectate);
    }

    public int fighterCount() {
        return fighters.size();
    }

    public int streak(Player player) {
        return streaks.getOrDefault(player.getUniqueId(), 0);
    }

    public int topStreak() {
        int top = 0;
        for (int value : streaks.values()) {
            if (value > top) {
                top = value;
            }
        }
        return top;
    }

    /** Live session stats for a player, or {@code null} if they have never fought. */
    public SessionStats stats(UUID id) {
        return sessionStats.get(id);
    }

    public SessionStats stats(Player player) {
        return sessionStats.get(player.getUniqueId());
    }

    /** Case-insensitive lookup of the last session for an offline player. */
    public SessionStats statsByName(String name) {
        for (SessionStats stats : sessionStats.values()) {
            if (stats.name().equalsIgnoreCase(name)) {
                return stats;
            }
        }
        return null;
    }

    /** Session leaderboard, newest values first. */
    public List<SessionStats> leaderboard(String metric, int limit) {
        Comparator<SessionStats> comparator = switch (metric == null ? "" : metric.toLowerCase(Locale.ROOT)) {
            case "deaths" -> Comparator.comparingInt(SessionStats::deaths).reversed();
            case "streak" -> Comparator.comparingInt(SessionStats::bestStreak).reversed();
            default -> Comparator.comparingInt(SessionStats::kills).reversed();
        };
        return sessionStats.values().stream()
                .filter(SessionStats::hasPlayed)
                .sorted(comparator.thenComparing(SessionStats::name, String.CASE_INSENSITIVE_ORDER))
                .limit(Math.max(1, limit))
                .toList();
    }

    /** Career record for a player, or {@code null} if they have never fought. */
    public PitStatsStore.Career career(UUID id) {
        return careerStats.find(id);
    }

    public PitStatsStore.Career careerByName(String name) {
        return careerStats.findByName(name);
    }

    public List<PitStatsStore.Career> careerLeaderboard(String metric, int limit) {
        return careerStats.leaderboard(metric, limit);
    }

    /** Active bounty total on a player, or zero. */
    public long bounty(UUID id) {
        return careerStats.bountyAmount(id);
    }

    /** True when the location is inside the square creeper arena world border. */
    public boolean inArena(Location location) {
        if (location == null || !arena.isArenaWorld(location.getWorld())) {
            return false;
        }
        return withinArena(location.getX(), location.getZ(),
                arena.centerX(), arena.centerZ(), arena.borderRadius());
    }

    /** Pure arena check matching the square world border, exposed for tests. */
    static boolean withinArena(double x, double z, double centreX, double centreZ, double radius) {
        if (!Double.isFinite(x) || !Double.isFinite(z)
                || !Double.isFinite(centreX) || !Double.isFinite(centreZ)
                || !Double.isFinite(radius) || radius < 0.0) {
            return false;
        }
        // The border is a square, so the corners are playable. A circular check
        // used to cut them off even though players are physically inside it.
        return Math.abs(x - centreX) <= radius && Math.abs(z - centreZ) <= radius;
    }

    /**
     * A streak announcement interval of zero or less means "never announce".
     * This avoids the modulo-by-zero that used to crash the kill handler.
     */
    static boolean shouldAnnounceStreak(int streak, int every) {
        return streak > 0 && every > 0 && streak % every == 0;
    }

    /**
     * Clearing Speed/Resistance on join is only correct for someone who was in
     * the kit. An unrelated player's potion effects must be left alone.
     */
    static boolean shouldClearKitEffects(boolean savedInventory, boolean pitMarker, boolean pitLease) {
        return savedInventory || pitMarker || pitLease;
    }

    /**
     * Spawn protection swallows every damage cause, not just entity hits and
     * explosions: fall, fire, void, starvation and the rest are all blocked.
     */
    static boolean blocksSpawnDamage(boolean fighter, boolean protectedNow,
                                     EntityDamageEvent.DamageCause cause) {
        return fighter && protectedNow && cause != null;
    }

    /**
     * Pure kill reward: the killer only ever receives what the victim actually
     * lost, capped by {@code battlepit.kill-reward}. A victim with no points (or
     * a disabled death penalty) pays nothing, so nothing is minted.
     */
    static long killReward(long lost, long cap) {
        if (lost <= 0L || cap <= 0L) {
            return 0L;
        }
        return Math.min(lost, cap);
    }

    /**
     * Pure escape rule: somebody who was a fighter or watcher and ends up
     * outside the arena world keeps no kit-tagged gear. Watchers never receive
     * the kit, but the same sweep is harmless and covers picked-up stacks.
     */
    static boolean shouldStripKit(boolean sessionMember, boolean destinationOutsideArena) {
        return sessionMember && destinationOutsideArena;
    }

    /**
     * Pure spawn-protection rule: a protected fighter loses the shield the
     * moment they take the offensive, not only when they are the victim.
     */
    static boolean endsSpawnProtection(boolean fighter, boolean protectedNow, boolean offensive) {
        return fighter && protectedNow && offensive;
    }

    /** {@code battlepit.join-cooldown-seconds}, clamped to a sane 0-3600s. */
    static long joinCooldownMillis(long configuredSeconds) {
        return Math.clamp(configuredSeconds, 0L, 3600L) * 1000L;
    }

    public List<String> fighterNames() {
        List<String> names = new ArrayList<>();
        for (UUID id : fighters) {
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                names.add(online.getName());
            }
        }
        return names;
    }

    public List<String> watcherNames() {
        List<String> names = new ArrayList<>();
        for (UUID id : watchers) {
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                names.add(online.getName());
            }
        }
        return names;
    }

    public boolean join(Player player) {
        boolean use = player.hasPermission(USE_PERMISSION);
        boolean spectate = player.hasPermission(SPECTATE_PERMISSION);
        if (!mayJoin(use, spectate, player.getGameMode())) {
            msg(player, "&cYou need guab.battlepit.use to join the pit.", NamedTextColor.RED);
            return false;
        }
        if (!plugin.getConfig().getBoolean("battlepit.enabled", true)) {
            msg(player, "&cThe battle pit is closed.", NamedTextColor.RED);
            return false;
        }
        UUID id = player.getUniqueId();
        if (fighters.contains(id)) {
            msg(player, "&eYou are already in the battle pit.", NamedTextColor.YELLOW);
            return false;
        }
        if (watchers.contains(id)) {
            msg(player, "&eYou are already watching the pit. &f/pit leave&e to stop.",
                    NamedTextColor.YELLOW);
            return false;
        }
        // Another venue owns the player: joining would replace its lease and
        // teleport them out mid-hand, mid-show or mid-wedding.
        ActivityService activities = Bukkit.getServicesManager().load(ActivityService.class);
        if (activities != null
                && activities.busyElsewhere(id, ActivityService.Activity.BATTLE_PIT)) {
            msg(player, "&cFinish your current game first; the pit can wait.", NamedTextColor.RED);
            return false;
        }
        long joinCooldown = joinCooldownMillis(
                plugin.getConfig().getLong("battlepit.join-cooldown-seconds", 5));
        long joinRemaining = joinCooldowns.remainingMillis(id);
        if (joinRemaining > 0) {
            msg(player, "&eThe pit gate is still swinging. Try again in &f"
                    + ((joinRemaining + 999L) / 1000L) + "s&e.", NamedTextColor.YELLOW);
            return false;
        }
        World world = arena.ensureWorld();
        if (world == null) {
            msg(player, "&cThe creeper arena could not be generated. Ask an admin to run &f/pit reset&c.",
                    NamedTextColor.RED);
            return false;
        }
        if (shouldWatch(player.getGameMode(), spectate)) {
            return watch(player);
        }
        if (!fighters.add(id)) {
            msg(player, "&eYou are already in the battle pit.", NamedTextColor.YELLOW);
            return false;
        }
        Location spawn = arena.randomSpawn(onlineFighters(id));
        if (spawn == null) {
            // The world spawn is only a fallback after it verifies as dry land;
            // an ocean seed used to drop the player onto the water surface here.
            spawn = arena.safeSpawnLocation();
            if (spawn != null) {
                plugin.getLogger().warning("No random creeper pit spawn for " + player.getName()
                        + "; using the verified arena spawn point.");
            }
        }
        if (spawn == null) {
            fighters.remove(id);
            plugin.getLogger().warning("Refused battle pit join for " + player.getName()
                    + ": no safe land spawn in '" + arena.worldName() + "'.");
            msg(player, "&cThe pit has no dry land to spawn on. Ask an admin to run &f/pit reset&c.",
                    NamedTextColor.RED);
            return false;
        }
        streaks.put(id, 0);
        sessionStats.put(id, new SessionStats(player.getName()));
        protectedUntil.remove(id);
        lastAttackers.remove(id);
        joinLocations.put(id, player.getLocation().clone());
        GameModeState modeState = enterFighterMode(player);
        if (plugin.kitEnabled()) {
            // This snapshot is the ring's safety net: resetAndGive may leave the
            // live ring out when the 36-slot kit has no safe slot, and apply()
            // restores the snapshot (ring included) on leave. Capture always
            // happens before the clear, so no path can lose or duplicate it.
            // The 2x2 grid is taken out first: it sits outside the inventory
            // both the kit clear and the restore touch, so it belongs in the
            // snapshot or its contents would be lost.
            ItemStack[] grid = takeCraftingGrid(player);
            savedInventories.put(id, capture(player, modeState, grid));
            CreeperKit.resetAndGive(plugin, player);
        }
        player.teleport(spawn);
        player.setFallDistance(0);
        player.setFireTicks(0);
        player.setFoodLevel(20);
        var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            player.setHealth(maxHealth.getValue());
        }
        joinCooldowns.start(id, joinCooldown);
        clearMetadata(player);
        player.setMetadata(METADATA_KEY, new FixedMetadataValue(plugin, true));
        leaseActivity(player);
        arena.markUsed();
        protect(player);
        long bounty = careerStats.bountyAmount(id);
        if (bounty > 0) {
            applyBountyGlow(player);
            msg(player, "&cThere is a &6" + bounty + " point &cbounty on your head.", NamedTextColor.RED);
        }
        msg(player, "&aWelcome to the creeper pit. Kills pay up to &6"
                + plugin.getConfig().getLong("battlepit.kill-reward", 50)
                + " points&a (whatever the victim actually loses), deaths cost &6"
                + plugin.getConfig().getInt("battlepit.death-penalty", 25)
                + "&a. Charged creeper eggs and TNT destroy real terrain. Leave with &f/pit leave&a.",
                NamedTextColor.GRAY);
        broadcast("&e" + player.getName() + " &7entered the pit.", NamedTextColor.GRAY);
        return true;
    }

    /**
     * Staff-only spectator session: a vantage above the verified arena spawn,
     * no kit, stats or spawn protection, but the same BATTLE_PIT activity lease
     * as a fighter. The join location is kept so {@code exit-mode: join} still
     * returns the watcher to where they stood.
     */
    private boolean watch(Player player) {
        Location spawn = arena.safeSpawnLocation();
        if (spawn == null) {
            plugin.getLogger().warning("Refused battle pit watch for " + player.getName()
                    + ": no safe land spawn in '" + arena.worldName() + "'.");
            msg(player, "&cThe pit has no dry land to watch from. Ask an admin to run &f/pit reset&c.",
                    NamedTextColor.RED);
            return false;
        }
        UUID id = player.getUniqueId();
        watchers.add(id);
        joinLocations.put(id, player.getLocation().clone());
        leaseActivity(player);
        joinCooldowns.start(id, joinCooldownMillis(
                plugin.getConfig().getLong("battlepit.join-cooldown-seconds", 5)));
        Location vantage = spawn.clone().add(0.0, WATCH_HEIGHT, 0.0);
        player.teleport(vantage);
        player.setFallDistance(0);
        arena.markUsed();
        msg(player, "&7You are in the cheap seats. &f/pit leave &7brings you back down.",
                NamedTextColor.GRAY);
        broadcast("&7" + player.getName() + " is watching the pit.", NamedTextColor.DARK_GRAY, id);
        return true;
    }

    /**
     * Mid-fight conversion for spectator staff: release the fighter state and
     * restore the pre-pit inventory (never the pre-pit mode), keep the existing
     * join location, and re-lease the same BATTLE_PIT activity as a watcher.
     * The player is not teleported: they are already at a spectator vantage.
     */
    private void convertToWatcher(Player player) {
        UUID id = player.getUniqueId();
        Location joined = joinLocations.get(id);
        fighters.remove(id);
        cleanup(player, false);
        watchers.add(id);
        if (joined != null) {
            joinLocations.put(id, joined);
        }
        leaseActivity(player);
        msg(player, "&7You are now watching the pit from the cheap seats. &f/pit leave &7brings you back down.",
                NamedTextColor.GRAY);
        broadcast("&7" + player.getName() + " is now watching the pit.", NamedTextColor.DARK_GRAY, id);
    }

    public boolean leave(Player player) {
        return leave(player, LeaveReason.MANUAL);
    }

    private boolean leave(Player player, LeaveReason reason) {
        UUID id = player.getUniqueId();
        if (watchers.remove(id)) {
            return leaveWatcher(player, reason);
        }
        if (!fighters.remove(id)) {
            if (reason == LeaveReason.MANUAL) {
                msg(player, "&eYou are not in the battle pit.", NamedTextColor.YELLOW);
            }
            return false;
        }
        Location target = leavingTarget(player, id, reason);
        cleanup(player, reason != LeaveReason.GAMEMODE);
        if (shouldStripKit(true, outsideArena(target))) {
            stripKitGear(player);
        }
        if (target != null) {
            player.teleport(target);
            player.setFallDistance(0);
        }
        switch (reason) {
            case MANUAL -> {
                msg(player, "&7You left the battle pit.", NamedTextColor.GRAY);
                broadcast("&7" + player.getName() + " left the pit.", NamedTextColor.DARK_GRAY);
            }
            case AUTO_OUTSIDE -> {
                msg(player, "&7You left the pit because you moved outside the arena.", NamedTextColor.GRAY);
                broadcast("&7" + player.getName() + " wandered out of the pit.", NamedTextColor.DARK_GRAY);
            }
            case KICK -> {
                msg(player, "&cYou were removed from the battle pit.", NamedTextColor.RED);
                broadcast("&7" + player.getName() + " was removed from the pit.", NamedTextColor.DARK_GRAY);
            }
            case GAMEMODE -> msg(player, "&7You left the pit because your gamemode changed.",
                    NamedTextColor.GRAY);
            case PURGE -> msg(player, "&7The battle pit was purged.", NamedTextColor.GRAY);
        }
        return true;
    }

    /** Ends a watching session: smart outside exit (or fallback), no fighter cleanup. */
    private boolean leaveWatcher(Player player, LeaveReason reason) {
        UUID id = player.getUniqueId();
        Location target = leavingTarget(player, id, reason);
        joinLocations.remove(id);
        releaseActivity(id);
        if (shouldStripKit(true, outsideArena(target))) {
            stripKitGear(player);
        }
        if (target != null) {
            player.teleport(target);
            player.setFallDistance(0);
        }
        switch (reason) {
            case MANUAL -> msg(player, "&7You stopped watching the battle pit.", NamedTextColor.GRAY);
            case KICK -> msg(player, "&cYou were removed from the battle pit.", NamedTextColor.RED);
            case PURGE -> msg(player, "&7The battle pit was purged.", NamedTextColor.GRAY);
            case WATCH_GAMEMODE -> msg(player,
                    "&7You stopped watching because your gamemode changed.", NamedTextColor.GRAY);
            case WATCH_OUTSIDE -> msg(player,
                    "&7You stopped watching because you left the arena.", NamedTextColor.GRAY);
            default -> {
                // Auto-leave never applies to a fighter watcher.
            }
        }
        return true;
    }

    /** Removes a fighter. Used by `/battlepit kick`. */
    public boolean kick(Player target) {
        return leave(target, LeaveReason.KICK);
    }

    /** How many fighters and watchers a purge removed. */
    public record PurgeResult(int fighters, int watchers) {

        public int total() {
            return fighters + watchers;
        }
    }

    /** Removes every fighter and watcher, reporting both counts. */
    public PurgeResult purge() {
        int fightersRemoved = 0;
        for (UUID id : new ArrayList<>(fighters)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                if (leave(player, LeaveReason.PURGE)) {
                    fightersRemoved++;
                }
                continue;
            }
            fighters.remove(id);
            streaks.remove(id);
            protectedUntil.remove(id);
            joinLocations.remove(id);
            lastAttackers.remove(id);
            savedGameModes.remove(id);
            releaseActivity(id);
            fightersRemoved++;
        }
        // Watchers are not fighters, but a purge still clears the arena.
        int watchersRemoved = 0;
        for (UUID id : new ArrayList<>(watchers)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                if (leave(player, LeaveReason.PURGE)) {
                    watchersRemoved++;
                }
                continue;
            }
            watchers.remove(id);
            joinLocations.remove(id);
            releaseActivity(id);
            watchersRemoved++;
        }
        return new PurgeResult(fightersRemoved, watchersRemoved);
    }

    /** Everyone in a session, fighters plus watchers. */
    public int sessionCount() {
        return fighters.size() + watchers.size();
    }

    /** Regenerates the arena, removing every fighter first. */
    public boolean resetArena() {
        purge();
        return arena.reset();
    }

    /** Gives the current kit through the shared `/kit` cooldown, used by `/pit kit`. */
    public boolean giveKit(Player player) {
        if (!inPit(player)) {
            msg(player, "&cJoin the pit first: &f/pit join&c.", NamedTextColor.RED);
            return false;
        }
        if (!plugin.kitEnabled()) {
            msg(player, "&cThe creeper kit is disabled.", NamedTextColor.RED);
            return false;
        }
        if (plugin.kit() != null) {
            return plugin.kit().take(player);
        }
        CreeperKit.resetAndGive(plugin, player);
        protect(player);
        msg(player, "&aCreeper kit equipped.", NamedTextColor.GRAY);
        return true;
    }

    public CreeperArena arena() {
        return arena;
    }

    /**
     * Fallback exit used only when the smart outside-border spot is unavailable:
     * the configured {@code battlepit.exit}, or the join location with
     * {@code battlepit.exit-mode: join}.
     */
    private Location exitTarget(UUID id) {
        String mode = plugin.getConfig().getString("battlepit.exit-mode", "configured");
        if ("join".equalsIgnoreCase(mode)) {
            Location joined = joinLocations.get(id);
            if (joined != null && joined.getWorld() != null) {
                return joined;
            }
        }
        return exit();
    }

    /**
     * The destination for an exit. The smart outside-border spot is primary; the
     * configured exit / join location is the fallback when the arena ring is
     * ocean, void or lava.
     */
    private Location exitLocation(Player player, UUID id) {
        Location smart = smartExit(player);
        return smart != null ? smart : exitTarget(id);
    }

    /** The smart outside spot, or {@code null} when the player is not in the arena. */
    private Location smartExit(Player player) {
        if (player == null || !arena.isArenaWorld(player.getWorld())) {
            return null;
        }
        return arena.safeOutsideSpot(player.getLocation());
    }

    /**
     * The exit target for a leave reason. {@code WATCH_OUTSIDE} never teleports
     * (the watcher already left the arena world); {@code AUTO_OUTSIDE} teleports
     * only while the player is still in the arena world, so a player moved out
     * by another plugin is not yanked. Every other exit uses the smart spot with
     * the configured/join fallback.
     */
    private Location leavingTarget(Player player, UUID id, LeaveReason reason) {
        if (!reason.teleports() && reason != LeaveReason.AUTO_OUTSIDE) {
            return null;
        }
        if (reason == LeaveReason.AUTO_OUTSIDE && !arena.isArenaWorld(player.getWorld())) {
            return null;
        }
        return exitLocation(player, id);
    }

    /**
     * Releases every fighter resource. {@code restoreMode} is false for a
     * gamemode ejection: the player keeps the mode they just chose instead of
     * being yanked back into their pre-pit mode.
     */
    private void cleanup(Player player, boolean restoreMode) {
        UUID id = player.getUniqueId();
        streaks.remove(id);
        protectedUntil.remove(id);
        joinLocations.remove(id);
        lastAttackers.remove(id);
        releaseRespawnHold(player);
        clearMetadata(player);
        clearBountyGlow(player);
        CreeperKit.clearEffects(player);
        restore(player);
        if (restoreMode) {
            restoreGameMode(player);
        } else {
            savedGameModes.remove(id);
        }
        releaseActivity(id);
    }

    private void clearMetadata(Player player) {
        player.removeMetadata(METADATA_KEY, plugin);
    }

    /** True when an exit destination is outside (or missing from) the arena world. */
    private boolean outsideArena(Location target) {
        return target == null || target.getWorld() == null
                || !arena.isArenaWorld(target.getWorld());
    }

    /**
     * Removes kit-tagged stacks from inventory, armour, offhand, cursor and the
     * open crafting grid. Called on every exit path once the restore has run, so
     * a missed snapshot can never let arena gear leave the pit.
     */
    private void stripKitGear(Player player) {
        int removed = CreeperKit.stripKitGear(plugin, player);
        if (removed > 0) {
            plugin.getLogger().info("Removed " + removed + " creeper kit stack(s) from "
                    + player.getName() + " when their pit session ended.");
        }
    }

    /**
     * Records the pre-pit mode and flight state, then forces Survival. Staff
     * arriving in creative still fight; only spectator staff watch instead.
     * Returns the recorded state so the saved-inventory snapshot can persist it.
     */
    private GameModeState enterFighterMode(Player player) {
        GameModeState state = savedGameModes.computeIfAbsent(player.getUniqueId(),
                id -> new GameModeState(player.getGameMode(),
                        player.getAllowFlight(), player.isFlying()));
        player.setGameMode(GameMode.SURVIVAL);
        player.setAllowFlight(false);
        player.setFlying(false);
        return state;
    }

    /** Restores the recorded gamemode first, then the recorded flight state. */
    private void restoreGameMode(Player player) {
        GameModeState state = savedGameModes.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        player.setGameMode(state.mode());
        player.setAllowFlight(state.allowFlight());
        player.setFlying(state.allowFlight() && state.flying());
    }

    /** Records who last damaged a fighter, so explosion kills can be credited. */
    public void recordAttacker(UUID victim, UUID attacker) {
        if (victim == null || attacker == null || victim.equals(attacker)) {
            return;
        }
        lastAttackers.put(victim, new AttackCredit(attacker, System.currentTimeMillis()));
    }

    private UUID creditedAttacker(UUID victim) {
        AttackCredit credit = lastAttackers.get(victim);
        if (credit == null) {
            return null;
        }
        if (System.currentTimeMillis() - credit.at() > KILL_CREDIT_MILLIS) {
            lastAttackers.remove(victim);
            return null;
        }
        return credit.attacker();
    }

    boolean isProtected(UUID id) {
        Long until = protectedUntil.get(id);
        return until != null && until > System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID victimId = victim.getUniqueId();
        if (!fighters.contains(victimId)) {
            return;
        }
        protectedUntil.remove(victimId);
        boolean keepInventory = plugin.getConfig().getBoolean("battlepit.keep-inventory", true);
        if (keepInventory) {
            event.setKeepInventory(true);
            event.getDrops().clear();
        }
        event.setDroppedExp(0);

        SessionStats victimStats = statsFor(victim);
        PointsService points = points();
        int penalty = Math.max(0, plugin.getConfig().getInt("battlepit.death-penalty", 25));
        long lost = 0L;
        if (points != null && penalty > 0) {
            long before = points.get(victimId);
            points.take(victimId, penalty, "Battle Pit (death)");
            lost = before - points.get(victimId);
            if (lost > 0) {
                msg(victim, "&7You lost &c" + lost + " points&7.", NamedTextColor.GRAY);
            } else {
                msg(victim, "&7You had nothing left to lose.", NamedTextColor.GRAY);
            }
        }
        victimStats.addDeaths(1);
        victimStats.addPoints((int) Math.max(Integer.MIN_VALUE, -lost));
        careerStats.recordDeath(victimId, victim.getName());

        int lostStreak = streaks.getOrDefault(victimId, 0);
        victimStats.recordStreak(lostStreak);
        careerStats.recordStreak(victimId, victim.getName(), lostStreak);
        streaks.put(victimId, 0);

        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victimId)
                || !fighters.contains(killer.getUniqueId())) {
            UUID credited = creditedAttacker(victimId);
            Player online = credited == null ? null : Bukkit.getPlayer(credited);
            if (online != null && fighters.contains(online.getUniqueId())
                    && !online.getUniqueId().equals(victimId)) {
                killer = online;
            } else {
                killer = null;
            }
        }

        if (killer != null) {
            // Only what the victim actually lost, capped by the config. A
            // victim with an empty ledger pays nothing, so no points are minted.
            long reward = killReward(lost, plugin.getConfig().getLong("battlepit.kill-reward", 50));
            if (points != null && reward > 0L) {
                points.add(killer.getUniqueId(), reward, "Battle Pit (kill)");
            }
            int streak = streaks.merge(killer.getUniqueId(), 1, Integer::sum);
            SessionStats killerStats = statsFor(killer);
            killerStats.addKills(1);
            killerStats.addPoints((int) Math.min(Integer.MAX_VALUE, reward));
            killerStats.recordStreak(streak);
            careerStats.recordKill(killer.getUniqueId(), killer.getName(), streak);

            long balance = points == null ? 0L : points.get(killer.getUniqueId());
            String weapon = weaponName(killer, victim);
            broadcast("&6" + killer.getName() + " &7[" + weapon + "&7] &7eliminated &f"
                    + victim.getName() + "&7. &a+&6" + reward + " &7(&6" + balance
                    + " pts&7), streak &e" + streak + "&7.", NamedTextColor.GRAY);
            if (plugin.sounds(killer)) {
                killer.playSound(killer.getLocation(), "guab:pit_kill",
                        SoundCategory.PLAYERS, 0.75f, 1.0f);
            }
            Component killLine = GuabGlyphs.withIcon(true, killer, GuabGlyphs.SKULL,
                    NamedTextColor.DARK_RED, Component.text("Eliminated " + victim.getName()
                            + "  +" + reward + " pts  Streak " + streak, NamedTextColor.GOLD));
            plugin.actionBar(killer, killLine,
                    HudChannel.PRIORITY_CRITICAL, 40);
            String victimLoss = lost > 0 ? "  -" + lost + " pts" : "";
            plugin.actionBar(victim, Component.text("Eliminated by " + killer.getName()
                    + victimLoss, NamedTextColor.RED), HudChannel.PRIORITY_CRITICAL, 40);
            int every = plugin.getConfig().getInt("battlepit.streak-announce-every", 5);
            if (shouldAnnounceStreak(streak, every)) {
                plugin.actionBar(killer, Component.text("STREAK " + streak, NamedTextColor.YELLOW),
                        HudChannel.PRIORITY_CRITICAL, 60);
                Bukkit.broadcast(Component.text("[BattlePit] ", NamedTextColor.GOLD)
                        .append(Component.text(killer.getName() + " is on a " + streak + " kill streak!",
                                NamedTextColor.YELLOW)));
            }
            long bounty = claimBounty(victim, killer);
            if (bounty > 0) {
                killerStats.addPoints((int) Math.min(Integer.MAX_VALUE, bounty));
            }
            if (plugin.creeperCombat() != null) {
                plugin.creeperCombat().onKill(killer);
            }
        } else {
            broadcast("&7" + victim.getName() + " died in the pit"
                    + (lostStreak > 0 ? " and lost a " + lostStreak + " kill streak" : "") + ".",
                    NamedTextColor.GRAY);
            plugin.actionBar(victim, Component.text("You died in the pit", NamedTextColor.RED),
                    HudChannel.PRIORITY_CRITICAL, 40);
        }
        lastAttackers.remove(victimId);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamageTracked(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)
                || !fighters.contains(victim.getUniqueId())) {
            return;
        }
        // Keep the existing arrow-hit HP indicator; the kill feed itself never
        // prints health or coordinates.
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) {
            return;
        }
        Player attacker = attacker(byEntity.getDamager());
        if (attacker != null) {
            recordAttacker(victim.getUniqueId(), attacker.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (!fighters.contains(player.getUniqueId())) {
            return;
        }
        Location spawn = arena.randomSpawn(onlineFighters(player.getUniqueId()));
        if (spawn == null) {
            spawn = arena.safeSpawnLocation();
            if (spawn != null) {
                plugin.getLogger().warning("No random creeper pit spawn for " + player.getName()
                        + "; respawning at the verified arena spawn point.");
            }
        }
        if (spawn == null) {
            // Never respawn into the ocean: send the fighter out and clean up
            // their kit/lease instead of leaving them as a stranded fighter.
            plugin.getLogger().warning("No safe creeper pit spawn for " + player.getName()
                    + "; respawning outside '" + arena.worldName() + "' and removing them.");
            Location outside = exit();
            if (outside == null || arena.isArenaWorld(outside.getWorld())) {
                outside = Bukkit.getWorlds().getFirst().getSpawnLocation();
            }
            Location target = outside;
            event.setRespawnLocation(target);
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (!player.isOnline() || !fighters.contains(player.getUniqueId())) {
                    return;
                }
                leave(player, LeaveReason.KICK);
                msg(player, "&cNo safe land was left in the pit, so you were sent out.",
                        NamedTextColor.RED);
            });
            return;
        }
        event.setRespawnLocation(spawn);
        Location target = spawn;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || !fighters.contains(player.getUniqueId())) {
                return;
            }
            // A respawn must never put a fighter back into creative or spectator.
            if (player.getGameMode() != GameMode.SURVIVAL) {
                player.setGameMode(GameMode.SURVIVAL);
            }
            player.teleport(target);
            player.setFallDistance(0);
            player.setFireTicks(0);
            player.setFoodLevel(20);
            var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
            if (maxHealth != null) {
                player.setHealth(maxHealth.getValue());
            }
            player.setInvulnerable(false);
            if (plugin.kitEnabled()) {
                CreeperKit.resetAndGive(plugin, player);
            }
            applyBountyGlow(player);
            protect(player);
            int streak = streaks.getOrDefault(player.getUniqueId(), 0);
            String call = streak > 0 ? "STREAK " + streak : "FIGHT!";
            plugin.actionBar(player, Component.text(call, NamedTextColor.RED),
                    HudChannel.PRIORITY_CRITICAL, 40);
            GuabFx.arrival(player, call,
                    NamedTextColor.RED, Sound.ENTITY_ENDERMAN_TELEPORT, 1.2f);
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (fighters.contains(id)) {
            return;
        }
        clearBountyGlow(player);
        boolean staleKit = wasKitHolder(player, id);
        if (staleKit) {
            CreeperKit.clearEffects(player);
        }
        boolean inArenaWorld = arena.isArenaWorld(player.getWorld());
        if (inArenaWorld) {
            player.teleport(exit());
            player.setFallDistance(0);
        }
        if (staleKit || inArenaWorld) {
            // A crash or a screen left open mid-session can leave tagged gear on
            // the player; the saved inventory below must never be overwritten by
            // it, and the pit's gear must never survive a rejoin.
            stripKitGear(player);
        }
        if (!plugin.getConfig().getBoolean("battlepit.restore-saved-on-join", true)) {
            return;
        }
        SavedInventory saved = savedInventories.get(id);
        if (saved == null) {
            return;
        }
        apply(player, saved);
        savedInventories.remove(id);
        // A legacy snapshot could itself contain gear taken before the tag was
        // enforced; the pit's gear must never become player property.
        stripKitGear(player);
        // The saved entry also carries the pre-pit mode, so a crash mid-session
        // gives a Creative player their flight back instead of leaving them in
        // forced Survival. Legacy entries have no mode and are left alone.
        if (saved.mode() != null) {
            player.setGameMode(saved.mode());
            player.setAllowFlight(saved.allowFlight());
            player.setFlying(saved.allowFlight() && saved.flying());
        }
        savedGameModes.remove(id);
        msg(player, "&aYour saved battle pit inventory was restored.", NamedTextColor.GRAY);
    }

    private void releaseRespawnHold(Player player) {
        player.setInvulnerable(false);
    }

    /**
     * True when a joining player still carries kit state from a pit session:
     * a saved pre-pit inventory, the pit marker, or an active BATTLE_PIT lease.
     */
    private boolean wasKitHolder(Player player, UUID id) {
        ActivityService service = Bukkit.getServicesManager().load(ActivityService.class);
        return shouldClearKitEffects(
                savedInventories.contains(id),
                player.hasMetadata(METADATA_KEY),
                service != null && service.isActive(id, ActivityService.Activity.BATTLE_PIT));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        boolean wasFighter = fighters.remove(id);
        boolean wasWatcher = watchers.remove(id);
        if (wasFighter) {
            releaseRespawnHold(player);
            clearMetadata(player);
            clearBountyGlow(player);
            CreeperKit.clearEffects(player);
            restoreGameMode(player);
            if (player.isDead()) {
                // Respawning later would apply a stale inventory on top of the death
                // screen. Keep the saved gear so onJoin restores it once they are alive.
                broadcast("&7" + player.getName() + " left the pit.", NamedTextColor.DARK_GRAY);
            } else {
                restore(player);
                broadcast("&7" + player.getName() + " left the pit.", NamedTextColor.DARK_GRAY);
            }
            releaseActivity(id);
        }
        if (wasFighter || wasWatcher) {
            // The player data written on quit must not carry arena gear. A dead
            // fighter still has the live kit, so sweep it before the save.
            stripKitGear(player);
        }
        savedGameModes.remove(id);
        streaks.remove(id);
        protectedUntil.remove(id);
        joinLocations.remove(id);
        lastAttackers.remove(id);
        // The fighter branch already released its lease before this point.
        releaseActivity(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpawnProtectionDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        UUID id = victim.getUniqueId();
        if (!blocksSpawnDamage(fighters.contains(id), isProtected(id), event.getCause())) {
            return;
        }
        // Covers fall, fire, void, drowning, starvation and every other cause,
        // not only the entity hits handled below.
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Player attacker = attacker(event.getDamager());
        // Taking the offensive ends the shield even when the victim is not a
        // fighter (a watcher, a mob) and even when the hit is blocked: being
        // allowed to swing freely from behind a shield was the exploit.
        endSpawnProtection(attacker);
        if (!(event.getEntity() instanceof Player victim) || !fighters.contains(victim.getUniqueId())) {
            return;
        }
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (isProtected(victim.getUniqueId())) {
            event.setCancelled(true);
            msg(attacker, "&e" + victim.getName() + " &7is spawn protected.", NamedTextColor.GRAY);
            plugin.actionBar(victim, Component.text("Spawn protection blocked a hit", NamedTextColor.AQUA),
                    HudChannel.PRIORITY_CRITICAL, 30);
            return;
        }
        recordAttacker(victim.getUniqueId(), attacker.getUniqueId());
    }

    /**
     * Ends a fighter's spawn protection because they took the offensive. Called
     * from the melee/projectile damage handler and from the creeper egg/TNT
     * launch paths in {@link CreeperCombat}.
     */
    public void endSpawnProtection(Player attacker) {
        if (attacker == null) {
            return;
        }
        UUID id = attacker.getUniqueId();
        if (!endsSpawnProtection(fighters.contains(id), isProtected(id), true)) {
            return;
        }
        protectedUntil.remove(id);
        msg(attacker, "&7Your spawn protection ended because you attacked.", NamedTextColor.GRAY);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onArrowHit(EntityDamageByEntityEvent event) {
        if (!plugin.getConfig().getBoolean("battlepit.arrow-hp", true)) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim) || !(event.getDamager() instanceof Arrow arrow)) {
            return;
        }
        if (!(arrow.getShooter() instanceof Player shooter)
                || shooter.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (!fighters.contains(shooter.getUniqueId()) || !fighters.contains(victim.getUniqueId())) {
            return;
        }
        double max = 20.0;
        var maxHealth = victim.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            max = maxHealth.getValue();
        }
        double health = Math.max(0.0, victim.getHealth() - event.getFinalDamage());
        NamedTextColor colour = health <= max * 0.25
                ? NamedTextColor.RED
                : health <= max * 0.5 ? NamedTextColor.YELLOW : NamedTextColor.GREEN;
        Component hitLine = GuabGlyphs.withIcon(true, shooter, GuabGlyphs.HEART, colour,
                Component.text(String.format(Locale.ROOT, "Hit %s — %.1f/%.0f HP",
                        victim.getName(), health, max), colour));
        plugin.actionBar(shooter, hitLine, HudChannel.PRIORITY_HINT, 30);
    }

    private Player attacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        if (plugin.creeperCombat() != null) {
            UUID owner = plugin.creeperCombat().ownerOf(damager);
            if (owner != null) {
                Player player = Bukkit.getPlayer(owner);
                if (player != null) {
                    return player;
                }
            }
        }
        return null;
    }

    private String weaponName(Player killer, Player victim) {
        EntityDamageEvent last = victim.getLastDamageCause();
        if (last instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            if (damager instanceof Arrow) {
                return "bow";
            }
            if (damager instanceof Creeper) {
                return "creeper";
            }
            if (damager instanceof TNTPrimed) {
                return "tnt";
            }
            if (last.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                    || last.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
                return "explosion";
            }
        }
        return itemName(killer.getInventory().getItemInMainHand());
    }

    private String itemName(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getType() == Material.AIR) {
            return "fists";
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) {
            return PlainTextComponentSerializer.plainText().serialize(meta.displayName());
        }
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private SessionStats statsFor(Player player) {
        return sessionStats.computeIfAbsent(player.getUniqueId(),
                id -> new SessionStats(player.getName()));
    }

    private void protect(Player player) {
        int seconds = arena.spawnProtectionSeconds();
        protectedUntil.put(player.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);
        player.sendMessage(Component.text("[BattlePit] ", NamedTextColor.GOLD)
                .append(Component.text("Spawn protection for " + seconds + "s.", NamedTextColor.AQUA)));
    }

    private int protectionSeconds(UUID id) {
        Long until = protectedUntil.get(id);
        if (until == null) {
            return 0;
        }
        long left = until - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) Math.ceil(left / 1000.0);
    }

    private void tick() {
        if (persistStats() && ++autosaveTicks >= 60) {
            autosaveTicks = 0;
            careerStats.saveIfDirty();
        }
        // Watchers are policed here too: leaving spectator must not leave an
        // uncredited combatant in the arena, and a watcher moved out of the
        // world (for example through the hub) is no longer watching.
        for (UUID id : new ArrayList<>(watchers)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) {
                watchers.remove(id);
                joinLocations.remove(id);
                releaseActivity(id);
                continue;
            }
            if (shouldEndWatch(player.getGameMode())) {
                leave(player, LeaveReason.WATCH_GAMEMODE);
                continue;
            }
            if (!arena.isArenaWorld(player.getWorld())) {
                leave(player, LeaveReason.WATCH_OUTSIDE);
            }
        }
        arena.tickEmpty(fighters.isEmpty() && watchers.isEmpty());
        if (fighters.isEmpty()) {
            return;
        }
        boolean actionBar = plugin.getConfig().getBoolean("battlepit.action-bar", true);
        long now = System.currentTimeMillis();
        for (UUID id : new ArrayList<>(fighters)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) {
                continue;
            }
            // Staff `/gamemode spectator` converts a fighter into a watcher in
            // place; any other mode change must not leave an untouchable or
            // uncredited combatant in the pit.
            if (player.getGameMode() != GameMode.SURVIVAL) {
                if (shouldConvertToWatcher(player.getGameMode(),
                        player.hasPermission(SPECTATE_PERMISSION))) {
                    convertToWatcher(player);
                } else {
                    leave(player, LeaveReason.GAMEMODE);
                }
                continue;
            }
            if (plugin.getConfig().getBoolean("battlepit.auto-leave-outside", true)
                    && !player.isDead() && player.getHealth() > 0.0
                    && !inArena(player.getLocation())) {
                // Another plugin may have moved them out of the world entirely;
                // never yank that player back. If they are still in the arena
                // world, leavingTarget puts them on a safe spot just outside the
                // border instead of leaving a non-fighter in the fight.
                leave(player, LeaveReason.AUTO_OUTSIDE);
                continue;
            }
            Long until = protectedUntil.get(id);
            if (until != null && until <= now) {
                protectedUntil.remove(id);
                player.sendMessage(Component.text("[BattlePit] ", NamedTextColor.GOLD)
                        .append(Component.text("Spawn protection ended.", NamedTextColor.GRAY)));
            }
            if (!actionBar) {
                continue;
            }
            int streak = streaks.getOrDefault(id, 0);
            Component bar = Component.text("Creeper Pit", NamedTextColor.GOLD)
                    .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(fighters.size() + " fighters", NamedTextColor.GRAY))
                    .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("Streak " + streak, NamedTextColor.YELLOW))
                    .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("/pit leave", NamedTextColor.DARK_GRAY));
            int shield = protectionSeconds(id);
            if (shield > 0) {
                bar = bar.append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("Shield " + shield + "s", NamedTextColor.AQUA));
            }
            plugin.actionBar(player, bar, HudChannel.PRIORITY_HINT, 30);
        }
    }

    private List<Player> onlineFighters(UUID exclude) {
        List<Player> online = new ArrayList<>();
        for (UUID id : fighters) {
            if (id.equals(exclude)) {
                continue;
            }
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                online.add(player);
            }
        }
        return online;
    }

    /**
     * Records and announces the highest live streak before {@link #stop()} clears the
     * session, so the champion is remembered in the career file across a restart.
     */
    private void announceStreakChampion() {
        int top = topStreak();
        if (top <= 0) {
            return;
        }
        String champion = "a fighter";
        for (Map.Entry<UUID, Integer> entry : streaks.entrySet()) {
            int value = entry.getValue();
            if (value <= 0) {
                continue;
            }
            Player online = Bukkit.getPlayer(entry.getKey());
            if (online != null) {
                careerStats.recordStreak(entry.getKey(), online.getName(), value);
                if (value == top) {
                    champion = online.getName();
                }
            } else if (value == top) {
                PitStatsStore.Career career = careerStats.find(entry.getKey());
                if (career != null) {
                    champion = career.name();
                }
            }
        }
        broadcast("&6" + champion + " &7holds the pit streak record of &e" + top
                + "&7 and it survives the restart.", NamedTextColor.GOLD);
        plugin.getLogger().info("Battle pit streak champion " + champion + " (" + top
                + ") saved before shutdown.");
    }

    private boolean persistStats() {
        return plugin.getConfig().getBoolean("battlepit.persist-stats", true);
    }

    private void applyBountyGlow(Player player) {
        if (careerStats.bountyAmount(player.getUniqueId()) <= 0) {
            return;
        }
        player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, Integer.MAX_VALUE, 0,
                false, false, false));
    }

    private void clearBountyGlow(Player player) {
        if (careerStats.bountyAmount(player.getUniqueId()) > 0) {
            player.removePotionEffect(PotionEffectType.GLOWING);
        }
    }

    /**
     * Pays the victim's bounty to the killer and clears the highlight. A killer
     * who placed the bounty clears it without payment: refunding themselves
     * would turn a bounty into a free points printer. Legacy bounties with no
     * recorded placer stay claimable.
     */
    private long claimBounty(Player victim, Player killer) {
        PitStatsStore.Bounty bounty = careerStats.claimBounty(victim.getUniqueId());
        if (bounty == null || bounty.amount() <= 0) {
            return 0L;
        }
        victim.removePotionEffect(PotionEffectType.GLOWING);
        if (!PitStatsStore.claimableBy(bounty.placer(), killer.getUniqueId())) {
            broadcast("&6" + killer.getName() + " &7collected their own bounty on &f"
                    + victim.getName() + "&7; no payout.", NamedTextColor.GRAY);
            return 0L;
        }
        PointsService points = points();
        if (points != null) {
            points.add(killer.getUniqueId(), bounty.amount(), "Battle Pit (bounty)");
        }
        broadcast("&6" + killer.getName() + " &7claimed the &6" + bounty.amount()
                + (bounty.amount() == 1 ? " point" : " points") + " &7bounty on &f"
                + victim.getName() + "&7.", NamedTextColor.GOLD);
        if (plugin.sounds(killer)) {
            killer.playSound(killer.getLocation(), "guab:pit_kill",
                    SoundCategory.PLAYERS, 0.8f, 1.8f);
        }
        return bounty.amount();
    }

    /**
     * Player-funded bounty: the points leave the placer immediately and are paid to
     * whoever kills the target. Rejects zero/negative amounts, offline targets, targets
     * outside the pit and totals above {@code battlepit.bounty.max}.
     */
    public boolean placeBounty(Player placer, Player target, long amount) {
        if (amount <= 0) {
            msg(placer, "&cThe bounty must be greater than zero.", NamedTextColor.RED);
            return false;
        }
        if (!plugin.getConfig().getBoolean("battlepit.bounty.enabled", true)) {
            msg(placer, "&cBounties are disabled.", NamedTextColor.RED);
            return false;
        }
        if (placer.getUniqueId().equals(target.getUniqueId())) {
            msg(placer, "&cYou cannot put a bounty on yourself.", NamedTextColor.RED);
            return false;
        }
        if (!inPit(target)) {
            msg(placer, "&c" + target.getName() + " is not in the battle pit.", NamedTextColor.RED);
            return false;
        }
        long max = plugin.getConfig().getLong("battlepit.bounty.max", 0L);
        long existing = careerStats.bountyAmount(target.getUniqueId());
        if (max > 0 && (amount > max || existing + amount > max)) {
            msg(placer, "&cThe total bounty on " + target.getName() + " is capped at &6"
                    + max + " points&c.", NamedTextColor.RED);
            return false;
        }
        PointsService points = points();
        if (points == null) {
            msg(placer, "&cPoints are unavailable right now.", NamedTextColor.RED);
            return false;
        }
        if (!points.take(placer.getUniqueId(), amount, "Battle Pit (bounty)")) {
            msg(placer, "&cYou do not have &6" + amount + " points&c.", NamedTextColor.RED);
            return false;
        }
        long total = careerStats.addBounty(target.getUniqueId(), target.getName(), amount,
                placer.getUniqueId());
        applyBountyGlow(target);
        Bukkit.broadcast(Component.text("[BattlePit] ", NamedTextColor.GOLD)
                .append(Component.text(placer.getName() + " placed a ", NamedTextColor.GRAY))
                .append(Component.text(total + " point", NamedTextColor.GOLD))
                .append(Component.text(" bounty on ", NamedTextColor.GRAY))
                .append(Component.text(target.getName(), NamedTextColor.RED))
                .append(Component.text(".", NamedTextColor.GRAY)));
        return true;
    }

    /** A stable location used by status/exit display; spawns themselves are random. */
    public Location spawn() {
        return arena.safeSpawnLocation();
    }

    public Location exit() {
        Location configured = location("battlepit.exit");
        return configured != null ? configured : Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    public void setExit(Location location) {
        writeLocation("battlepit.exit", location);
    }

    private Location location(String path) {
        String worldName = plugin.getConfig().getString(path + ".world");
        if (worldName == null) {
            return null;
        }
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }
        return new Location(world,
                plugin.getConfig().getDouble(path + ".x"),
                plugin.getConfig().getDouble(path + ".y"),
                plugin.getConfig().getDouble(path + ".z"),
                (float) plugin.getConfig().getDouble(path + ".yaw"),
                (float) plugin.getConfig().getDouble(path + ".pitch"));
    }

    private void writeLocation(String path, Location location) {
        plugin.getConfig().set(path + ".world", location.getWorld().getName());
        plugin.getConfig().set(path + ".x", location.getX());
        plugin.getConfig().set(path + ".y", location.getY());
        plugin.getConfig().set(path + ".z", location.getZ());
        plugin.getConfig().set(path + ".yaw", location.getYaw());
        plugin.getConfig().set(path + ".pitch", location.getPitch());
        plugin.saveConfig();
    }

    private PointsService points() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        return registration == null ? null : registration.getProvider();
    }

    private void broadcast(String legacy, NamedTextColor fallback) {
        broadcast(legacy, fallback, null);
    }

    private void broadcast(String legacy, NamedTextColor fallback, UUID except) {
        Component message = Component.text("[BattlePit] ", NamedTextColor.GOLD)
                .append(LEGACY.deserialize(legacy));
        Set<UUID> audience = new LinkedHashSet<>(fighters);
        audience.addAll(watchers);
        for (UUID id : audience) {
            if (id.equals(except)) {
                continue;
            }
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.sendMessage(message);
            }
        }
    }

    private void msg(Player player, String legacy, NamedTextColor fallback) {
        player.sendMessage(Component.text("[BattlePit] ", NamedTextColor.GOLD)
                .append(LEGACY.deserialize(legacy)));
    }

    public String formatLocation(Location location) {
        if (location == null) {
            return "not set";
        }
        return location.getWorld().getName() + " " + formatCoordinates(location);
    }

    private String formatCoordinates(Location location) {
        return String.format(Locale.ROOT, "%.1f, %.1f, %.1f",
                location.getX(), location.getY(), location.getZ());
    }

    private SavedInventory capture(Player player, GameModeState modeState, ItemStack[] grid) {
        PlayerInventory inventory = player.getInventory();
        GameModeState state = modeState == null
                ? new GameModeState(player.getGameMode(), player.getAllowFlight(), player.isFlying())
                : modeState;
        return new SavedInventory(
                clone(inventory.getContents()),
                clone(inventory.getArmorContents()),
                inventory.getItemInOffHand() == null ? null : inventory.getItemInOffHand().clone(),
                player.getItemOnCursor() == null ? null : player.getItemOnCursor().clone(),
                inventory.getHeldItemSlot(),
                player.getLevel(),
                player.getExp(),
                state.mode(),
                state.allowFlight(),
                state.flying(),
                clone(grid),
                player.getHealth(),
                player.getFoodLevel(),
                player.getSaturation(),
                player.getFireTicks(),
                savedEffects(player),
                System.currentTimeMillis());
    }

    /**
     * Takes the player's open 2x2 crafting grid out of the view and returns it
     * for the snapshot. Doing this before the kit wipe means the four grid
     * slots are neither lost with the inventory clear nor dropped when the view
     * closes. A 3x3 workbench grid cannot fit the four-slot snapshot, so that
     * view is closed first and its items return to the inventory that is
     * captured next.
     */
    private static ItemStack[] takeCraftingGrid(Player player) {
        ItemStack[] grid = SavedInventory.emptyGrid();
        Inventory top = player.getOpenInventory().getTopInventory();
        if (!(top instanceof CraftingInventory crafting)) {
            return grid;
        }
        ItemStack[] matrix = crafting.getMatrix();
        if (matrix.length != SavedInventory.GRID_SIZE) {
            player.closeInventory();
            return grid;
        }
        boolean any = false;
        for (int index = 0; index < matrix.length; index++) {
            if (matrix[index] != null && !matrix[index].getType().isAir()) {
                grid[index] = matrix[index].clone();
                any = true;
            }
        }
        if (any) {
            crafting.setMatrix(new ItemStack[matrix.length]);
        }
        return grid;
    }

    /** Puts the pre-pit grid back, or returns it to the inventory when no grid is open. */
    private void restoreCraftingGrid(Player player, ItemStack[] grid) {
        if (grid == null || grid.length == 0) {
            return;
        }
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top instanceof CraftingInventory crafting && crafting.getMatrix().length == grid.length) {
            ItemStack[] matrix = new ItemStack[grid.length];
            boolean any = false;
            for (int index = 0; index < grid.length; index++) {
                if (grid[index] != null) {
                    matrix[index] = grid[index].clone();
                    any = true;
                }
            }
            if (any) {
                crafting.setMatrix(matrix);
            }
            return;
        }
        PlayerInventory inventory = player.getInventory();
        for (ItemStack item : grid) {
            if (item == null) {
                continue;
            }
            var leftover = inventory.addItem(item.clone());
            for (ItemStack overflow : leftover.values()) {
                // Last resort only: vanilla would drop these when a full
                // inventory closes the crafting view, so nothing is destroyed.
                player.getWorld().dropItemNaturally(player.getLocation(), overflow);
            }
        }
    }

    private static List<SavedInventory.SavedEffect> savedEffects(Player player) {
        List<SavedInventory.SavedEffect> saved = new ArrayList<>();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            String key = SavedInventory.trackedKey(effect.getType());
            if (key != null) {
                saved.add(new SavedInventory.SavedEffect(key,
                        effect.getDuration(), effect.getAmplifier()));
            }
        }
        return saved;
    }

    private void restore(Player player) {
        SavedInventory saved = savedInventories.remove(player.getUniqueId());
        if (saved != null) {
            apply(player, saved);
        }
    }

    private void apply(Player player, SavedInventory saved) {
        PlayerInventory inventory = player.getInventory();
        // Any kit stack parked in the grid is discarded before the pre-pit
        // inventory and grid are restored over it.
        CreeperKit.clearCraftingGrid(player);
        inventory.clear();
        inventory.setContents(saved.contents());
        inventory.setArmorContents(saved.armor());
        inventory.setItemInOffHand(saved.offHand());
        inventory.setHeldItemSlot(saved.heldSlot());
        player.setItemOnCursor(saved.cursor());
        player.setLevel(saved.level());
        player.setExp(saved.exp());
        restoreCraftingGrid(player, saved.grid());
        restoreVitals(player, saved);
    }

    /**
     * Restores the pre-pit health, food, saturation, fire ticks and tracked
     * potion effects, so joining and leaving is never a free heal or a free
     * effect cleanse. Tracked effects are removed first, so an absorption
     * gained from a pit golden apple does not escape either; pre-pit effects
     * come back with the session time subtracted.
     */
    private static void restoreVitals(Player player, SavedInventory saved) {
        if (!player.isDead() && saved.health() > 0.0) {
            var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
            double cap = maxHealth == null ? 20.0 : maxHealth.getValue();
            player.setHealth(Math.max(1.0, Math.min(cap, saved.health())));
        }
        int food = Math.clamp(saved.foodLevel(), 0, SavedInventory.MAX_FOOD);
        player.setFoodLevel(food);
        player.setSaturation(Math.max(0.0f, Math.min((float) food, saved.saturation())));
        player.setFireTicks(Math.max(0, saved.fireTicks()));
        long elapsedTicks = saved.savedAt() > 0L
                ? Math.max(0L, (System.currentTimeMillis() - saved.savedAt()) / 50L)
                : 0L;
        for (String key : SavedInventory.TRACKED_EFFECT_KEYS) {
            PotionEffectType type = SavedInventory.trackedType(key);
            if (type != null) {
                player.removePotionEffect(type);
            }
        }
        for (SavedInventory.SavedEffect effect : saved.effects()) {
            PotionEffectType type = SavedInventory.trackedType(effect.key());
            if (type == null) {
                continue;
            }
            int duration = effect.duration();
            if (duration == 0) {
                continue;
            }
            if (duration != PotionEffect.INFINITE_DURATION) {
                long remaining = duration - elapsedTicks;
                if (remaining <= 0L) {
                    continue;
                }
                duration = (int) Math.min(Integer.MAX_VALUE, remaining);
            }
            player.addPotionEffect(new PotionEffect(type, duration,
                    Math.max(0, effect.amplifier()), false, true, true));
        }
    }

    private static ItemStack[] clone(ItemStack[] items) {
        ItemStack[] copy = new ItemStack[items.length];
        for (int index = 0; index < items.length; index++) {
            copy[index] = items[index] == null ? null : items[index].clone();
        }
        return copy;
    }

    // ---------------------------------------------------------------- activity

    private void leaseActivity(Player player) {
        ActivityService service = Bukkit.getServicesManager().load(ActivityService.class);
        if (service == null) {
            return;
        }
        releaseActivity(player.getUniqueId());
        ActivityService.ActivityFlags flags = new ActivityService.ActivityFlags(
                true, true, true, true, false, false, "Creeper Pit");
        ActivityLease lease = service.lease(plugin, player.getUniqueId(),
                ActivityService.Activity.BATTLE_PIT, flags);
        activityLeases.put(player.getUniqueId(), lease);
    }

    private void releaseActivity(UUID id) {
        ActivityLease lease = activityLeases.remove(id);
        if (lease != null) {
            lease.close();
        }
    }

    private record AttackCredit(UUID attacker, long at) {
    }

    /** Pre-pit gamemode and flight state, restored on every exit path. */
    private record GameModeState(GameMode mode, boolean allowFlight, boolean flying) {
    }

    static final class SessionStats {

        private final String name;
        private int kills;
        private int deaths;
        private int bestStreak;
        private int points;

        SessionStats(String name) {
            this.name = name == null ? "unknown" : name;
        }

        String name() {
            return name;
        }

        int kills() {
            return kills;
        }

        int deaths() {
            return deaths;
        }

        int bestStreak() {
            return bestStreak;
        }

        int points() {
            return points;
        }

        boolean hasPlayed() {
            return kills > 0 || deaths > 0 || points != 0;
        }

        String kd() {
            if (deaths == 0) {
                return kills == 0 ? "0.00" : String.format(Locale.ROOT, "%.2f", (double) kills);
            }
            return String.format(Locale.ROOT, "%.2f", (double) kills / deaths);
        }

        void addKills(int amount) {
            kills += amount;
        }

        void addDeaths(int amount) {
            deaths += amount;
        }

        void addPoints(int amount) {
            points += amount;
        }

        void recordStreak(int streak) {
            if (streak > bestStreak) {
                bestStreak = streak;
            }
        }
    }

    private enum LeaveReason {
        MANUAL(true),
        AUTO_OUTSIDE(false),
        KICK(true),
        GAMEMODE(true),
        WATCH_GAMEMODE(true),
        WATCH_OUTSIDE(false),
        PURGE(true);

        private final boolean teleports;

        LeaveReason(boolean teleports) {
            this.teleports = teleports;
        }

        boolean teleports() {
            return teleports;
        }
    }
}
