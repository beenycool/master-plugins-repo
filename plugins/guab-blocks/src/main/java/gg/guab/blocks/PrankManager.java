package gg.guab.blocks;

import gg.guab.core.ActivityService;
import gg.guab.core.CooldownMap;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

public final class PrankManager {

    /** Soft convention shared with GuabMinigames; no compile-time dependency. */
    static final String PIT_METADATA = "guab.battlepit";

    private static final int DISPLAY_LIFETIME_TICKS = 12;
    private static final int MAX_DISPLAYS = 64;

    private final GuabBlocksPlugin plugin;
    private final CooldownMap<UUID> playerCooldowns = new CooldownMap<>();
    private final CooldownMap<String> blockCooldowns = new CooldownMap<>();
    private final CooldownMap<UUID> swapCooldowns = new CooldownMap<>();
    private final Map<String, PendingRestore> pendingRestores = new HashMap<>();
    private final Set<BlockDisplay> activeDisplays = new LinkedHashSet<>();
    private final AtomicInteger damageSourceIds = new AtomicInteger(10_000);

    public PrankManager(GuabBlocksPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean trigger(Player player, Block block, PrankBlock entry) {
        if (pranksBlocked(player)) {
            return false;
        }
        BlocksConfig config = plugin.config();

        if (playerCooldowns.remainingMillis(player.getUniqueId()) > 0L) {
            return false;
        }
        long blockCooldown = entry.cooldownSeconds() != null
                ? entry.cooldownSeconds() * 1000L
                : config.perBlockCooldownMillis();
        if (blockCooldowns.remainingMillis(entry.key()) > 0L) {
            return false;
        }
        if (entry.type() == PrankType.SWAP
                && swapCooldowns.remainingMillis(player.getUniqueId()) > 0L) {
            return false;
        }

        // Do not burn a player/block cooldown unless the prank actually happened.
        Set<String> affected = apply(player, block, entry, config, false);
        if (affected.isEmpty()) {
            return false;
        }
        playerCooldowns.start(player.getUniqueId(), config.perPlayerCooldownMillis());
        for (String key : affected) {
            blockCooldowns.start(key, blockCooldown);
        }
        if (entry.type() == PrankType.SWAP) {
            swapCooldowns.start(player.getUniqueId(), config.swapCooldownMillis());
        }
        return true;
    }

    /**
     * Admin test path: ignores chance, cooldowns and activity prank suppression
     * so staff can verify a trap while a player is in a minigame. This is the
     * deliberate override; normal triggers use {@link #trigger(Player, Block,
     * PrankBlock)} and are suppressed by {@code ActivityFlags.suppressPranks}.
     * Creative, spectator, dead players and the legacy battle-pit metadata flag
     * stay off limits, and swap's own safety checks still apply.
     */
    public boolean triggerForced(Player player, Block block, PrankBlock entry) {
        if (isExcluded(player)) {
            return false;
        }
        Set<String> affected = apply(player, block, entry, plugin.config(), true);
        if (affected.isEmpty()) {
            return false;
        }
        if (entry.type() == PrankType.SWAP) {
            swapCooldowns.start(player.getUniqueId(), plugin.config().swapCooldownMillis());
        }
        return true;
    }

    private Set<String> apply(Player player, Block block, PrankBlock entry, BlocksConfig config, boolean force) {
        return switch (entry.type()) {
            case FAKE -> fake(block, entry, config, force);
            case JINX -> jinx(player, entry, config) ? Set.of(entry.key()) : Set.of();
            case SWAP -> swap(player, config) ? Set.of(entry.key()) : Set.of();
        };
    }

    /** Creative, spectator, dead players and battle-pit fighters are off limits. */
    public boolean isExcluded(Player player) {
        if (player.isDead() || player.getHealth() <= 0.0) {
            return true;
        }
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return true;
        }
        return player.hasMetadata(PIT_METADATA) || player.hasMetadata("battlepit");
    }

    /**
     * True when a normal trigger must do nothing: the legacy battle-pit metadata
     * flag, or an activity lease that asks for prank suppression. Fake, jinx and
     * swap triggers all go through this gate; the swap eligibility check is an
     * additional guard, not a replacement.
     */
    static boolean pranksBlocked(boolean excluded, ActivityService service, UUID player) {
        return excluded || suppressesPranks(service, player);
    }

