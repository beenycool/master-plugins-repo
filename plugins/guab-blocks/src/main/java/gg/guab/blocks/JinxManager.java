package gg.guab.blocks;

import io.papermc.paper.entity.PlayerPostEffects;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Applies the physical jinx twists and guarantees they are removed again.
 *
 * <p>Every modifier is transient and tracked in {@link JinxStore}; the restore
 * runs on the timer, death, quit and plugin disable. The one-shot post effect is
 * also tracked so disabling mid-flash cannot leave a player's screen inverted.</p>
 */
final class JinxManager {

    private static final NamespacedKey SCALE_MODIFIER = NamespacedKey.fromString("guabblocks:jinx_scale");
    private static final NamespacedKey FRICTION_MODIFIER = NamespacedKey.fromString("guabblocks:jinx_friction");
    private static final NamespacedKey STEP_MODIFIER = NamespacedKey.fromString("guabblocks:jinx_step_height");

    private final GuabBlocksPlugin plugin;
    private final JinxStore store = new JinxStore();
    private final Map<UUID, List<BukkitTask>> tasks = new HashMap<>();
    private final Map<UUID, PostEffectHandle> postEffects = new HashMap<>();
    private final Map<UUID, BukkitTask> flashTasks = new HashMap<>();
    private final Set<UUID> slownessApplied = new HashSet<>();
    private boolean postEffectsUnavailable;

    JinxManager(GuabBlocksPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Applies one jinx. Re-triggering replaces the previous twist instead of
     * stacking, so the restore bookkeeping always has exactly one owner.
     *
     * <p>The optional per-block amplifier from blocks.yml is only used by the
     * trip jinx (for its slowness); the other flavours are pure attribute twists
     * and ignore the value.</p>
     */
    void apply(Player player, JinxType type, int durationSeconds, Integer amplifier,
               BlocksConfig config) {
        if (player == null || type == null || !player.isOnline()) {
            return;
        }
        clear(player);

        int duration = type == JinxType.FROST
                ? Math.clamp(6, config.jinxMinDurationSeconds(), config.jinxMaxDurationSeconds())
                : durationSeconds;
        int ticks = Math.max(20, duration * 20);
        List<BukkitTask> playerTasks = new ArrayList<>();

        for (AttributeTwist twist : type.twists()) {
            Attribute attribute = resolve(twist.attribute());
            if (attribute == null) {
                plugin.getLogger().warning("Unknown jinx attribute '" + twist.attribute() + "'; skipping it.");
                continue;
            }
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance == null) {
                continue;
            }
            NamespacedKey modifierKey = modifierKey(twist.attribute());
            try {
                // Replacing by key keeps a second jinx from stacking scale/friction.
                instance.removeModifier(modifierKey);
                instance.addTransientModifier(new AttributeModifier(
                        modifierKey, twist.amount(), operation(twist.operation())));
                store.track(player.getUniqueId(), twist.attribute(), modifierKey.asString());
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Could not apply jinx attribute '" + twist.attribute()
                        + "' to " + player.getName() + ": " + exception.getMessage());
            }
        }

