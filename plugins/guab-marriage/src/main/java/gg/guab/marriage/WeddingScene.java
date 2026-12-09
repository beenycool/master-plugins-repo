package gg.guab.marriage;

import gg.guab.core.PlayerPreferencesStore;
import io.papermc.paper.entity.LookAnchor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The ceremony itself. Everything is temporary: the crowd, the arch, the ring
 * display and the text displays are removed on finish or abort, and any orphaned
 * scene entities are cleaned up when the plugin starts.
 */
public final class WeddingScene {

    private static final int INTRO_TICKS = 80;
    private static final int FINALE_TICKS = 190;
    private static final int VOW_TIMEOUT_GRACE_TICKS = 10;
    private static final int MAX_SCENE_DISTANCE = 32;
    private static final Villager.Profession[] PROFESSIONS = {
            Villager.Profession.ARMORER,
            Villager.Profession.BUTCHER,
            Villager.Profession.CARTOGRAPHER,
            Villager.Profession.CLERIC,
            Villager.Profession.FARMER,
            Villager.Profession.FISHERMAN,
            Villager.Profession.FLETCHER,
            Villager.Profession.LEATHERWORKER,
            Villager.Profession.LIBRARIAN,
            Villager.Profession.MASON,
            Villager.Profession.NITWIT,
            Villager.Profession.SHEPHERD,
            Villager.Profession.TOOLSMITH,
            Villager.Profession.WEAPONSMITH
    };
    private static final Villager.Type[] TYPES = {
            Villager.Type.DESERT,
            Villager.Type.JUNGLE,
            Villager.Type.PLAINS,
            Villager.Type.SAVANNA,
            Villager.Type.SNOW,
            Villager.Type.SWAMP,
            Villager.Type.TAIGA
    };

    private final GuabMarriagePlugin plugin;
    private final NamespacedKey sceneKey;
    private final NamespacedKey frozenKey;
    private final NamespacedKey walkKey;
    private final NamespacedKey flyKey;
    private final Random random = new Random();
    private final Map<UUID, Scene> byPlayer = new HashMap<>();
    private final Map<String, Scene> byCouple = new HashMap<>();

    public WeddingScene(GuabMarriagePlugin plugin) {
        this.plugin = plugin;
        this.sceneKey = new NamespacedKey(plugin, "wedding_scene");
        this.frozenKey = new NamespacedKey(plugin, "wedding_frozen");
        this.walkKey = new NamespacedKey(plugin, "wedding_walk");
        this.flyKey = new NamespacedKey(plugin, "wedding_fly");
    }

    public boolean isActive(Player player) {
        return player != null && byPlayer.containsKey(player.getUniqueId());
    }

    public boolean isActive(UUID player) {
        return player != null && byPlayer.containsKey(player);
    }