    /**
     * Reads {@code ActivityFlags.suppressPranks}. The service is absent when an
     * older GuabCore jar is installed; the battle-pit metadata fallback in
     * {@link #isExcluded(Player)} still applies in that case.
     */
    static boolean suppressesPranks(ActivityService service, UUID player) {
        return service != null && player != null
                && service.suppresses(player, ActivityService.ActivityFlags::suppressPranks);
    }

    private boolean pranksBlocked(Player player) {
        ActivityService service = Bukkit.getServicesManager().load(ActivityService.class);
        return pranksBlocked(isExcluded(player), service, player.getUniqueId());
    }

    public void forget(Player player) {
        UUID id = player.getUniqueId();
        playerCooldowns.clear(id);
        swapCooldowns.clear(id);
    }

    public void restoreAll() {
        for (String key : List.copyOf(pendingRestores.keySet())) {
            restore(key);
        }
    }

    public PendingRestoreInfo pending(Block block) {
        return pending(BlockStore.key(block));
    }

    public PendingRestoreInfo pending(String world, int x, int y, int z) {
        return pending(BlockStore.normalizeWorld(world) + ";" + x + ";" + y + ";" + z);
    }

    private PendingRestoreInfo pending(String key) {
        PendingRestore pending = pendingRestores.get(key);
        if (pending == null) {
            return null;
        }
        return new PendingRestoreInfo(pending.world, pending.x, pending.y, pending.z,
                pending.data.getAsString());
    }

    public int pendingCount() {
        return pendingRestores.size();
    }

    public boolean restoreAt(String world, int x, int y, int z) {
        return restore(BlockStore.normalizeWorld(world) + ";" + x + ";" + y + ";" + z);
    }

    public void shutdown() {
        removeActiveDisplays();
        if (plugin.config().restoreOnDisable()) {
            restoreAll();
            return;
        }
        int left = pendingRestores.size();
        for (PendingRestore pending : pendingRestores.values()) {
            if (pending.task != null) {
                pending.task.cancel();
            }
        }
        pendingRestores.clear();
        if (left > 0) {
            plugin.getLogger().warning("Left " + left + " fake block(s) as air because fake.restore-on-disable is false.");
        }
    }

    // ------------------------------------------------------------------
    // Fake pitfalls: cracks -> block display swing -> restore
    // ------------------------------------------------------------------

    private Set<String> fake(Block stepped, PrankBlock entry, BlocksConfig config, boolean force) {
        List<Block> group = groupFor(stepped, config);
        if (group.isEmpty()) {
            return Set.of();
        }

        double chance = entry.chance() != null ? entry.chance() : config.fakeChance();
        if (!force && (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance)) {
            return Set.of();
        }

        // A block that is already open must not be opened twice.
        List<Block> openable = new ArrayList<>(group.size());
        Set<String> keys = new LinkedHashSet<>();
        for (Block block : group) {
            String key = BlockStore.key(block);
            if (!pendingRestores.containsKey(key)) {
                openable.add(block);
                keys.add(key);
            }
        }
        if (openable.isEmpty()) {
            return Set.of();
        }

        int sourceId = damageSourceIds.incrementAndGet();
        int crackTicks = config.fakeCrackTicks();
        for (int tick = 0; tick < crackTicks; tick += 2) {
            int delay = tick;
            if (delay == 0) {
                sendCracks(openable, 0.7f, sourceId, config.fakeCrackSound());
            } else {
                Bukkit.getScheduler().runTaskLater(plugin,
                        () -> sendCracks(openable, 0.7f, sourceId, config.fakeCrackSound()), delay);
            }
        }

        Bukkit.getScheduler().runTaskLater(plugin,
                () -> open(openable, entry, config, sourceId), crackTicks);
        return keys;
    }