        if (type.slowness()) {
            int slownessAmplifier = amplifier != null
                    ? Math.clamp(amplifier, 0, 255)
                    : Math.clamp(config.jinxSlownessAmplifier(), 0, 255);
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks,
                    slownessAmplifier, false, false, true));
            slownessApplied.add(player.getUniqueId());
        }

        flash(player, config);
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING,
                SoundCategory.PLAYERS, 0.75f, type.pitch());

        playerTasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> clear(player),
                ticks));
        tasks.put(player.getUniqueId(), playerTasks);
    }

    private void flash(Player player, BlocksConfig config) {
        if (postEffectsUnavailable || config.jinxPostEffectTicks() <= 0) {
            return;
        }
        Key key;
        try {
            key = Key.key(config.jinxPostEffect());
        } catch (RuntimeException exception) {
            postEffectsUnavailable = true;
            plugin.getLogger().warning("Invalid jinx post effect key '" + config.jinxPostEffect()
                    + "': " + exception.getMessage());
            return;
        }

        try {
            PlayerPostEffects effects = player.postEffects();
            boolean alreadyPresent = effects.values().contains(key);
            if (!alreadyPresent && !effects.add(key)) {
                plugin.getLogger().warning("Jinx post effect '" + key.asString()
                        + "' was not accepted by the server; the attribute twist still applies.");
                return;
            }
            effects.update();
            if (!alreadyPresent) {
                postEffects.put(player.getUniqueId(), new PostEffectHandle(key));
            }
        } catch (Throwable throwable) {
            // Older servers or a disabled client feature: the attribute twist still works.
            postEffectsUnavailable = true;
            plugin.getLogger().warning("Jinx post effects are unavailable; continuing with attributes only ("
                    + throwable.getClass().getSimpleName() + ").");
            return;
        }

        BukkitTask previousFlash = flashTasks.remove(player.getUniqueId());
        if (previousFlash != null) {
            previousFlash.cancel();
        }
        BukkitTask flashTask = Bukkit.getScheduler().runTaskLater(plugin,
                () -> removeFlash(player, key), Math.max(1, config.jinxPostEffectTicks()));
        flashTasks.put(player.getUniqueId(), flashTask);
    }

    private void removeFlash(Player player, Key key) {
        flashTasks.remove(player.getUniqueId());
        PostEffectHandle handle = postEffects.get(player.getUniqueId());
        if (handle == null || !handle.key().equals(key)) {
            return;
        }
        postEffects.remove(player.getUniqueId());
        if (!player.isOnline()) {
            return;
        }
        try {
            PlayerPostEffects effects = player.postEffects();
            if (handle.added() && effects.remove(key)) {
                effects.update();
            }
        } catch (Throwable ignored) {
            // The player is leaving or post effects are unavailable; nothing to clean up.
        }
    }

    /** Removes every jinx modifier, task and flash owned by this player. */
    void clear(Player player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUniqueId();
        List<BukkitTask> playerTasks = tasks.remove(id);
        if (playerTasks != null) {
            for (BukkitTask task : playerTasks) {
                task.cancel();
            }
        }

        List<JinxStore.Tracked> tracked = store.take(id);
        if (player.isOnline() && !tracked.isEmpty()) {
            for (JinxStore.Tracked entry : tracked) {
                Attribute attribute = resolve(entry.attribute());
                if (attribute == null) {
                    continue;
                }
                AttributeInstance instance = player.getAttribute(attribute);
                if (instance == null) {
                    continue;
                }
                try {
                    instance.removeModifier(NamespacedKey.fromString(entry.modifierKey()));
                } catch (RuntimeException exception) {
                    plugin.getLogger().warning("Could not remove jinx modifier '"
                            + entry.modifierKey() + "' from " + player.getName() + ": "
                            + exception.getMessage());
                }
            }
        }

        boolean hadSlowness = slownessApplied.remove(id);
        if (player.isOnline() && hadSlowness && player.hasPotionEffect(PotionEffectType.SLOWNESS)) {
            // Only the trip jinx applies slowness; removing it early is nicer than
            // leaving a level-0 icon behind after an admin test.
            player.removePotionEffect(PotionEffectType.SLOWNESS);
        }

        BukkitTask flashTask = flashTasks.remove(id);
        if (flashTask != null) {
            flashTask.cancel();
        }
        PostEffectHandle handle = postEffects.remove(id);
        if (handle != null && handle.added() && player.isOnline()) {
            try {
                PlayerPostEffects effects = player.postEffects();
                if (effects.remove(handle.key())) {
                    effects.update();
                }
            } catch (Throwable ignored) {
                // Client is gone or the API is unavailable.
            }
        }
    }

    /** Called from onDisable; every online player gets their attributes back. */
    void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            clear(player);
        }
        for (UUID id : List.copyOf(tasks.keySet())) {
            List<BukkitTask> playerTasks = tasks.remove(id);
            if (playerTasks != null) {
                for (BukkitTask task : playerTasks) {
                    task.cancel();
                }
            }
        }
        for (BukkitTask task : flashTasks.values()) {
            task.cancel();
        }
        flashTasks.clear();
        postEffects.clear();
        store.clear();
    }

    JinxStore store() {
        return store;
    }

    static NamespacedKey modifierKey(String attribute) {
        String id = attribute == null ? "" : attribute.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_');
        return switch (id) {
            case "scale" -> SCALE_MODIFIER;
            case "friction_modifier", "friction" -> FRICTION_MODIFIER;
            case "step_height" -> STEP_MODIFIER;
            default -> NamespacedKey.fromString("guabblocks:jinx_" + id.replace(':', '_'));
        };
    }

    static Attribute resolve(String attribute) {
        if (attribute == null || attribute.isBlank()) {
            return null;
        }
        String id = attribute.trim().toLowerCase(Locale.ROOT);
        return switch (id) {
            case "scale" -> Attribute.SCALE;
            case "friction_modifier", "friction" -> Attribute.FRICTION_MODIFIER;
            case "step_height" -> Attribute.STEP_HEIGHT;
            default -> {
                try {
                    yield Registry.ATTRIBUTE.get(NamespacedKey.minecraft(id));
                } catch (RuntimeException exception) {
                    yield null;
                }
            }
        };
    }

    private static AttributeModifier.Operation operation(AttributeTwist.Operation operation) {
        return switch (operation) {
            case ADD_NUMBER -> AttributeModifier.Operation.ADD_NUMBER;
            case ADD_SCALAR -> AttributeModifier.Operation.ADD_SCALAR;
            case MULTIPLY_SCALAR_1 -> AttributeModifier.Operation.MULTIPLY_SCALAR_1;
        };
    }

    private record PostEffectHandle(Key key, boolean added) {
        private PostEffectHandle(Key key) {
            this(key, true);
        }
    }
}
