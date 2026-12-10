package gg.guab.items;

import gg.guab.core.ActivityService;
import gg.guab.core.HudChannel;
import gg.guab.core.PointsService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pints, the weighted drunk meter, hangovers, milestones and the pub
 * leaderboard. The meter is based on real alcohol units from {@link BeerStyle},
 * so a stout hits harder than an alcohol-free pint.
 */
public final class PubManager {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final Map<Integer, Integer> DEFAULT_MILESTONES = Map.of(
            1, 5,
            10, 25,
            25, 100,
            50, 250,
            100, 1000);

    private final GuabItemsPlugin plugin;
    private final Map<UUID, PlayerPints> players = new HashMap<>();
    private final Map<UUID, DrunkEffects.Tier> lastTier = new HashMap<>();
    /** Players whose meter pill is currently in the HUD stack. */
    private final Set<UUID> statusBarShown = new HashSet<>();
    /** Players who reached Drunk+ and owe a hangover on the next wake/respawn. */
    private final Set<UUID> hangoverDue = new HashSet<>();
    private final File file;
    private final NamespacedKey hologramKey;
    private TextDisplay hologram;
    private BukkitTask task;
    private BukkitTask saveTask;
    private boolean dirty;
    private boolean hologramDirty;
    private int tickCounter;
    private volatile long happyHourUntil;
    private boolean happyHourWasActive;