    /**
     * Connected run of tagged fake blocks on the stepped block's Y layer. A
     * hand-tagged 2x2 floor therefore opens as one trap, and
     * {@code /guabblocks add fake 3} tags a 5x5 slab.
     */
    private List<Block> groupFor(Block stepped, BlocksConfig config) {
        PrankBlock startEntry = plugin.blocks().get(stepped);
        if (startEntry == null || startEntry.type() != PrankType.FAKE) {
            return List.of();
        }
        String world = stepped.getWorld().getName();
        int y = stepped.getY();
        List<TrapGrouping.Pos> tagged = new ArrayList<>();
        for (PrankBlock block : plugin.blocks().all()) {
            if (block.type() == PrankType.FAKE
                    && BlockStore.normalizeWorld(block.world()).equals(BlockStore.normalizeWorld(world))
                    && block.y() == y) {
                tagged.add(new TrapGrouping.Pos(block.world(), block.x(), block.y(), block.z()));
            }
        }
        TrapGrouping.Pos start = new TrapGrouping.Pos(world, stepped.getX(), y, stepped.getZ());
        List<TrapGrouping.Pos> connected = TrapGrouping.connected(tagged, start,
                config.fakeMaxGroupBlocks());
        List<Block> blocks = new ArrayList<>(connected.size());
        for (TrapGrouping.Pos pos : connected) {
            blocks.add(stepped.getWorld().getBlockAt(pos.x(), pos.y(), pos.z()));
        }
        return blocks;
    }

    private void sendCracks(List<Block> blocks, float progress, int sourceId, Sound sound) {
        Location soundAt = null;
        for (Block block : blocks) {
            Location center = block.getLocation().add(0.5, 0.5, 0.5);
            boolean audience = false;
            for (Player viewer : block.getWorld().getNearbyPlayers(center, 32.0)) {
                viewer.sendBlockDamage(block.getLocation(), progress, sourceId);
                audience = true;
            }
            if (audience && soundAt == null) {
                soundAt = center;
            }
        }
        // One faint tap per pulse, not one per block in a 3x3 trap.
        if (soundAt != null && sound != null) {
            soundAt.getWorld().playSound(soundAt, sound, SoundCategory.BLOCKS, 0.35f, 1.45f);
        }
    }