    public boolean isGuest(Entity entity) {
        return entity instanceof Villager
                && entity.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE);
    }

    /** The temporary mannequin used by the solo preview, not a real player. */
    public boolean isPreview(Entity entity) {
        return entity instanceof Mannequin
                && entity.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE);
    }

    /**
     * Couple plus nearby guests. Fireworks and other scene effects should never
     * hurt the audience, so the damage handler uses this rather than isActive.
     */
    public boolean protects(Player player) {
        if (player == null) {
            return false;
        }
        if (byPlayer.containsKey(player.getUniqueId())) {
            return true;
        }
        for (Scene scene : new HashSet<>(byPlayer.values())) {
            if (scene.isNearby(player)) {
                return true;
            }
        }
        return false;
    }

    public void submitVow(Player player, String vow) {
        Scene scene = byPlayer.get(player.getUniqueId());
        if (scene == null) {
            return;
        }
        scene.submitVow(player, vow);
    }

    public void abort(Player player) {
        if (player != null) {
            abort(player.getUniqueId(), true);
        }
    }

    public void abort(UUID player) {
        abort(player, true);
    }

    public void abort(UUID player, boolean announce) {
        if (player == null) {
            return;
        }
        Scene scene = byPlayer.get(player);
        if (scene != null) {
            scene.announceOnFinish = announce;
            scene.finish(true);
        }
    }

    public void shutdown() {
        Set<Scene> unique = new HashSet<>(byPlayer.values());
        for (Scene scene : unique) {
            scene.announceOnFinish = false;
            scene.finish(true);
        }
        byPlayer.clear();
        byCouple.clear();
    }

    /** Remove any scene entities left behind by a crash before the plugin starts. */
    public void cleanupOrphans() {
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                if (villager.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE)) {
                    villager.remove();
                    removed++;
                }
            }
            for (BlockDisplay display : world.getEntitiesByClass(BlockDisplay.class)) {
                if (display.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE)) {
                    display.remove();
                    removed++;
                }
            }
            for (ItemDisplay display : world.getEntitiesByClass(ItemDisplay.class)) {
                if (display.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE)) {
                    display.remove();
                    removed++;
                }
            }
            for (TextDisplay display : world.getEntitiesByClass(TextDisplay.class)) {
                if (display.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE)) {
                    display.remove();
                    removed++;
                }
            }
            for (Mannequin mannequin : world.getEntitiesByClass(Mannequin.class)) {
                if (mannequin.getPersistentDataContainer().has(sceneKey, PersistentDataType.BYTE)) {
                    mannequin.remove();
                    removed++;
                }
            }
        }
        if (removed > 0) {
            plugin.getLogger().info("Cleaned up " + removed + " orphaned wedding scene entities.");
        }
    }

    /** Restore a frozen player after a crash or a relog. */
    public void restoreFrozen(Player player) {
        unfreeze(player);
    }

    /**
     * Start the ceremony. Returns false when the scene is disabled or the couple
     * cannot be staged safely, in which case the caller falls back to the old
     * instant celebration.
     */
    public boolean start(MarriageRecord record, UUID proposerId) {
        MarriageConfig.SceneSettings settings = plugin.config().scene();
        if (!settings.enabled()) {
            return false;
        }
        if (record == null || proposerId == null) {
            return false;
        }
        Player proposer = Bukkit.getPlayer(proposerId);
        Player partner = Bukkit.getPlayer(record.other(proposerId));
        if (proposer == null || partner == null || proposer.equals(partner)
                || !proposer.isOnline() || !partner.isOnline()
                || proposer.isDead() || partner.isDead()
                || proposer.getGameMode() == GameMode.SPECTATOR
                || partner.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        if (byPlayer.containsKey(proposer.getUniqueId())
                || byPlayer.containsKey(partner.getUniqueId())
                || byCouple.containsKey(record.key())) {
            return false;
        }

        Scene scene;
        try {
            scene = new Scene(record, proposer, partner, settings);
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not stage the wedding of "
                    + proposer.getName() + " and " + partner.getName() + ": "
                    + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            return false;
        }
        byPlayer.put(proposer.getUniqueId(), scene);
        byPlayer.put(partner.getUniqueId(), scene);
        byCouple.put(record.key(), scene);
        try {
            scene.start();
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Wedding scene for " + proposer.getName() + " and "
                    + partner.getName() + " failed to start: "
                    + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            scene.finish(true);
            return false;
        }
        return true;
    }

    /**
     * Play the ceremony for one player with a mannequin stand-in. This is an
     * admin preview only: it creates no marriage record and charges no points.
     */
    public boolean startPreview(Player proposer, String partnerName) {
        MarriageConfig.SceneSettings settings = plugin.config().scene();
        if (!settings.enabled() || proposer == null || !proposer.isOnline()
                || proposer.isDead() || proposer.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        if (byPlayer.containsKey(proposer.getUniqueId())) {
            return false;
        }
        String name = partnerName == null || partnerName.isBlank()
                ? "Test Partner" : partnerName.trim();
        if (name.length() > 32) {
            name = name.substring(0, 32);
        }

        PreviewPartner preview;
        try {
            preview = PreviewPartner.create(sceneKey, previewSpot(proposer), name);
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not spawn the wedding preview partner: "
                    + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            return false;
        }

        MarriageRecord record = new MarriageRecord(proposer.getUniqueId(),
                preview.player().getUniqueId(), proposer.getName(), name,
                System.currentTimeMillis(), false, null);
        Scene scene;
        try {
            scene = new Scene(record, proposer, preview.player(), settings, preview);
        } catch (RuntimeException exception) {
            preview.remove();
            plugin.getLogger().warning("Could not stage the wedding preview for "
                    + proposer.getName() + ": "
                    + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            return false;
        }
        byPlayer.put(proposer.getUniqueId(), scene);
        byPlayer.put(preview.player().getUniqueId(), scene);
        byCouple.put(record.key(), scene);
        try {
            scene.start();
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Wedding preview for " + proposer.getName()
                    + " failed to start: " + exception.getClass().getSimpleName() + ": "
                    + exception.getMessage());
            scene.finish(true);
            return false;
        }
        MarriageMessages.info(proposer, "Preview ceremony started with " + name
                + ". This is not a real marriage.");
        return true;
    }

    private Location previewSpot(Player proposer) {
        Location base = proposer.getLocation().clone();
        Vector forward = base.getDirection().setY(0.0);
        if (forward.lengthSquared() < 0.0001) {
            forward = new Vector(0, 0, 1);
        }
        forward.normalize();
        Vector right = forward.clone().crossProduct(new Vector(0, 1, 0)).normalize();
        for (Vector offset : List.of(
                forward.clone().multiply(1.8),
                right.clone().multiply(1.8),
                right.clone().multiply(-1.8),
                forward.clone().multiply(-1.8))) {
            Location candidate = base.clone().add(offset);
            if (safeStand(candidate)) {
                return candidate;
            }
        }
        return base.clone().add(forward.multiply(1.8));
    }

    private enum Stage {
        INTRO, VOWS, FINALE
    }

    private final class Scene {

        private final MarriageRecord record;
        private final Player proposer;
        private final Player partner;
        private final PreviewPartner previewPartner;
        private final boolean preview;
        private final Location proposerOrigin;
        private final Location partnerOrigin;
        private final Location center;
        private final float baseYaw;
        private final boolean venueMode;
        private final Location officiantSpot;
        private final List<Entity> props = new ArrayList<>();
        private final List<Villager> crowd = new ArrayList<>();
        private final Map<UUID, String> vows = new HashMap<>();
        private final Set<UUID> chosen = new HashSet<>();
        private final Map<UUID, Long> originalTime = new HashMap<>();
        private final Map<UUID, Boolean> originalTimeRelative = new HashMap<>();
        private final Map<UUID, WeatherType> originalWeather = new HashMap<>();
        private Stage stage = Stage.INTRO;
        private int stageTick;
        private int vowWaitTicks;
        private boolean waitingForVows;
        private boolean announced;
        private boolean announceOnFinish = true;
        private boolean finished;
        private BukkitTask task;
        private BukkitTask cheerTask;
        private ItemDisplay ringDisplay;
        private TextDisplay nameDisplay;
        private Villager officiant;
        private int particleTick;

        private Scene(MarriageRecord record, Player proposer, Player partner,
                      MarriageConfig.SceneSettings settings) {
            this(record, proposer, partner, settings, null);
        }

        private Scene(MarriageRecord record, Player proposer, Player partner,
                      MarriageConfig.SceneSettings settings, PreviewPartner previewPartner) {
            this.record = record;
            this.proposer = proposer;
            this.partner = partner;
            this.previewPartner = previewPartner;
            this.preview = previewPartner != null;
            this.proposerOrigin = proposer.getLocation().clone();
            this.partnerOrigin = partner.getLocation().clone();

            MarriageConfig.Venue venue = settings.venue();
            if (venue.usable()) {
                World world = Bukkit.getWorld(venue.world());
                if (world != null) {
                    Location base = new Location(world, venue.x(), venue.y(), venue.z(),
                            venue.yaw(), venue.pitch());
                    Vector forward = base.getDirection().setY(0.0);
                    if (forward.lengthSquared() < 0.0001) {
                        forward = new Vector(0, 0, 1);
                    }
                    forward.normalize();
                    Vector right = forward.clone().crossProduct(new Vector(0, 1, 0)).normalize();
                    double half = venue.partnerOffset() / 2.0;
                    Location left = base.clone().add(right.clone().multiply(-half));
                    Location rightSpot = base.clone().add(right.clone().multiply(half));
                    left.setYaw(base.getYaw());
                    rightSpot.setYaw(base.getYaw());
                    left.setPitch(0.0f);
                    rightSpot.setPitch(0.0f);
                    if (safeStand(left) && safeStand(rightSpot)) {
                        boolean movedFirst = proposer.teleport(left);
                        boolean movedSecond = partner.teleport(rightSpot);
                        if (movedFirst && movedSecond) {
                            this.venueMode = true;
                            this.center = base.clone();
                            this.baseYaw = base.getYaw();
                            this.officiantSpot = center.clone()
                                    .add(forward.clone().multiply(2.6));
                            this.officiantSpot.setYaw(wrapYaw(baseYaw + 180.0f));
                            this.officiantSpot.setPitch(0.0f);
                            return;
                        }
                        if (movedFirst) {
                            proposer.teleport(proposerOrigin);
                        }
                        if (movedSecond) {
                            partner.teleport(partnerOrigin);
                        }
                    }
                }
                plugin.getLogger().warning("Wedding venue is unavailable or unsafe; falling back to the proposal spot.");
            }

            if (!proposer.getWorld().equals(partner.getWorld())
                    || proposer.getLocation().distanceSquared(partner.getLocation())
                    > 12.0 * 12.0) {
                throw new IllegalStateException("couple is too far apart");
            }
            this.venueMode = false;
            this.center = proposer.getLocation().clone().add(partner.getLocation()).multiply(0.5);
            this.baseYaw = proposer.getLocation().getYaw();
            this.officiantSpot = null;
            faceEachOther(proposer, partner);
        }

        private void start() {
            proposer.unsetFixedPose();
            partner.unsetFixedPose();
            freeze(proposer);
            freeze(partner);
            applyAtmosphere(proposer);
            applyAtmosphere(partner);
            spawnOfficiant();
            spawnCrowd();
            spawnDecor();
            spawnDisplays();
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }

        private void tick() {
            if (finished) {
                return;
            }
            if (!valid()) {
                finish(true);
                return;
            }
            particleTick++;
            if (particleTick % 2 == 0) {
                ambientParticles();
            }
            if (ringDisplay != null && ringDisplay.isValid()) {
                ringDisplay.setRotation((ringDisplay.getLocation().getYaw() + 7.0f) % 360.0f, 0.0f);
            }
            stageTick++;
            switch (stage) {
                case INTRO -> {
                    if (stageTick == 1) {
                        intro();
                    } else if (stageTick == 30) {
                        officiantLine("Dearly beloved, we are gathered here tonight to witness something "
                                + "the pub will talk about for weeks.");
                    } else if (stageTick == 55) {
                        officiantLine("If anyone knows a reason these two should not be married, "
                                + "now is the time. The crowd has opinions.");
                        crowdShakeHeads();
                    } else if (stageTick >= INTRO_TICKS) {
                        openVowDialogs();
                    }
                }
                case VOWS -> {
                    if (waitingForVows) {
                        vowWaitTicks++;
                        if (chosen.size() >= 2
                                || vowWaitTicks >= (plugin.config().scene().vowTimeoutSeconds() * 20)
                                + VOW_TIMEOUT_GRACE_TICKS) {
                            beginFinale();
                        }
                    }
                }
                case FINALE -> finaleTick();
            }
        }

        private void intro() {
            showTitle(proposer, proposer.getName() + " & " + partner.getName(),
                    "The pub falls silent.");
            showTitle(partner, partner.getName() + " & " + proposer.getName(),
                    "The pub falls silent.");
            MarriageSounds.weddingBell(proposer);
            MarriageSounds.weddingBell(partner);
            hearts(proposer);
            hearts(partner);
            lookAt(proposer, partner.getEyeLocation());
            lookAt(partner, proposer.getEyeLocation());
            officiantLine("Dearly beloved, we are gathered here tonight.");
        }

        private void openVowDialogs() {
            stage = Stage.VOWS;
            stageTick = 0;
            waitingForVows = true;
            vowWaitTicks = 0;
            List<String> options = plugin.config().scene().vows();
            WeddingVowDialog.open(plugin, proposer, partner.getName(), options,
                    vow -> submitVow(proposer, vow),
                    plugin.config().scene().vowTimeoutSeconds());
            WeddingVowDialog.open(plugin, partner, proposer.getName(), options,
                    vow -> submitVow(partner, vow),
                    plugin.config().scene().vowTimeoutSeconds());
            MarriageMessages.info(proposer, "Pick your vow in the dialog. The ceremony is waiting.");
            MarriageMessages.info(partner, "Pick your vow in the dialog. The ceremony is waiting.");
        }

        private void submitVow(Player player, String vow) {
            if (finished || stage != Stage.VOWS || !waitingForVows) {
                MarriageMessages.info(player, "The officiant has already moved on. Your vow arrived too late.");
                return;
            }
            if (vow == null || vow.isBlank()) {
                return;
            }
            chosen.add(player.getUniqueId());
            vows.put(player.getUniqueId(), vow.trim());
            Player other = player.getUniqueId().equals(proposer.getUniqueId()) ? partner : proposer;
            MarriageMessages.info(player, "Vow saved. Waiting for " + other.getName() + ".");
            if (chosen.size() >= 2) {
                beginFinale();
            }
        }

        private void beginFinale() {
            if (stage == Stage.FINALE) {
                return;
            }
            for (Player player : List.of(proposer, partner)) {
                if (!chosen.contains(player.getUniqueId())) {
                    vows.put(player.getUniqueId(), plugin.config().scene().defaultVow());
                }
                player.closeDialog();
            }
            waitingForVows = false;
            stage = Stage.FINALE;
            stageTick = 0;
        }

        private void finaleTick() {
            if (stageTick == 1) {
                readVows();
                MarriageSounds.play(proposer, Sound.BLOCK_NOTE_BLOCK_CHIME,
                        SoundCategory.PLAYERS, 0.8f, 1.2f);
                MarriageSounds.play(partner, Sound.BLOCK_NOTE_BLOCK_CHIME,
                        SoundCategory.PLAYERS, 0.8f, 1.2f);
            } else if (stageTick == 25) {
                ringExchange();
            } else if (stageTick == 55) {
                kiss();
            } else if (stageTick == 85) {
                pronounce();
            } else if (stageTick == 140) {
                crowdJumpAll();
                petals();
            } else if (stageTick >= FINALE_TICKS) {
                finish(false);
            }
        }

        private void readVows() {
            officiantLine(proposer.getName() + ": \"" + vowFor(proposer) + "\"");
            officiantLine(partner.getName() + ": \"" + vowFor(partner) + "\"");
            if (ringDisplay != null && ringDisplay.isValid()) {
                ringDisplay.setTransformation(new Transformation(
                        new Vector3f(), new AxisAngle4f(),
                        new Vector3f(1.1f, 1.1f, 1.1f), new AxisAngle4f()));
            }
        }

        private String vowFor(Player player) {
            return vows.getOrDefault(player.getUniqueId(), plugin.config().scene().defaultVow());
        }

        private void ringExchange() {
            proposer.swingMainHand();
            partner.swingMainHand();
            hearts(proposer);
            hearts(partner);
            MarriageSounds.weddingBell(proposer);
            MarriageSounds.weddingBell(partner);
            MarriageMessages.info(proposer, "You exchange rings with " + partner.getName() + ".");
            MarriageMessages.info(partner, "You exchange rings with " + proposer.getName() + ".");
        }

        private void kiss() {
            hearts(proposer);
            hearts(partner);
            Location middle = proposer.getEyeLocation().clone().add(partner.getEyeLocation()).multiply(0.5);
            burst(Particle.HEART, middle, 18, 0.35);
            MarriageSounds.weddingBell(proposer);
            MarriageSounds.weddingBell(partner);
            MarriageSounds.play(partner, Sound.BLOCK_NOTE_BLOCK_CHIME,
                    SoundCategory.PLAYERS, 0.9f, 1.6f);
            officiantLine("You may kiss. The crowd has been waiting.");
            crowdCheer();
            cheerWave();
        }

        private void pronounce() {
            if (nameDisplay != null && nameDisplay.isValid()) {
                nameDisplay.text(Component.text("JUST MARRIED", NamedTextColor.GOLD));
            }
            showTitle(proposer, "JUST MARRIED", "The pub expects a round.");
            showTitle(partner, "JUST MARRIED", "The pub expects a round.");
            officiantLine("By the power vested in this establishment and a modest amount of points, "
                    + "I pronounce you married.");
            crowdJumpAll();
            if (plugin.config().scene().fireworks()) {
                fireworks();
            }
            if (!announced) {
                announced = true;
                if (!preview) {
                    plugin.service().finishWedding(record);
                }
            }
        }

        private void finish(boolean interrupted) {
            if (finished) {
                return;
            }
            finished = true;
            if (task != null) {
                task.cancel();
                task = null;
            }
            if (cheerTask != null) {
                cheerTask.cancel();
                cheerTask = null;
            }
            for (Player player : List.of(proposer, partner)) {
                if (player.isOnline()) {
                    player.closeDialog();
                }
            }
            if (!preview && !announced && announceOnFinish
                    && plugin.store().find(record.first(), record.second()) != null) {
                announced = true;
                plugin.service().finishWedding(record);
            }
            for (Entity prop : props) {
                if (prop != null && prop.isValid()) {
                    prop.remove();
                }
            }
            props.clear();
            for (Villager guest : crowd) {
                if (guest != null && guest.isValid()) {
                    guest.getWorld().spawnParticle(Particle.CLOUD, guest.getLocation().add(0, 1, 0),
                            6, 0.25, 0.35, 0.25, 0.02);
                    guest.remove();
                }
            }
            crowd.clear();
            if (officiant != null && officiant.isValid()) {
                officiant.getWorld().spawnParticle(Particle.CLOUD,
                        officiant.getLocation().add(0, 1, 0), 6, 0.25, 0.35, 0.25, 0.02);
                officiant.remove();
            }
            officiant = null;
            restoreAtmosphere(proposer);
            restoreAtmosphere(partner);
            proposer.unsetFixedPose();
            partner.unsetFixedPose();
            unfreeze(proposer);
            unfreeze(partner);
            if (previewPartner != null) {
                previewPartner.remove();
            }
            if (interrupted && announceOnFinish) {
                if (proposer.isOnline()) {
                    MarriageMessages.info(proposer, preview
                            ? "Preview ended."
                            : "The ceremony was cut short, but the marriage stands.");
                }
                if (!preview && partner.isOnline()) {
                    MarriageMessages.info(partner, "The ceremony was cut short, but the marriage stands.");
                }
            }
            if (venueMode && plugin.config().scene().returnAfter()) {
                if (proposer.isOnline()) {
                    proposer.teleport(proposerOrigin);
                    proposer.setFallDistance(0.0f);
                }
                if (!preview && partner.isOnline()) {
                    partner.teleport(partnerOrigin);
                    partner.setFallDistance(0.0f);
                }
            }
            byPlayer.remove(proposer.getUniqueId());
            byPlayer.remove(partner.getUniqueId());
            byCouple.remove(record.key());
        }

        private boolean isNearby(Player player) {
            if (center.getWorld() == null || !center.getWorld().equals(player.getWorld())) {
                return false;
            }
            int radius = plugin.config().scene().announceRadius();
            return player.getLocation().distanceSquared(center) <= radius * radius;
        }

        private boolean valid() {
            if (!proposer.isOnline() || !partner.isOnline()
                    || proposer.isDead() || partner.isDead()) {
                return false;
            }
            if (proposer.getWorld() != center.getWorld()
                    || partner.getWorld() != center.getWorld()) {
                return false;
            }
            if (proposer.getLocation().distanceSquared(center)
                    > MAX_SCENE_DISTANCE * MAX_SCENE_DISTANCE
                    || partner.getLocation().distanceSquared(center)
                    > MAX_SCENE_DISTANCE * MAX_SCENE_DISTANCE) {
                return false;
            }
            return preview || plugin.store().find(record.first(), record.second()) != null;
        }

        // ------------------------------------------------------------- staging

        private void spawnCrowd() {
            MarriageConfig.CrowdSettings settings = plugin.config().scene().crowd();
            if (!settings.enabled() || settings.count() <= 0) {
                return;
            }
            if (venueMode) {
                Vector forward = direction(baseYaw);
                Vector right = forward.clone().crossProduct(new Vector(0, 1, 0)).normalize();
                int columns = Math.min(5, Math.max(1, (int) Math.ceil(Math.sqrt(settings.count()))));
                int spawned = 0;
                for (int row = 0; row < 8 && spawned < settings.count(); row++) {
                    for (int column = 0; column < columns && spawned < settings.count(); column++) {
                        double offset = (column - (columns - 1) / 2.0) * 1.5;
                        Location spot = center.clone()
                                .add(forward.clone().multiply(3.6 + row * 1.65))
                                .add(right.clone().multiply(offset));
                        spot.setYaw(wrapYaw(baseYaw + 180.0f));
                        if (!safeStand(spot)) {
                            continue;
                        }
                        spawnGuest(spot);
                        spawned++;
                    }
                }
            } else {
                int count = settings.count();
                for (int index = 0; index < count; index++) {
                    double angle = (Math.PI * 2.0 * index) / count;
                    Location spot = center.clone().add(
                            Math.cos(angle) * settings.radius(), 0.0,
                            Math.sin(angle) * settings.radius());
                    if (spot.distanceSquared(proposer.getLocation()) < 2.25
                            || spot.distanceSquared(partner.getLocation()) < 2.25
                            || (officiant != null
                            && spot.distanceSquared(officiant.getLocation()) < 2.25)) {
                        continue;
                    }
                    if (!safeStand(spot)) {
                        continue;
                    }
                    spot.setYaw(yawToward(spot, center));
                    spawnGuest(spot);
                }
            }
        }

        private void spawnGuest(Location spot) {
            MarriageConfig.CrowdSettings settings = plugin.config().scene().crowd();
            Location location = spot.getBlock().getLocation().add(0.5, 0.0, 0.5);
            location.setYaw(spot.getYaw());
            location.setPitch(0.0f);
            Villager guest = location.getWorld().spawn(location, Villager.class, villager -> {
                villager.setAI(false);
                villager.setSilent(true);
                villager.setInvulnerable(true);
                villager.setPersistent(false);
                villager.setRemoveWhenFarAway(false);
                villager.setCollidable(false);
                villager.setCanPickupItems(false);
                villager.setGravity(true);
                villager.setProfession(randomProfession());
                villager.setVillagerType(randomType());
                villager.setVillagerLevel(1 + random.nextInt(3));
                if (random.nextDouble() < settings.babyChance()) {
                    villager.setBaby();
                }
                villager.setRotation(spot.getYaw(), 0.0f);
                villager.getPersistentDataContainer().set(sceneKey, PersistentDataType.BYTE, (byte) 1);
            });
            guest.lookAt(center.getX(), center.getY() + 1.4, center.getZ(), LookAnchor.EYES);
            crowd.add(guest);
            burst(Particle.CLOUD, guest.getLocation().add(0, 0.8, 0), 5, 0.3);
        }

        private void spawnOfficiant() {
            Location spot;
            if (venueMode && officiantSpot != null) {
                spot = officiantSpot;
            } else {
                Vector right = direction(baseYaw).crossProduct(new Vector(0, 1, 0)).normalize();
                spot = center.clone().add(right.clone().multiply(2.6));
                spot.setYaw(yawToward(spot, center));
            }
            if (!safeStand(spot)) {
                return;
            }
            Location location = spot.getBlock().getLocation().add(0.5, 0.0, 0.5);
            location.setYaw(spot.getYaw());
            location.setPitch(0.0f);
            Villager officiant = location.getWorld().spawn(location, Villager.class, villager -> {
                villager.setAI(false);
                villager.setSilent(true);
                villager.setInvulnerable(true);
                villager.setPersistent(false);
                villager.setRemoveWhenFarAway(false);
                villager.setCollidable(false);
                villager.setCanPickupItems(false);
                villager.setProfession(Villager.Profession.CLERIC);
                villager.setVillagerType(Villager.Type.PLAINS);
                villager.setVillagerLevel(3);
                villager.customName(Component.text("The Officiant", NamedTextColor.GOLD));
                villager.setCustomNameVisible(true);
                villager.setRotation(spot.getYaw(), 0.0f);
                villager.getPersistentDataContainer().set(sceneKey, PersistentDataType.BYTE, (byte) 1);
            });
            officiant.lookAt(center.getX(), center.getY() + 1.4, center.getZ(), LookAnchor.EYES);
            this.officiant = officiant;
        }

        private void spawnDecor() {
            if (!venueMode) {
                return;
            }
            Vector forward = direction(baseYaw);
            Vector right = forward.clone().crossProduct(new Vector(0, 1, 0)).normalize();
            Location back = center.clone().subtract(forward.clone().multiply(1.4));
            double half = 1.8;
            for (int side = -1; side <= 1; side += 2) {
                for (int y = 0; y <= 2; y++) {
                    Location spot = back.clone()
                            .add(right.clone().multiply(side * half));
                    spawnBlock(spot.getBlock().getLocation(), Material.QUARTZ_BLOCK);
                }
                spawnBlock(back.clone().add(right.clone().multiply(side * half))
                        .add(0, 3, 0).getBlock().getLocation(), Material.QUARTZ_SLAB);
            }
            for (int offset = -2; offset <= 2; offset++) {
                Location spot = back.clone().add(right.clone().multiply(offset * 0.75))
                        .add(0, 3, 0);
                spawnBlock(spot.getBlock().getLocation(), Material.QUARTZ_BLOCK);
            }
            spawnBlock(back.clone().add(0, 3, 0).add(right.clone().multiply(-2.25))
                    .getBlock().getLocation(), Material.LANTERN);
            spawnBlock(back.clone().add(0, 3, 0).add(right.clone().multiply(2.25))
                    .getBlock().getLocation(), Material.LANTERN);
            spawnBlock(back.clone().add(0, 3, 0).getBlock().getLocation(), Material.LANTERN);
            spawnBlock(back.clone().add(right.clone().multiply(-half)).getBlock().getLocation(),
                    Material.POTTED_POPPY);
            spawnBlock(back.clone().add(right.clone().multiply(half)).getBlock().getLocation(),
                    Material.POTTED_POPPY);

            for (int step = -1; step <= 4; step++) {
                for (int side = -1; side <= 1; side += 2) {
                    Location spot = center.clone().add(forward.clone().multiply(step))
                            .add(right.clone().multiply(side * 0.45));
                    spawnBlock(spot.getBlock().getLocation(), Material.RED_CARPET);
                }
            }
            if (officiantSpot != null) {
                Location lectern = officiantSpot.clone().subtract(forward.clone().multiply(0.7));
                spawnBlock(lectern.getBlock().getLocation(), Material.LECTERN);
            }
        }

        private void spawnBlock(Location blockLocation, Material material) {
            if (!material.isBlock()) {
                return;
            }
            Location location = blockLocation.clone().add(0.5, 0.5, 0.5);
            BlockData data = material.createBlockData();
            BlockDisplay display = location.getWorld().spawn(location, BlockDisplay.class, entity -> {
                entity.setBlock(data);
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setGravity(false);
                entity.setSilent(true);
                entity.setBillboard(Display.Billboard.FIXED);
                entity.setBrightness(new Display.Brightness(15, 15));
                entity.setViewRange(64.0f);
                entity.setTransformation(new Transformation(
                        new Vector3f(), new AxisAngle4f(),
                        new Vector3f(1.0f, 1.0f, 1.0f), new AxisAngle4f()));
                entity.getPersistentDataContainer().set(sceneKey, PersistentDataType.BYTE, (byte) 1);
            });
            props.add(display);
        }

        private void spawnDisplays() {
            double y = 3.2;
            while (y > 2.0 && !center.clone().add(0, y, 0).getBlock().isPassable()) {
                y -= 0.4;
            }
            Location nameLocation = center.clone().add(0, y, 0);
            nameDisplay = nameLocation.getWorld().spawn(nameLocation, TextDisplay.class, display -> {
                display.text(Component.text(proposer.getName() + " & " + partner.getName(),
                        NamedTextColor.GOLD));
                display.setBillboard(Display.Billboard.CENTER);
                display.setShadowed(true);
                display.setSeeThrough(false);
                display.setDefaultBackground(false);
                display.setPersistent(false);
                display.setInvulnerable(true);
                display.setGravity(false);
                display.setSilent(true);
                display.setBrightness(new Display.Brightness(15, 15));
                display.setViewRange(64.0f);
                display.getPersistentDataContainer().set(sceneKey, PersistentDataType.BYTE, (byte) 1);
            });
            props.add(nameDisplay);

            ItemStack ring = plugin.service().createRing(partner.getName());
            Location ringLocation = center.clone().add(0, 1.6, 0);
            ringDisplay = ringLocation.getWorld().spawn(ringLocation, ItemDisplay.class, display -> {
                display.setItemStack(ring);
                display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                display.setBillboard(Display.Billboard.FIXED);
                display.setPersistent(false);
                display.setInvulnerable(true);
                display.setGravity(false);
                display.setSilent(true);
                display.setBrightness(new Display.Brightness(15, 15));
                display.setViewRange(64.0f);
                display.setTransformation(new Transformation(
                        new Vector3f(), new AxisAngle4f(),
                        new Vector3f(0.8f, 0.8f, 0.8f), new AxisAngle4f()));
                display.getPersistentDataContainer().set(sceneKey, PersistentDataType.BYTE, (byte) 1);
            });
            props.add(ringDisplay);
        }

        // ------------------------------------------------------------- effects

        private void ambientParticles() {
            if (center.getWorld() == null) {
                return;
            }
            center.getWorld().spawnParticle(Particle.CHERRY_LEAVES,
                    center.clone().add(0, 3.6, 0), 4, 2.6, 0.5, 2.6, 0.0);
            if (ringDisplay != null && ringDisplay.isValid()) {
                ringDisplay.getWorld().spawnParticle(Particle.END_ROD,
                        ringDisplay.getLocation(), 3, 0.25, 0.35, 0.25, 0.01);
            }
            if (particleTick % 20 == 0) {
                hearts(proposer);
                hearts(partner);
            }
            if (stage == Stage.FINALE && stageTick > 85 && particleTick % 6 == 0) {
                petals();
            }
        }

        private void petals() {
            center.getWorld().spawnParticle(Particle.CHERRY_LEAVES,
                    center.clone().add(0, 4.0, 0), 12, 3.5, 0.8, 3.5, 0.0);
        }

        private void hearts(Player player) {
            player.getWorld().spawnParticle(Particle.HEART,
                    player.getLocation().add(0, 1.3, 0), 10, 0.45, 0.4, 0.45, 0.0);
        }

        private void burst(Particle particle, Location location, int count, double spread) {
            location.getWorld().spawnParticle(particle, location, count,
                    spread, spread, spread, 0.0);
        }

        private void fireworks() {
            for (int index = 0; index < 4; index++) {
                int fireworkIndex = index;
                double angle = (Math.PI * 2.0 * index) / 4.0;
                Location location = center.clone().add(Math.cos(angle) * 3.0, 3.0,
                        Math.sin(angle) * 3.0);
                Firework firework = location.getWorld().spawn(location, Firework.class, entity -> {
                    FireworkMeta meta = entity.getFireworkMeta();
                    meta.addEffect(FireworkEffect.builder()
                            .with(fireworkIndex % 2 == 0 ? FireworkEffect.Type.BALL_LARGE
                                    : FireworkEffect.Type.STAR)
                            .withColor(fireworkIndex % 2 == 0 ? Color.fromRGB(255, 190, 230)
                                    : Color.fromRGB(255, 215, 0))
                            .withFade(Color.WHITE)
                            .trail(true)
                            .build());
                    meta.setPower(1);
                    entity.setFireworkMeta(meta);
                });
                firework.setShotAtAngle(false);
            }
        }

        private void crowdCheer() {
            for (int index = 0; index < Math.min(5, crowd.size()); index++) {
                Villager guest = crowd.get(index);
                if (guest != null && guest.isValid()) {
                    guest.getWorld().playSound(guest.getLocation(), Sound.ENTITY_VILLAGER_YES,
                            SoundCategory.NEUTRAL, 0.7f, 0.9f + random.nextFloat() * 0.2f);
                    burst(Particle.HAPPY_VILLAGER, guest.getLocation().add(0, 1.2, 0), 4, 0.35);
                }
            }
        }

        private void crowdShakeHeads() {
            for (Villager guest : crowd) {
                if (guest != null && guest.isValid()) {
                    guest.shakeHead();
                }
            }
        }

        private void crowdJumpAll() {
            for (Villager guest : crowd) {
                jump(guest);
            }
            crowdCheer();
        }

        private void cheerWave() {
            if (cheerTask != null) {
                cheerTask.cancel();
            }
            cheerTask = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
                private int waveTick;

                @Override
                public void run() {
                    if (finished || crowd.isEmpty() || waveTick > 34) {
                        if (cheerTask != null) {
                            cheerTask.cancel();
                            cheerTask = null;
                        }
                        return;
                    }
                    for (int index = 0; index < crowd.size(); index++) {
                        if ((waveTick + index * 2) % 12 == 0) {
                            jump(crowd.get(index));
                        }
                    }
                    waveTick++;
                }
            }, 1L, 1L);
        }

        private void jump(Villager guest) {
            if (guest == null || !guest.isValid() || !guest.isOnGround() || guest.isInWater()) {
                return;
            }
            Location above = guest.getLocation().add(0, 2, 0);
            if (!above.getBlock().isPassable() || !above.clone().add(0, 1, 0).getBlock().isPassable()) {
                return;
            }
            guest.setVelocity(new Vector(0, 0.42, 0));
            burst(Particle.HAPPY_VILLAGER, guest.getLocation().add(0, 1.0, 0), 3, 0.25);
        }

        private void officiantLine(String text) {
            String prefix = officiant != null ? "[Officiant] " : "[Wedding] ";
            for (Player audience : audience()) {
                audience.sendMessage(Component.text(prefix, NamedTextColor.GOLD)
                        .append(Component.text(text, NamedTextColor.WHITE)));
            }
        }

        private Set<Player> audience() {
            LinkedHashSet<Player> audience = new LinkedHashSet<>();
            if (proposer.isOnline()) {
                audience.add(proposer);
            }
            if (partner.isOnline()) {
                audience.add(partner);
            }
            if (center.getWorld() != null) {
                int radius = plugin.config().scene().announceRadius();
                for (Player player : center.getWorld().getPlayers()) {
                    if (player.getLocation().distanceSquared(center) <= radius * radius) {
                        audience.add(player);
                    }
                }
            }
            return audience;
        }

        private void showTitle(Player player, String title, String subtitle) {
            var registration = Bukkit.getServicesManager()
                    .getRegistration(PlayerPreferencesStore.class);
            if (registration != null && !registration.getProvider().titles(player.getUniqueId())) {
                return;
            }
            player.showTitle(Title.title(
                    Component.text(title, NamedTextColor.GOLD),
                    Component.text(subtitle, NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(1800),
                            Duration.ofMillis(500))));
        }

        private void lookAt(Player player, Location target) {
            player.lookAt(target.getX(), target.getY(), target.getZ(), LookAnchor.EYES);
        }

        private void faceEachOther(Player one, Player two) {
            lookAt(one, two.getEyeLocation());
            lookAt(two, one.getEyeLocation());
        }

        // --------------------------------------------------------- atmosphere

        private void applyAtmosphere(Player player) {
            originalTime.put(player.getUniqueId(), player.getPlayerTime());
            originalTimeRelative.put(player.getUniqueId(), player.isPlayerTimeRelative());
            originalWeather.put(player.getUniqueId(), player.getPlayerWeather());
            player.setPlayerTime(12500L, false);
            player.setPlayerWeather(WeatherType.CLEAR);
        }

        private void restoreAtmosphere(Player player) {
            if (!player.isOnline()) {
                return;
            }
            Long time = originalTime.remove(player.getUniqueId());
            Boolean relative = originalTimeRelative.remove(player.getUniqueId());
            if (time != null) {
                player.setPlayerTime(time, relative != null && relative);
            }
            WeatherType weather = originalWeather.remove(player.getUniqueId());
            if (weather == null) {
                player.resetPlayerWeather();
            } else {
                player.setPlayerWeather(weather);
            }
        }

    }

    // ---------------------------------------------------------------- helpers

    private void freeze(Player player) {
        if (!plugin.config().scene().freezePlayers()) {
            return;
        }
        var data = player.getPersistentDataContainer();
        if (data.has(frozenKey, PersistentDataType.BYTE)) {
            return;
        }
        data.set(walkKey, PersistentDataType.DOUBLE, (double) player.getWalkSpeed());
        data.set(flyKey, PersistentDataType.DOUBLE, (double) player.getFlySpeed());
        data.set(frozenKey, PersistentDataType.BYTE, (byte) 1);
        player.setWalkSpeed(0.0f);
        player.setFlySpeed(0.0f);
    }

    private void unfreeze(Player player) {
        var data = player.getPersistentDataContainer();
        if (!data.has(frozenKey, PersistentDataType.BYTE)) {
            return;
        }
        Double walk = data.get(walkKey, PersistentDataType.DOUBLE);
        Double fly = data.get(flyKey, PersistentDataType.DOUBLE);
        data.remove(frozenKey);
        data.remove(walkKey);
        data.remove(flyKey);
        player.setWalkSpeed(walk == null ? 0.2f
                : (float) Math.max(0.05, Math.min(1.0, walk)));
        player.setFlySpeed(fly == null ? 0.1f
                : (float) Math.max(0.01, Math.min(1.0, fly)));
    }

    private boolean safeStand(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        if (!location.getBlock().isPassable() || location.getBlock().isLiquid()
                || !location.clone().add(0, 1, 0).getBlock().isPassable()
                || location.clone().add(0, 1, 0).getBlock().isLiquid()) {
            return false;
        }
        var floor = location.clone().add(0, -1, 0).getBlock();
        return floor.getType().isSolid() && !floor.isLiquid();
    }

    private Vector direction(float yaw) {
        double radians = Math.toRadians(yaw);
        return new Vector(-Math.sin(radians), 0.0, Math.cos(radians));
    }

    private Villager.Profession randomProfession() {
        return PROFESSIONS[random.nextInt(PROFESSIONS.length)];
    }

    private Villager.Type randomType() {
        return TYPES[random.nextInt(TYPES.length)];
    }

    private float yawToward(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        return wrapYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
    }

    private float wrapYaw(float yaw) {
        float wrapped = yaw % 360.0f;
        if (wrapped < -180.0f) {
            wrapped += 360.0f;
        } else if (wrapped > 180.0f) {
            wrapped -= 360.0f;
        }
        return wrapped;
    }
}