    public PubManager(GuabItemsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "pints.yml");
        this.hologramKey = new NamespacedKey(plugin, "pints_leaderboard");
    }

    public void start() {
        load();
        spawnHologram();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        saveTask = Bukkit.getScheduler().runTaskTimer(plugin, this::saveIfDirty, 20L * 60, 20L * 60);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        // The drunk aura is applied per tick; removing it here stops a disable
        // from leaving stale potion effects on everyone still online.
        for (Player player : Bukkit.getOnlinePlayers()) {
            DrunkEffects.clear(player);
        }
        lastTier.clear();
        statusBarShown.clear();
        hangoverDue.clear();
        saveIfDirty();
        removeHologram();
    }

    public void reload() {
        spawnHologram();
    }

    public int pints(UUID player) {
        PlayerPints entry = players.get(player);
        return entry == null ? 0 : entry.total;
    }

    public int pintsCount() {
        return players.size();
    }

    public int totalPints() {
        int total = 0;
        for (PlayerPints entry : players.values()) {
            total += entry.total;
        }
        return total;
    }

    /** Number of drinks still inside the drunk window. */
    public int drunkLevel(UUID player) {
        PlayerPints entry = players.get(player);
        if (entry == null) {
            return 0;
        }
        prune(entry);
        return entry.recent.size();
    }

    /** Effective alcohol units, linearly metabolised over the window. */
    public double drunkUnits(UUID player) {
        PlayerPints entry = players.get(player);
        if (entry == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        long window = windowMillis();
        prune(entry);
        double units = 0;
        for (Drink drink : entry.recent) {
            long age = now - drink.at;
            double remaining = Math.clamp(1.0 - (double) age / window, 0.0, 1.0);
            units += (drink.unitsMilli / 1000.0) * remaining;
        }
        return units;
    }

    public double impairment(UUID player) {
        return Math.clamp(drunkUnits(player) / 10.0, 0.0, 1.0);
    }

    public int tier(double units) {
        return DrunkEffects.forUnits(units).level();
    }

    public String tierLabel(double units) {
        DrunkEffects.Tier tier = DrunkEffects.forUnits(units);
        return BeerStatusRules.label(units, tier.label());
    }

    private static Component pill(DrunkEffects.Tier tier, double units) {
        String label = BeerStatusRules.label(units, tier.label());
        NamedTextColor colour = BeerStatusRules.buzzing(units)
                ? NamedTextColor.WHITE : tier.colour();
        return Component.text(label, colour)
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                .append(Component.text(PubText.units(units), NamedTextColor.AQUA));
    }

    /** One-off hint above the meter lane; used for the rare stumble. */
    private void sendHint(Player player, Component message) {
        HudChannel channel = plugin.hudChannel();
        if (channel != null) {
            channel.send(player, message, HudChannel.PRIORITY_HINT, 40);
            return;
        }
        if (plugin.preferences() != null
                && !plugin.preferences().actionbar(player.getUniqueId())) {
            return;
        }
        player.sendActionBar(message);
    }

    private static void playTierChime(Player player) {
        GuabSounds.play(player, Sound.BLOCK_NOTE_BLOCK_CHIME, SoundCategory.PLAYERS, 0.6f, 1.2f);
    }

    /** Drunk meter text shares the meter lane with other passive HUD meters. */
    private void sendMeter(Player player, Component bar) {
        HudChannel channel = plugin.hudChannel();
        if (channel != null) {
            // 25 ticks: refreshed every second, but short enough that it fades
            // quickly if the player steps into an activity that owns the bar.
            channel.send(player, bar, HudChannel.PRIORITY_METER, 25);
            return;
        }
        if (plugin.preferences() != null
                && !plugin.preferences().actionbar(player.getUniqueId())) {
            return;
        }
        player.sendActionBar(bar);
    }

    public boolean happyHourActive() {
        return System.currentTimeMillis() < happyHourUntil;
    }

    public long happyHourRemainingMillis() {
        return Math.max(0L, happyHourUntil - System.currentTimeMillis());
    }

    /** Starts happy hour for the given minutes; zero or less turns it off. */
    public void setHappyHour(int minutes) {
        if (minutes <= 0) {
            happyHourUntil = 0L;
            happyHourWasActive = false;
            return;
        }
        happyHourUntil = System.currentTimeMillis()
                + Math.min(minutes, 24 * 60) * 60_000L;
        happyHourWasActive = true;
    }

    /**
     * Applies the happy-hour discount to a base pub price for display or a
     * direct charge. Purchases through {@link BeerService} pass the base
     * {@link BeerStyle#price()} and let the service apply this exactly once.
     */
    public int pubPrice(int basePrice) {
        return discountedPrice(basePrice, happyHourActive(),
                plugin.getConfig().getInt("pub.happy-hour.price-divisor", 2));
    }

    /**
     * Pure discount maths, shared by the live price and the unit tests. The base
     * price is discounted once; callers must never feed an already-discounted
     * price back in.
     */
    static int discountedPrice(int basePrice, boolean happyHourActive, int divisor) {
        int price = Math.max(0, basePrice);
        if (price == 0 || !happyHourActive) {
            return price;
        }
        return Math.max(1, price / Math.max(2, divisor));
    }

    private static boolean inBattlePit(Player player) {
        return player.hasMetadata("guab.battlepit") || player.hasMetadata("battlepit");
    }

    private boolean dartsPlaying(UUID player) {
        DartsManager darts = plugin.darts();
        return darts != null && darts.isPlaying(player);
    }

    private boolean inPub(Player player) {
        Location centre = centre();
        if (centre == null || !player.getWorld().equals(centre.getWorld())) {
            return false;
        }
        double radius = Math.max(4.0, plugin.getConfig().getDouble("beer.tap.radius", 12.0));
        return player.getLocation().distanceSquared(centre) <= radius * radius;
    }

    public int rank(UUID player) {
        int pints = pints(player);
        if (pints <= 0) {
            return 0;
        }
        int rank = 1;
        for (PlayerPints entry : players.values()) {
            if (entry.total > pints) {
                rank++;
            }
        }
        return rank;
    }

    public long balance(UUID player) {
        PointsService points = points();
        return points == null ? 0L : points.get(player);
    }

    public void recordDrink(Player player, BeerBrand brand) {
        recordDrink(player, brand.style(), brand.unitsMilli(), brand.abv());
    }

    public void recordDrink(Player player, BeerStyle style) {
        recordDrink(player, style, style.unitsMilli(), style.abv());
    }

    private void recordDrink(Player player, BeerStyle style, int unitsMilli, double abv) {
        if (happyHourActive()) {
            unitsMilli *= Math.max(1,
                    plugin.getConfig().getInt("pub.happy-hour.drunk-multiplier", 2));
        }
        PlayerPints entry = players.computeIfAbsent(player.getUniqueId(),
                id -> new PlayerPints(player.getName()));
        entry.name = player.getName();
        entry.total++;
        entry.unitsMilli += unitsMilli;
        entry.recent.addLast(new Drink(System.currentTimeMillis(), unitsMilli, style.id()));
        prune(entry);
        dirty = true;
        hologramDirty = true;

        double units = drunkUnits(player.getUniqueId());
        ItemsConfig.BeerEffects effects = plugin.config().beerEffects();
        DrunkEffects.Tier tier = DrunkEffects.forUnits(units);
        DrunkEffects.Tier previous = lastTier.put(player.getUniqueId(), tier);
        if (effects.enabled()) {
            DrunkEffects.applyTier(player, tier, previous);
            DrunkEffects.applyPint(player, style.id(), abv, effects);
            markHangoverDue(player, tier, effects);
        }
        boolean tierChanged = previous == null
                ? tier.level() > 0
                : previous.level() != tier.level();
        if (tierChanged) {
            playTierChime(player);
        }
        // One compact pill. The status tick keeps it refreshed while the units
        // last; with beer.status-bar on this also covers the first pint outside
        // the pub. With it off, keep the old tier-change/pub-only rule.
        if (BeerStatusRules.visible(plugin.config().beerStatusBar(), units, tierChanged,
                inPub(player), statusBarSuppressed(player))) {
            showMeter(player, pill(tier, units));
        }
        awardMilestones(player, entry);
        updateHologram();
    }

    /** A fatal pint still counts on the leaderboard, but adds no units. */
    public void recordLethalDrink(Player player) {
        PlayerPints entry = players.computeIfAbsent(player.getUniqueId(),
                id -> new PlayerPints(player.getName()));
        entry.name = player.getName();
        entry.total++;
        dirty = true;
        hologramDirty = true;
        updateHologram();
    }

    /** Milk clears the meter, the drunk effects and any pending hangover. */
    public void soberUp(Player player) {
        PlayerPints entry = players.get(player.getUniqueId());
        if (entry != null) {
            entry.recent.clear();
            dirty = true;
            hologramDirty = true;
        }
        DrunkEffects.clear(player);
        lastTier.remove(player.getUniqueId());
        hangoverDue.remove(player.getUniqueId());
        hideMeter(player, statusBarSuppressed(player));
    }

    public void recordDrink(Player player) {
        recordDrink(player, plugin.beer().houseBrand());
    }

    /** Drops per-player effect bookkeeping when they disconnect. */
    public void forget(UUID player) {
        lastTier.remove(player);
        statusBarShown.remove(player);
        hangoverDue.remove(player);
        DrunkEffects.forget(player);
    }

    private void prune(PlayerPints entry) {
        long cutoff = System.currentTimeMillis() - windowMillis();
        while (!entry.recent.isEmpty() && entry.recent.peekFirst().at < cutoff) {
            entry.recent.pollFirst();
        }
    }

    private void tick() {
        if (happyHourWasActive && !happyHourActive()) {
            happyHourWasActive = false;
            Bukkit.broadcast(prefix().append(Component.text(
                    "Happy hour is over. Full prices and normal quiz prizes return.",
                    NamedTextColor.GRAY)));
        }
        tickCounter++;
        if ((hologram == null || !hologram.isValid()) && tickCounter % 10 == 0
                && plugin.getConfig().getBoolean("pub.pints.leaderboard.enabled", true)) {
            // GuabItems can enable before GuabGambling has loaded guab_casino.
            spawnHologram();
        }
        ActivityService activity = Bukkit.getServicesManager().load(ActivityService.class);
        ItemsConfig.BeerEffects effects = plugin.config().beerEffects();
        boolean statusAlways = plugin.config().beerStatusBar();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            double units = drunkUnits(id);
            boolean pit = inBattlePit(player)
                    || (activity != null
                    && activity.isActive(id, ActivityService.Activity.BATTLE_PIT));
            boolean darts = dartsPlaying(id)
                    || (activity != null
                    && activity.isActive(id, ActivityService.Activity.DARTS));
            boolean cinema = activity != null
                    && activity.isActive(id, ActivityService.Activity.CINEMA);
            boolean suppressed = pit || darts;
            boolean hudSuppressed = suppressed || cinema;
            DrunkEffects.Tier tier = DrunkEffects.forUnits(units);
            DrunkEffects.Tier previous = lastTier.get(id);

            if (units < BeerStatusRules.MIN_UNITS) {
                if (previous != null) {
                    DrunkEffects.clearTier(player);
                    lastTier.remove(id);
                    if (previous.level() > 0) {
                        playTierChime(player);
                    }
                }
                hideMeter(player, hudSuppressed);
                continue;
            }

            if (effects.enabled()) {
                DrunkEffects.applyTier(player, tier, previous);
                markHangoverDue(player, tier, effects);
            }
            boolean tierChanged = previous == null || previous != tier;
            if (tierChanged) {
                lastTier.put(id, tier);
                if (tier.level() > 0 || (previous != null && previous.level() > 0)) {
                    playTierChime(player);
                }
            }
            // Every second while there are units, the status bar refreshes its
            // meter slot. The HudChannel stack keeps it queued under a points
            // flash and restores it when that flash expires. Battle Pit, darts
            // and the cinema own the bar, so the meter is not refreshed there.
            if (BeerStatusRules.visible(statusAlways, units, tierChanged,
                    inPub(player), hudSuppressed)) {
                showMeter(player, pill(tier, units));
            } else if (statusAlways || hudSuppressed) {
                // With beer.status-bar off outside the pub, let the last pill
                // expire exactly like the old tier-change/pub-only meter.
                hideMeter(player, hudSuppressed);
            }
            if (effects.enabled() && !suppressed
                    && DrunkEffects.maybeStumble(player, tier)) {
                sendHint(player, Component.text("You stumble.", NamedTextColor.GOLD));
            }
            // The amber ring is pub ambience: never draw it over the pit, darts
            // room or cinema, even when the drunk tier is high.
            boolean ambientSuppressed = activity != null
                    && activity.suppresses(id, ActivityService.ActivityFlags::suppressPranks);
            if (effects.enabled() && effects.tierParticles()
                    && !suppressed && !ambientSuppressed) {
                DrunkEffects.ambient(player, tier, tickCounter);
            }
        }
        if (hologramDirty) {
            updateHologram();
            hologramDirty = false;
        }
    }

    /**
     * The morning after: wake from a bed or respawn after reaching Drunk. The
     * due flag is only set while the player was actually Drunk+ and is cleared
     * by milk, so a sober player never picks one up.
     */
    public void wakeUp(Player player) {
        ItemsConfig.BeerEffects effects = plugin.config().beerEffects();
        if (!effects.enabled() || !effects.hangover()) {
            hangoverDue.remove(player.getUniqueId());
            return;
        }
        if (!hangoverDue.remove(player.getUniqueId())) {
            return;
        }
        DrunkEffects.applyHangover(player);
        if (!statusBarSuppressed(player)) {
            sendHint(player, Component.text("Hangover. The carpet is louder than it looks.",
                    NamedTextColor.DARK_RED));
        }
    }

    private void markHangoverDue(Player player, DrunkEffects.Tier tier,
                                 ItemsConfig.BeerEffects effects) {
        if (!effects.enabled() || !effects.hangover()) {
            hangoverDue.remove(player.getUniqueId());
            return;
        }
        if (tier.level() >= DrunkEffects.Tier.DRUNK.level()) {
            hangoverDue.add(player.getUniqueId());
        }
    }

    private void showMeter(Player player, Component bar) {
        sendMeter(player, bar);
        statusBarShown.add(player.getUniqueId());
    }

    /**
     * Drops the meter slot. While an activity owns the bar the empty message is
     * not sent at all: priority 20 would outrank the darts/pit hint and blank
     * it. Letting the 1.25s refresh expire quietly is safer.
     */
    private void hideMeter(Player player, boolean suppressed) {
        if (!statusBarShown.remove(player.getUniqueId())) {
            return;
        }
        if (suppressed) {
            return;
        }
        sendMeter(player, Component.empty());
    }

    private boolean statusBarSuppressed(Player player) {
        if (inBattlePit(player) || dartsPlaying(player.getUniqueId())) {
            return true;
        }
        ActivityService activity = Bukkit.getServicesManager().load(ActivityService.class);
        if (activity == null) {
            return false;
        }
        UUID id = player.getUniqueId();
        return activity.isActive(id, ActivityService.Activity.BATTLE_PIT)
                || activity.isActive(id, ActivityService.Activity.DARTS)
                || activity.isActive(id, ActivityService.Activity.CINEMA);
    }

    public List<Map.Entry<String, Integer>> top(int limit) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>();
        for (PlayerPints entry : players.values()) {
            entries.add(Map.entry(entry.name, entry.total));
        }
        entries.sort(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()));
        return entries.subList(0, Math.min(limit, entries.size()));
    }

    public List<Map.Entry<String, Integer>> topUnits(int limit) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>();
        for (PlayerPints entry : players.values()) {
            entries.add(Map.entry(entry.name, (int) Math.round(entry.unitsMilli / 1000.0)));
        }
        entries.sort(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()));
        return entries.subList(0, Math.min(limit, entries.size()));
    }

    private void awardMilestones(Player player, PlayerPints entry) {
        for (Map.Entry<Integer, Integer> milestone : milestones().entrySet()) {
            int threshold = milestone.getKey();
            if (entry.total >= threshold && entry.milestones.add(threshold)) {
                int reward = milestone.getValue();
                PointsService points = points();
                if (points != null && reward > 0) {
                    points.add(player.getUniqueId(), reward, "Pub (milestone)");
                }
                Bukkit.broadcast(prefix().append(Component.text(
                        player.getName() + " has drunk their " + ordinal(threshold) + " pint!  (+"
                                + reward + " points)", NamedTextColor.GOLD)));
                GuabSounds.play(player, GuabSounds.MILESTONE, 1.0f, 1.0f);
                dirty = true;
                hologramDirty = true;
            }
        }
    }

    private Map<Integer, Integer> milestones() {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("pub.milestones.rewards");
        if (section == null) {
            return DEFAULT_MILESTONES;
        }
        Map<Integer, Integer> rewards = new HashMap<>();
        for (String key : section.getKeys(false)) {
            try {
                rewards.put(Integer.parseInt(key), Math.max(0, section.getInt(key)));
            } catch (NumberFormatException ignored) {
                // Ignore malformed milestones instead of failing the pub.
            }
        }
        return rewards.isEmpty() ? DEFAULT_MILESTONES : rewards;
    }

    private void spawnHologram() {
        removeHologram();
        if (!plugin.getConfig().getBoolean("pub.pints.leaderboard.enabled", true)) {
            return;
        }
        Location location = hologramLocation();
        if (location == null) {
            return;
        }
        World world = location.getWorld();
        world.getChunkAt(location).load();
        for (var entity : world.getNearbyEntities(location, 6, 6, 6)) {
            if (entity instanceof TextDisplay display
                    && display.getPersistentDataContainer().has(hologramKey, PersistentDataType.BYTE)) {
                entity.remove();
            }
        }
        hologram = world.spawn(location, TextDisplay.class, display -> {
            display.setBillboard(Display.Billboard.CENTER);
            display.setSeeThrough(false);
            display.setShadowed(true);
            display.setPersistent(false);
            display.setViewRange(0.8f);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
            display.getPersistentDataContainer().set(hologramKey, PersistentDataType.BYTE, (byte) 1);
        });
        updateHologram();
    }

    private void removeHologram() {
        if (hologram != null && hologram.isValid()) {
            hologram.remove();
        }
        hologram = null;
    }

    private void updateHologram() {
        if (hologram == null || !hologram.isValid()) {
            return;
        }
        StringBuilder text = new StringBuilder("&6&lPINTS DRUNK");
        List<Map.Entry<String, Integer>> top = top(3);
        if (top.isEmpty()) {
            text.append("\n&7No pints yet");
        } else {
            String[] colours = {"&e", "&f", "&7"};
            for (int i = 0; i < top.size(); i++) {
                text.append('\n').append(colours[i])
                        .append("#").append(i + 1).append(' ')
                        .append(top.get(i).getKey()).append(" &8- &6")
                        .append(top.get(i).getValue());
            }
        }
        text.append("\n&8").append(PubText.pints(totalPints())).append(" served");
        hologram.text(LEGACY.deserialize(text.toString()));
    }

    private Location hologramLocation() {
        String world = plugin.getConfig().getString("pub.pints.leaderboard.world", "guab_casino");
        World worldInstance = Bukkit.getWorld(world);
        if (worldInstance == null) {
            return null;
        }
        return new Location(worldInstance,
                plugin.getConfig().getDouble("pub.pints.leaderboard.x", -20.5),
                plugin.getConfig().getDouble("pub.pints.leaderboard.y", 67.3),
                plugin.getConfig().getDouble("pub.pints.leaderboard.z", -13.0));
    }

    public Location centre() {
        String world = plugin.getConfig().getString("pub.centre.world", "guab_casino");
        World worldInstance = Bukkit.getWorld(world);
        if (worldInstance == null) {
            return null;
        }
        return new Location(worldInstance,
                plugin.getConfig().getDouble("pub.centre.x", -20.5),
                plugin.getConfig().getDouble("pub.centre.y", 65.0),
                plugin.getConfig().getDouble("pub.centre.z", -13.0));
    }

    private long windowMillis() {
        return Math.max(60, plugin.getConfig().getInt("pub.drunk.window-seconds", 900)) * 1000L;
    }

    private void load() {
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("players");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) {
                    continue;
                }
                PlayerPints profile = new PlayerPints(entry.getString("name", "unknown"));
                profile.total = entry.getInt("pints", 0);
                profile.unitsMilli = entry.getLong("units-milli", 0L);
                List<Integer> saved = entry.getIntegerList("milestones");
                profile.milestones.addAll(saved);
                if (saved.isEmpty()) {
                    // Old profiles should not retroactively spam every milestone.
                    for (int threshold : milestones().keySet()) {
                        if (profile.total >= threshold) {
                            profile.milestones.add(threshold);
                        }
                    }
                }
                players.put(id, profile);
            } catch (IllegalArgumentException ignored) {
                // Skip malformed UUIDs rather than failing startup.
            }
        }
    }

    private void saveIfDirty() {
        if (dirty) {
            save();
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, PlayerPints> entry : players.entrySet()) {
            String path = "players." + entry.getKey();
            PlayerPints profile = entry.getValue();
            yaml.set(path + ".name", profile.name);
            yaml.set(path + ".pints", profile.total);
            yaml.set(path + ".units-milli", profile.unitsMilli);
            yaml.set(path + ".milestones", new ArrayList<>(profile.milestones));
        }
        try {
            gg.guab.core.YamlFiles.writeAtomic(file.toPath(), yaml);
            dirty = false;
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not save pints.yml: " + exception.getMessage());
        }
    }

    private static String ordinal(int value) {
        if (value % 100 >= 11 && value % 100 <= 13) {
            return value + "th";
        }
        return switch (value % 10) {
            case 1 -> value + "st";
            case 2 -> value + "nd";
            case 3 -> value + "rd";
            default -> value + "th";
        };
    }

    private PointsService points() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        return registration == null ? null : registration.getProvider();
    }

    private Component prefix() {
        return Component.text("[Spoons] ", NamedTextColor.GOLD);
    }

    private static final class PlayerPints {
        private String name;
        private int total;
        private long unitsMilli;
        private final Deque<Drink> recent = new ArrayDeque<>();
        private final Set<Integer> milestones = new HashSet<>();

        private PlayerPints(String name) {
            this.name = name;
        }
    }

    private record Drink(long at, int unitsMilli, String styleId) {
    }
}