    private void open(List<Block> group, PrankBlock entry, BlocksConfig config, int sourceId) {
        Sound sound = entry.breakSound() != null
                ? BlocksConfig.resolveSound(entry.breakSound(), config.fakeBreakSound(), plugin.getLogger())
                : config.fakeBreakSound();
        int delay = entry.restoreDelayTicks() != null
                ? entry.restoreDelayTicks()
                : config.fakeRestoreDelayTicks();

        for (Block block : group) {
            if (!BlockStore.isSimpleSolid(block)) {
                plugin.getLogger().warning("Skipped fake block at " + BlockStore.key(block)
                        + " because it is no longer a simple solid block.");
                continue;
            }
            PrankBlock current = plugin.blocks().get(block);
            if (current == null || current.type() != PrankType.FAKE) {
                continue;
            }
            String key = BlockStore.key(block);
            if (pendingRestores.containsKey(key)) {
                continue;
            }

            BlockData original = block.getBlockData().clone();
            PendingRestore pending = new PendingRestore(
                    block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), original);
            pendingRestores.put(key, pending);

            Location center = block.getLocation().add(0.5, 0.5, 0.5);
            // Clear the crack overlay before the block update, then swap in the
            // falling display so the floor visibly drops instead of blinking out.
            clearCracks(block, sourceId);
            block.setBlockData(Material.AIR.createBlockData(), false);
            spawnFallingDisplay(center, original);
            block.getWorld().spawnParticle(Particle.BLOCK, center, 22, 0.32, 0.12, 0.32, original);
            block.getWorld().playSound(center, sound, SoundCategory.BLOCKS, 1.0f, 0.9f);

            pending.task = Bukkit.getScheduler().runTaskLater(plugin, () -> restore(key), delay);
        }
    }

    private void clearCracks(Block block, int sourceId) {
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        for (Player viewer : block.getWorld().getNearbyPlayers(center, 32.0)) {
            viewer.sendBlockDamage(block.getLocation(), 0.0f, sourceId);
        }
    }

    private void spawnFallingDisplay(Location center, BlockData data) {
        World world = center.getWorld();
        if (world == null) {
            return;
        }
        BlockDisplay display = world.spawn(center, BlockDisplay.class, entity -> {
            entity.setBlock(data);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setViewRange(1.2f);
            entity.setShadowRadius(0.0f);
            entity.setShadowStrength(0.0f);
            entity.setInterpolationDuration(6);
            entity.setInterpolationDelay(0);
            entity.setTeleportDuration(6);
            entity.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(),
                    new Vector3f(1.0f, 1.0f, 1.0f), new AxisAngle4f()));
        });
        if (display == null) {
            return;
        }
        activeDisplays.add(display);
        if (activeDisplays.size() > MAX_DISPLAYS) {
            BlockDisplay eldest = activeDisplays.iterator().next();
            activeDisplays.remove(eldest);
            if (eldest.isValid()) {
                eldest.remove();
            }
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!display.isValid()) {
                return;
            }
            // Swing sideways and drop through the hole over six interpolated ticks.
            display.setTransformation(new Transformation(
                    new Vector3f(0.0f, -1.15f, 0.0f),
                    new AxisAngle4f(0.55f, 1.0f, 0.0f, 0.25f),
                    new Vector3f(1.0f, 1.0f, 1.0f),
                    new AxisAngle4f(0.12f, 0.0f, 0.0f, 1.0f)));
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> removeDisplay(display),
                DISPLAY_LIFETIME_TICKS);
    }

    private void removeDisplay(BlockDisplay display) {
        activeDisplays.remove(display);
        if (display != null && display.isValid()) {
            display.remove();
        }
    }

    private void removeActiveDisplays() {
        for (BlockDisplay display : List.copyOf(activeDisplays)) {
            if (display.isValid()) {
                display.remove();
            }
        }
        activeDisplays.clear();
    }

    // ------------------------------------------------------------------
    // Jinx: physical attribute twists instead of a chat narration
    // ------------------------------------------------------------------

    private boolean jinx(Player player, PrankBlock entry, BlocksConfig config) {
        JinxType type = jinxFor(entry, config);
        if (type == null) {
            return false;
        }
        int duration = entry.durationSeconds() != null
                ? Math.clamp(entry.durationSeconds(), config.jinxMinDurationSeconds(),
                        config.jinxMaxDurationSeconds())
                : ThreadLocalRandom.current().nextInt(config.jinxMinDurationSeconds(),
                        config.jinxMaxDurationSeconds() + 1);
        plugin.jinx().apply(player, type, duration, entry.amplifier(), config);
        return true;
    }

    private JinxType jinxFor(PrankBlock entry, BlocksConfig config) {
        if (entry.effect() != null) {
            JinxType type = JinxType.resolve(entry.effect());
            if (type != null) {
                return type;
            }
            plugin.getLogger().warning("Unknown jinx type '" + entry.effect()
                    + "' at " + entry.key() + ", using the configured list.");
        }
        List<JinxType> types = config.jinxTypes();
        if (types.isEmpty()) {
            return null;
        }
        return types.get(ThreadLocalRandom.current().nextInt(types.size()));
    }

    // ------------------------------------------------------------------
    // Swap: activity/vehicle/air guards + portal wind-up
    // ------------------------------------------------------------------

    private boolean swap(Player victim, BlocksConfig config) {
        if (!swapEligible(victim)) {
            return false;
        }
        Location origin = victim.getLocation();
        double radius = config.swapExcludeRadius();
        double radiusSquared = radius * radius;
        List<Player> candidates = new ArrayList<>();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(victim.getUniqueId())) {
                continue;
            }
            if (!other.getWorld().equals(victim.getWorld())) {
                continue;
            }
            if (isExcluded(other) || !swapEligible(other)) {
                continue;
            }
            if (other.getLocation().distanceSquared(origin) <= radiusSquared) {
                continue;
            }
            if (!isSafeLanding(other.getLocation())) {
                continue;
            }
            candidates.add(other);
        }

        if (candidates.isEmpty() || !isSafeLanding(origin)) {
            // Silent by design: a "no partner" action bar would spoil the prank.
            return false;
        }

        Player target = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        int windup = config.swapWindupTicks();
        if (windup <= 0) {
            return doSwap(victim, target);
        }

        playWindup(victim, windup);
        playWindup(target, windup);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!victim.isOnline() || !target.isOnline()) {
                return;
            }
            if (!swapEligible(victim) || !swapEligible(target)) {
                return;
            }
            doSwap(victim, target);
        }, windup);
        return true;
    }

    /**
     * Activity leases, vehicles and mid-air players are never swapped. The
     * ActivityService is registered by GuabCore; when it is absent (older core
     * jar) the battle-pit metadata fallback in {@link #isExcluded(Player)} still
     * applies.
     */
    private boolean swapEligible(Player player) {
        if (player.isDead() || player.getHealth() <= 0.0) {
            return false;
        }
        if (player.getVehicle() != null || !player.isOnGround()) {
            return false;
        }
        if (player.isInsideVehicle()) {
            return false;
        }
        return !inActivity(player);
    }

    private boolean inActivity(Player player) {
        ActivityService service = Bukkit.getServicesManager().load(ActivityService.class);
        if (service == null) {
            return false;
        }
        for (ActivityService.Activity activity : ActivityService.Activity.values()) {
            if (service.isActive(player.getUniqueId(), activity)) {
                return true;
            }
        }
        return false;
    }

    private void playWindup(Player player, int ticks) {
        int pulses = Math.max(1, ticks / 3);
        for (int pulse = 0; pulse < pulses; pulse++) {
            int elapsed = pulse * 3;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                Location center = player.getLocation();
                double radius = 0.9;
                for (double angle = 0.0; angle < Math.PI * 2.0; angle += Math.PI / 4.0) {
                    Location point = center.clone().add(
                            Math.cos(angle) * radius,
                            0.15 + elapsed * 0.02,
                            Math.sin(angle) * radius);
                    player.getWorld().spawnParticle(Particle.PORTAL, point, 2,
                            0.03, 0.03, 0.03, 0.01);
                }
                player.playSound(center, Sound.BLOCK_PORTAL_AMBIENT, SoundCategory.PLAYERS,
                        0.35f, 0.65f + elapsed * 0.06f);
            }, elapsed);
        }
    }

    private boolean doSwap(Player victim, Player target) {
        Location victimSpot = victim.getLocation().clone();
        Location targetSpot = target.getLocation().clone();
        if (!isSafeLanding(victimSpot) || !isSafeLanding(targetSpot)) {
            return false;
        }
        victim.teleport(targetSpot);
        victim.setFallDistance(0.0f);
        target.teleport(victimSpot);
        target.setFallDistance(0.0f);
        victim.playSound(victim.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT,
                SoundCategory.PLAYERS, 1.0f, 1.0f);
        target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT,
                SoundCategory.PLAYERS, 0.7f, 1.2f);
        return true;
    }

    /** Rejects targets standing in lava, fire, the void, or inside a block. */
    static boolean isSafeLanding(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        World world = location.getWorld();
        if (!Double.isFinite(location.getY())
                || location.getY() < world.getMinHeight() + 1.0
                || location.getY() >= world.getMaxHeight()) {
            return false;
        }
        Block feet = location.getBlock();
        Block below = feet.getRelative(BlockFace.DOWN);
        Block head = feet.getRelative(BlockFace.UP);
        if (feet.isLiquid() || head.isLiquid() || below.isLiquid()) {
            return false;
        }
        if (!below.getType().isSolid()) {
            return false;
        }
        if (feet.getType().isSolid() || head.getType().isSolid()) {
            return false;
        }
        return !hazard(below.getType()) && !hazard(feet.getType()) && !hazard(head.getType());
    }

    private static boolean hazard(Material type) {
        return switch (type) {
            case LAVA, MAGMA_BLOCK, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE,
                 CACTUS, SWEET_BERRY_BUSH, POWDER_SNOW -> true;
            default -> false;
        };
    }

    private boolean restore(String key) {
        PendingRestore pending = pendingRestores.remove(key);
        if (pending == null) {
            return false;
        }
        if (pending.task != null) {
            pending.task.cancel();
        }
        World world = Bukkit.getWorld(pending.world);
        if (world == null) {
            plugin.getLogger().warning("Could not restore fake block at " + key + ": world is not loaded.");
            return false;
        }
        Block block = world.getBlockAt(pending.x, pending.y, pending.z);
        if (block.getType() != Material.AIR) {
            plugin.getLogger().warning("Skipped restoring fake block at " + key
                    + ": the block was replaced by " + block.getType() + ".");
            return false;
        }
        block.setBlockData(pending.data, false);
        return true;
    }

    public record PendingRestoreInfo(String world, int x, int y, int z, String original) {
    }

    private static final class PendingRestore {

        private final String world;
        private final int x;
        private final int y;
        private final int z;
        private final BlockData data;
        private BukkitTask task;

        private PendingRestore(String world, int x, int y, int z, BlockData data) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.data = data;
        }
    }
}
