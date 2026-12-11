package gg.guab.marriage;

import gg.guab.core.CooldownMap;
import gg.guab.core.PointsService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The item-only marriage rules. Players use only the rings: the Engagement Ring
 * proposes, the Bound Wedding Ring kisses, travels and opens the ring menu, and
 * every other player action (home, ping, divorce) lives inside that dialog. The
 * sole command is the admin ring-recovery command.
 */
public final class MarriageService {

    private static final int HALO_TICKS = 80;
    private static final int PING_TICKS = 200;

    private final GuabMarriagePlugin plugin;
    private final MarriageStore store;
    private final MarriageItems items;
    private final MarriageDialogs dialogs;
    private final CooldownMap<String> cooldowns = new CooldownMap<>();
    private final Map<String, PendingProposal> proposals = new HashMap<>();
    private final Map<String, Long> repromptBlockedUntil = new HashMap<>();
    private final Map<String, BukkitTask> proposalTasks = new HashMap<>();
    private final Map<UUID, Warmup> warmups = new HashMap<>();
    private final Map<UUID, WaypointRestore> waypoints = new HashMap<>();
    private final Map<UUID, List<ItemStack>> deathRings = new HashMap<>();
    private final Set<ItemDisplay> haloDisplays = new HashSet<>();
    private final Set<BukkitTask> haloTasks = new HashSet<>();
    private boolean warnedNoPoints;

    public MarriageService(GuabMarriagePlugin plugin, MarriageStore store, MarriageItems items) {
        this.plugin = plugin;
        this.store = store;
        this.items = items;
        this.dialogs = new MarriageDialogs(plugin, this, items);
    }

    // ------------------------------------------------------------------ propose

    /** Right-clicking a player while holding the Engagement Ring. */
    public void proposeWithRing(Player proposer, Player target) {
        if (!config().ringEnabled()) {
            MarriageMessages.error(proposer, "Engagement rings are switched off.");
            return;
        }
        if (!items.isEngagementRing(proposer.getInventory().getItemInMainHand())) {
            MarriageMessages.error(proposer, "Hold the Engagement Ring in your main hand.");
            return;
        }
        if (target == null || !target.isOnline()) {
            return;
        }
        if (target.getUniqueId().equals(proposer.getUniqueId())) {
            MarriageMessages.error(proposer, "You cannot marry yourself.");
            return;
        }
        if (proposer.isDead() || target.isDead()) {
            MarriageMessages.error(proposer, "Not while one of you is dead.");
            return;
        }
        if (store.find(proposer.getUniqueId()) != null) {
            MarriageMessages.error(proposer, "You are already married.");
            return;
        }
        if (store.find(target.getUniqueId()) != null) {
            MarriageMessages.error(proposer, target.getName() + " is already married.");
            return;
        }
        if (plugin.scene().isActive(proposer) || plugin.scene().isActive(target)) {
            MarriageMessages.error(proposer, "One of you is already in a ceremony.");
            return;
        }
        // A live lease means a pit match, casino seat, cinema show or scene
        // already owns them. Do not replace that gameplay dialog.
        if (MarriageVenues.hasLiveActivity(MarriagePvp.activity(), proposer.getUniqueId())
                || MarriageVenues.hasLiveActivity(MarriagePvp.activity(), target.getUniqueId())) {
            MarriageMessages.error(proposer, "One of you is busy elsewhere. Try again when you're free.");
            return;
        }
        if (target.getOpenInventory().getType() != InventoryType.CRAFTING) {
            MarriageMessages.error(proposer, target.getName() + " is in a menu. Try again in a moment.");
            return;
        }
        if (!withinRange(proposer, target, config().ringProposalRange(), "propose")) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!checkProposalCooldown(proposer)) {
            return;
        }
        PendingProposal existing = outgoing(proposer.getUniqueId(), now);
        if (existing != null) {
            if (!existing.target().equals(target.getUniqueId())) {
                MarriageMessages.error(proposer, "You already have a proposal pending.");
            } else {
                MarriageMessages.info(proposer, "Your proposal is still waiting on "
                        + target.getName() + ".");
            }
            return;
        }
        long repromptUntil = repromptBlockedUntil.getOrDefault(
                PendingProposal.key(target.getUniqueId(), proposer.getUniqueId()), 0L);
        if (repromptUntil > now) {
            MarriageMessages.error(proposer, "You asked that recently. Give it "
                    + gg.guab.core.GuabMessages.seconds(repromptUntil - now) + "s.");
            return;
        }

        PendingProposal pending = new PendingProposal(proposer.getUniqueId(), proposer.getName(),
                target.getUniqueId(), target.getName(), now);
        proposals.put(pending.key(), pending);
        scheduleExpiry(pending);
        startProposalCooldown(proposer);
        dialogs.showProposal(target, proposer);
        MarriageMessages.info(proposer, "You get down on one knee. " + target.getName()
                + " has " + config().proposalTimeoutSeconds() + "s to decide.");
    }

    /** The target clicked Accept in the proposal dialog. */
    public void acceptProposal(Player target, UUID proposerId) {
        // The dialog action is scheduled a tick later, so the accepting target
        // can be gone before this runs.
        if (target == null || !target.isOnline()) {
            return;
        }
        long now = System.currentTimeMillis();
        PendingProposal pending = liveProposal(target.getUniqueId(), proposerId, now);
        if (pending == null) {
            MarriageMessages.error(target, "That proposal has expired.");
            return;
        }
        Player proposer = Bukkit.getPlayer(proposerId);
        if (proposer == null || !proposer.isOnline()) {
            removeProposal(pending);
            MarriageMessages.error(target, "They went offline. The proposal is off.");
            return;
        }
        if (proposer.isDead() || target.isDead()) {
            removeProposal(pending);
            MarriageMessages.error(target, "Not while one of you is dead.");
            return;
        }
        if (store.find(target.getUniqueId()) != null) {
            removeProposal(pending);
            MarriageMessages.error(target, "You are already married.");
            return;
        }
        if (store.find(proposer.getUniqueId()) != null) {
            removeProposal(pending);
            MarriageMessages.error(target, proposer.getName() + " got married to someone else.");
            return;
        }
        if (plugin.scene().isActive(proposer) || plugin.scene().isActive(target)) {
            removeProposal(pending);
            MarriageMessages.error(target, "One of you is already in a ceremony.");
            return;
        }
        // The dialog action runs a tick later: re-check the activity ledger and
        // proximity so a proposal cannot be accepted after a pit/casino entry
        // or from across the world.
        if (MarriageVenues.hasLiveActivity(MarriagePvp.activity(), proposer.getUniqueId())
                || MarriageVenues.hasLiveActivity(MarriagePvp.activity(), target.getUniqueId())) {
            removeProposal(pending);
            blockReprompt(pending);
            MarriageMessages.error(target, "One of you is busy elsewhere. The proposal is off.");
            return;
        }
        if (!withinRange(target, proposer, config().ringProposalRange(), "accept")) {
            removeProposal(pending);
            blockReprompt(pending);
            return;
        }

        long cost = config().weddingCostLong();
        PointsService points = points();
        if (!MarriageEconomy.canAfford(points, proposer.getUniqueId(), cost)) {
            MarriageMessages.error(target, proposer.getName()
                    + " cannot afford the " + cost + "-point wedding fee.");
            return;
        }
        if (!items.consumeEngagementRing(proposer)) {
            removeProposal(pending);
            MarriageMessages.error(target, "The Engagement Ring is gone. No ring, no wedding.");
            return;
        }
        if (!MarriageEconomy.charge(points, proposer.getUniqueId(), cost, "Wedding fee")) {
            items.give(proposer, items.createEngagementRing());
            removeProposal(pending);
            MarriageMessages.error(target, "The points ledger refused the wedding fee.");
            return;
        }

        removeProposal(pending);
        marry(proposer, target, now);
    }

    /** The target clicked Decline in the proposal dialog. */
    public void declineProposal(Player target, UUID proposerId) {
        PendingProposal pending = liveProposal(target.getUniqueId(), proposerId, System.currentTimeMillis());
        if (pending == null) {
            return;
        }
        removeProposal(pending);
        blockReprompt(pending);
        MarriageMessages.info(target, "You declined " + pending.proposerName() + ".");
        Player proposer = Bukkit.getPlayer(proposerId);
        if (proposer != null) {
            MarriageMessages.info(proposer, target.getName() + " declined. Nothing was used.");
        }
    }

    private void marry(Player proposer, Player target, long now) {
        MarriageRecord record = new MarriageRecord(proposer.getUniqueId(), target.getUniqueId(),
                proposer.getName(), target.getName(), now, false, null);
        store.put(record);
        giveWeddingRing(proposer, target.getName(), target.getUniqueId());
        giveWeddingRing(target, proposer.getName(), proposer.getUniqueId());

        hearts(proposer);
        hearts(target);
        spawnHalo(proposer);
        spawnHalo(target);
        MarriageSounds.weddingBell(proposer);
        MarriageSounds.weddingBell(target);

        if (config().weddingAnnounce()) {
            Bukkit.broadcast(Component.text("[Marriage] ", MarriageMessages.ACCENT)
                    .append(Component.text(proposer.getName() + " and " + target.getName()
                            + " are now married. The pub expects a round. ", NamedTextColor.LIGHT_PURPLE))
                    .append(Component.text("💍", NamedTextColor.GOLD)));
        }
        MarriageMessages.info(proposer, "You are now married to " + target.getName() + ".");
        MarriageMessages.info(target, "You are now married to " + proposer.getName() + ".");
    }

    // ----------------------------------------------------------- ring behaviour

    /** Right-clicking your partner while holding the Bound Wedding Ring. */
    public void kiss(Player player, Player partner) {
        MarriageRecord record = requireMarriage(player);
        if (record == null) {
            return;
        }
        if (partner == null || !record.involves(partner.getUniqueId())) {
            MarriageMessages.error(player, "That is not your spouse.");
            return;
        }
        if (!withinRange(player, partner, config().kissRange(), "kiss")) {
            return;
        }
        if (!checkCooldown(player, "kiss", config().kissCooldownSeconds())) {
            return;
        }
        startCooldown(player, "kiss", config().kissCooldownSeconds());
        applyRingCooldown(player, config().kissCooldownSeconds());

        hearts(player);
        hearts(partner);
        burst(player.getEyeLocation().clone().add(partner.getEyeLocation()).multiply(0.5));
        MarriageSounds.play(player, MarriageSounds.WEDDING_BELL, 0.45f, 1.25f);
        MarriageSounds.play(partner, MarriageSounds.WEDDING_BELL, 0.45f, 1.25f);
        partner.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION,
                4 * 20, 0, true, false, true));
        MarriageMessages.info(player, "You kiss " + partner.getName() + ".");
    }

    /** Right-click air with the Bound Wedding Ring: sneak opens the menu. */
    public void useRing(Player player, boolean sneaking) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!items.isWeddingRing(hand)) {
            return;
        }
        if (sneaking) {
            dialogs.openRingMenu(player);
            return;
        }
        teleportToPartner(player);
    }

    public void teleportToPartner(Player player) {
        MarriageRecord record = requireMarriage(player);
        if (record == null) {
            return;
        }
        Player partner = onlinePartner(player, record, "travel");
        if (partner == null) {
            return;
        }
        if (MarriagePvp.travelBlocked(player) || MarriagePvp.travelBlocked(partner)) {
            MarriageMessages.error(player, "The ring refuses while either of you is in a minigame.");
            return;
        }
        if (!MarriageVenues.travelIntoAllowed(MarriagePvp.activity(), player.getUniqueId(),
                partner.getWorld().getName())) {
            MarriageMessages.error(player, "The ring won't drop you into a venue you're not part of.");
            return;
        }
        if (!checkCooldown(player, "tp", config().teleportCooldownSeconds())) {
            return;
        }
        startCooldown(player, "tp", config().teleportCooldownSeconds());
        applyRingCooldown(player, config().teleportCooldownSeconds());
        int warmup = config().teleportWarmupSeconds();
        if (warmup <= 0) {
            doPartnerTeleport(player, partner);
            return;
        }
        startWarmup(player, partner, warmup);
    }

    private void doPartnerTeleport(Player player, Player partner) {
        player.teleport(partner.getLocation());
        player.setFallDistance(0.0f);
        MarriageSounds.play(player, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.7f, 1.2f);
    }

    private void startWarmup(Player player, Player partner, int seconds) {
        cancelWarmup(player);
        Warmup warmup = new Warmup(player.getLocation(), partner.getUniqueId());
        warmups.put(player.getUniqueId(), warmup);
        MarriageMessages.info(player, "Travelling in " + seconds + "s. Stand still.");
        warmup.task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Warmup current = warmups.remove(player.getUniqueId());
            if (current == null || !player.isOnline()) {
                return;
            }
            Player destination = Bukkit.getPlayer(current.target);
            if (destination == null) {
                MarriageMessages.error(player, "They went offline. The ring fizzled.");
                return;
            }
            if (MarriagePvp.travelBlocked(player) || MarriagePvp.travelBlocked(destination)) {
                MarriageMessages.error(player, "Travel cancelled: one of you entered a minigame.");
                return;
            }
            if (!MarriageVenues.travelIntoAllowed(MarriagePvp.activity(), player.getUniqueId(),
                    destination.getWorld().getName())) {
                MarriageMessages.error(player, "Travel cancelled: they entered a venue.");
                return;
            }
            if (!current.from.getWorld().equals(player.getWorld())
                    || player.getLocation().distanceSquared(current.from) > 1.0) {
                MarriageMessages.error(player, "Travel cancelled: you moved.");
                return;
            }
            doPartnerTeleport(player, destination);
        }, Math.max(1L, seconds) * 20L);
    }

    public void handleMove(Player player, Location to) {
        if (to == null) {
            return;
        }
        Warmup warmup = warmups.get(player.getUniqueId());
        if (warmup == null) {
            return;
        }
        if (!warmup.from.getWorld().equals(to.getWorld()) || warmup.from.distanceSquared(to) > 1.0) {
            cancelWarmup(player);
            MarriageMessages.error(player, "Travel cancelled: you moved.");
        }
    }

    /** Ring menu: colour the partner's locator-bar waypoint pink for ten seconds. */
    public void pingPartner(Player player) {
        MarriageRecord record = requireMarriage(player);
        if (record == null) {
            return;
        }
        Player partner = Bukkit.getPlayer(record.other(player.getUniqueId()));
        if (partner == null) {
            MarriageMessages.error(player, "Your partner is offline. The waypoint cannot see them.");
            return;
        }
        if (!MarriageVenues.travelIntoAllowed(MarriagePvp.activity(), player.getUniqueId(),
                partner.getWorld().getName())) {
            MarriageMessages.error(player, "The ring won't point into a venue you're not part of.");
            return;
        }

        WaypointRestore previous = waypoints.remove(partner.getUniqueId());
        Color original;
        if (previous != null) {
            previous.cancel();
            original = previous.colour;
        } else {
            original = partner.getWaypointColor();
        }
        partner.setWaypointColor(Color.FUCHSIA);
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            waypoints.remove(partner.getUniqueId());
            if (partner.isOnline()) {
                partner.setWaypointColor(original);
            }
        }, PING_TICKS);
        waypoints.put(partner.getUniqueId(), new WaypointRestore(original, task[0]));

        String distance = player.getWorld().equals(partner.getWorld())
                ? String.format(Locale.ROOT, "%.0f blocks away", player.getLocation().distance(partner.getLocation()))
                : "in another world";
        MarriageMessages.info(player, partner.getName() + " is " + distance + ". Pink waypoint, ten seconds.");
        MarriageMessages.info(partner, player.getName() + " pinged you.");
    }

    public void setCoupleHome(Player player) {
        MarriageRecord record = requireMarriage(player);
        if (record == null) {
            return;
        }
        // This runs from the dialog button, a tick after the menu opened, so
        // every guard must be re-checked here rather than only in the menu.
        if (MarriageVenues.hasLiveActivity(MarriagePvp.activity(), player.getUniqueId())) {
            MarriageMessages.error(player, "The ring refuses while you are in a match or venue.");
            return;
        }
        Location location = player.getLocation();
        if (location.getWorld() == null) {
            MarriageMessages.error(player, "This world is unavailable.");
            return;
        }
        if (!MarriageVenues.homeAllowed(location.getWorld().getName())) {
            MarriageMessages.error(player, "A couple home cannot be set in a pit, cinema or casino world.");
            return;
        }
        MarriageRecord.Home home = new MarriageRecord.Home(location.getWorld().getName(),
                location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch());
        store.put(record.withHome(home));
        MarriageMessages.info(player, "Couple home set at " + formatLocation(location) + ".");
    }

    public void teleportHome(Player player) {
        MarriageRecord record = requireMarriage(player);
        if (record == null) {
            return;
        }
        // The menu is blocked in these activities too, but a dialog opened just
        // before the match could still be confirmed.
        if (MarriagePvp.travelBlocked(player)) {
            MarriageMessages.error(player, "The ring refuses while you are in a minigame.");
            return;
        }
        if (MarriageVenues.hasLiveActivity(MarriagePvp.activity(), player.getUniqueId())) {
            MarriageMessages.error(player, "The ring refuses while you are in a match or venue.");
            return;
        }
        MarriageRecord.Home home = record.home();
        if (home == null) {
            MarriageMessages.info(player, "No couple home yet. Use Set Here in the ring menu.");
            return;
        }
        if (!MarriageVenues.homeAllowed(home.world())) {
            MarriageMessages.error(player, "That couple home is inside a pit, cinema or casino world.");
            return;
        }
        World world = Bukkit.getWorld(home.world());
        if (world == null) {
            MarriageMessages.error(player, "The home world is not loaded.");
            return;
        }
        if (!checkCooldown(player, "home", config().homeCooldownSeconds())) {
            return;
        }
        startCooldown(player, "home", config().homeCooldownSeconds());
        player.teleport(new Location(world, home.x(), home.y(), home.z(), home.yaw(), home.pitch()));
        player.setFallDistance(0.0f);
        MarriageSounds.play(player, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.7f, 1.0f);
    }

    // ------------------------------------------------------------------ divorce

    /**
     * Final divorce step from the ring dialog. The confirmation action runs a
     * tick later, so both sides are re-checked first: the actor must still be
     * online to be charged and stripped, and an online partner must still be
     * online before their ring is touched. An offline partner keeps theirs
     * until login; {@link #handleJoin} strips it then.
     */
    public void divorceNow(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        MarriageRecord record = requireMarriage(player);
        if (record == null) {
            return;
        }
        UUID partnerId = record.other(player.getUniqueId());
        String partnerName = record.otherName(player.getUniqueId());
        Player partner = partnerId == null ? null : Bukkit.getPlayer(partnerId);
        if (partner != null && !partner.isOnline()) {
            partner = null;
        }
        // Re-check immediately before the charged, destructive part.
        if (!player.isOnline()) {
            return;
        }
        long cost = config().divorceCostLong();
        PointsService points = points();
        if (!MarriageEconomy.canAfford(points, player.getUniqueId(), cost)
                || !MarriageEconomy.charge(points, player.getUniqueId(), cost, "Divorce fee")) {
            MarriageMessages.error(player, "You need " + cost + " points to divorce.");
            return;
        }

        store.remove(record.first(), record.second());
        plugin.scene().abort(record.first(), false);
        plugin.scene().abort(record.second(), false);

        if (items.stripWeddingRings(player)) {
            MarriageMessages.info(player, "Your ring crumbled to dust.");
        }
        if (partner != null && partner.isOnline()) {
            items.stripWeddingRings(partner);
            MarriageMessages.info(partner, player.getName() + " divorced you. The ring is dust.");
        }
        // An offline partner keeps their ring until login; handleJoin strips it
        // because the store no longer contains the marriage.
        MarriageMessages.info(player, "You are now divorced from " + partnerName + ".");
    }

    // --------------------------------------------------------------- lifecycle

    public void handleJoin(Player player) {
        // A pinged player who left before the ten-second task finished may still
        // be pink. Restore before any store/ring work drops the record.
        restoreWaypoint(player);
        if (!MarriagePvp.inBattlePit(player)) {
            // While the pit owns the session its saved inventory is the single
            // source of the ring; restoring a death copy here would duplicate
            // the ring that comes back when the session ends.
            restoreDeathRings(player);
        }
        MarriageRecord record = store.find(player.getUniqueId());
        if (record == null) {
            if (items.stripWeddingRings(player)) {
                MarriageMessages.info(player, "A stale wedding ring crumbled to dust.");
            }
            return;
        }

        String first = record.first().equals(player.getUniqueId())
                ? player.getName() : record.firstName();
        String second = record.second().equals(player.getUniqueId())
                ? player.getName() : record.secondName();
        if (!first.equals(record.firstName()) || !second.equals(record.secondName())) {
            record = record.withNames(first, second);
            store.put(record);
        }

        boolean repaired = ensureWeddingRing(player);
        if (repaired) {
            MarriageMessages.info(player, "Your wedding ring is back where it belongs.");
        }
        Player partner = Bukkit.getPlayer(record.other(player.getUniqueId()));
        if (partner != null) {
            MarriageMessages.info(player, partner.getName() + " is online.");
        }
    }

    public void handleQuit(Player player) {
        UUID id = player.getUniqueId();
        List<PendingProposal> involving = new ArrayList<>();
        for (PendingProposal proposal : proposals.values()) {
            if (proposal.involves(id)) {
                involving.add(proposal);
            }
        }
        for (PendingProposal proposal : involving) {
            // A quit is also a close: suppress the same pair so reconnecting
            // does not invite an instant re-prompt.
            blockReprompt(proposal);
            removeProposal(proposal);
        }
        cancelWarmup(player);
        // The quitting player may be the one whose locator bar is pink. Restore
        // the saved colour while they are still online, then drop the record.
        restoreWaypoint(player);
        plugin.scene().abort(player);
        // Kiss/travel/home cooldowns deliberately survive a relog: clearing
        // them on quit would make reconnecting a cooldown reset.
    }

    /**
     * Removes the bound ring from death drops so it can be restored on respawn.
     * In the Battle Pit the rescued copy is parked, not restored: {@link
     * #handleRespawn} and {@link #handleJoin} wait until the pit's pre-session
     * saved inventory is handed back, so the same ring cannot return twice.
     */
    public void handleDeath(PlayerDeathEvent event) {
        if (event.isCancelled()) {
            return;
        }
        Player player = event.getEntity();
        if (store.find(player.getUniqueId()) == null) {
            return;
        }
        List<ItemStack> saved = new ArrayList<>();
        if (event.getKeepInventory()) {
            collectRings(player, saved);
        } else {
            event.getDrops().removeIf(stack -> {
                if (items.isWeddingRing(stack)) {
                    saved.add(stack.clone());
                    return true;
                }
                return false;
            });
            // A ring hidden in a dropped shulker is still a ring: pull it out
            // of the drop so the respawn restore cannot duplicate it.
            for (ItemStack drop : event.getDrops()) {
                items.extractNestedWeddingRings(drop, saved);
            }
            // The ender chest survives death, so only the carried inventory,
            // offhand and crafting grid are stripped here.
            items.stripCarriedWeddingRings(player);
        }
        if (!saved.isEmpty()) {
            deathRings.put(player.getUniqueId(), saved);
        }
    }

    public void handleRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (!MarriagePvp.inBattlePit(player)) {
            // The pit keeps its own saved inventory and restores the ring when
            // the player leaves. Putting the death copy back now (before the
            // kit is rebuilt) would leave two copies once that inventory is
            // restored, so the parked copy waits for a non-pit respawn/join.
            restoreDeathRings(player);
        }
        ensureWeddingRing(player);
    }

    /** Bound rings are not droppable, ever. */
    public boolean protectsFromDrop(ItemStack stack) {
        return items.isWeddingRing(stack);
    }

    // ---------------------------------------------------- wedding scene bridge

    /** Kept for {@link WeddingScene}: the scene announces the marriage itself. */
    public void finishWedding(MarriageRecord record) {
        finishWedding(record, null);
    }

    public void finishWedding(MarriageRecord record, Player target) {
        if (record == null) {
            return;
        }
        Player first = Bukkit.getPlayer(record.first());
        Player second = Bukkit.getPlayer(record.second());
        if (first != null) {
            hearts(first);
            MarriageSounds.weddingBell(first);
        }
        if (second != null) {
            hearts(second);
            MarriageSounds.weddingBell(second);
        }
        if (config().weddingAnnounce()) {
            Bukkit.broadcast(Component.text("[Marriage] ", MarriageMessages.ACCENT)
                    .append(Component.text(record.firstName() + " and " + record.secondName()
                            + " are now married. The pub expects a round. ", NamedTextColor.LIGHT_PURPLE))
                    .append(Component.text("💍", NamedTextColor.GOLD)));
        }
        if (target != null) {
            MarriageMessages.info(target, "You are now married to "
                    + record.otherName(target.getUniqueId()) + ".");
        }
    }

    /** Kept for the ceremony's ring display. */
    public ItemStack createRing(String partnerName) {
        return items.createWeddingRing(partnerName, null, config().kissCooldownSeconds());
    }

    public ItemStack createEngagementRing() {
        return items.createEngagementRing();
    }

    public void shutdown() {
        for (BukkitTask task : new ArrayList<>(proposalTasks.values())) {
            task.cancel();
        }
        proposalTasks.clear();
        proposals.clear();
        for (Warmup warmup : warmups.values()) {
            if (warmup.task != null) {
                warmup.task.cancel();
            }
        }
        warmups.clear();
        for (Map.Entry<UUID, WaypointRestore> entry : new ArrayList<>(waypoints.entrySet())) {
            entry.getValue().cancel();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && player.isOnline()) {
                player.setWaypointColor(entry.getValue().colour);
            }
        }
        waypoints.clear();
        for (BukkitTask task : haloTasks) {
            task.cancel();
        }
        haloTasks.clear();
        for (ItemDisplay display : haloDisplays) {
            if (display.isValid()) {
                display.remove();
            }
        }
        haloDisplays.clear();
        plugin.scene().shutdown();
    }

    // ----------------------------------------------------------------- helpers

    /**
     * Repairs a missing or duplicated bound ring. The presence check covers the
     * inventory, offhand, 2x2 crafting grid, nested bundle/shulker contents and
     * ender chest so a stashed ring is not treated as missing. A ring left in a
     * normal chest is invisible to the server-side check and is outside this
     * auto-repair guarantee: the player would be issued a replacement, leaving
     * the chest copy in place.
     *
     * <p>During a live Battle Pit lease the live inventory is the creeper kit
     * and the pre-pit saved inventory owns the ring, so no repair is attempted;
     * only a ring bound to the wrong partner is stripped.</p>
     */
    private boolean ensureWeddingRing(Player player) {
        MarriageRecord record = store.find(player.getUniqueId());
        if (record == null) {
            items.stripWeddingRings(player);
            return false;
        }
        UUID partnerId = record.other(player.getUniqueId());
        if (partnerId == null) {
            return false;
        }
        boolean inBattlePit = MarriagePvp.inBattlePit(player);
        if (!inBattlePit) {
            // The pit owns the live kit and restores the pre-session inventory
            // later, so never hand a held ring into the temporary kit.
            recoverPendingRings(player);
            if (!items.pendingWeddingRings(player).isEmpty()) {
                // A ring is already held safe because both stores were full.
                // Do not mint another copy trying to "repair" the absence.
                items.stripWeddingRingsNotBoundTo(player, partnerId);
                return false;
            }
        }
        int inInventory = items.countWeddingRingsInInventory(player);
        int inEnderChest = items.countWeddingRingsInEnderChest(player);
        boolean bound = items.hasWeddingRingBoundTo(player, partnerId);
        if (!MarriageItems.shouldAutoRepair(inBattlePit, inInventory, inEnderChest, bound)) {
            if (inBattlePit) {
                // The pre-pit saved inventory owns the missing ring, so do not
                // issue a replacement that the kit would wipe. A ring bound to
                // someone else is still invalid and is the only thing stripped.
                items.stripWeddingRingsNotBoundTo(player, partnerId);
            }
            return false;
        }
        items.stripWeddingRings(player);
        return giveWeddingRing(player, record.otherName(player.getUniqueId()), partnerId);
    }

    /** Never drops the replacement: parks it in the player's PDC when both stores are full. */
    private boolean giveWeddingRing(Player player, String partnerName, UUID partnerId) {
        ItemStack ring = items.createWeddingRing(partnerName, partnerId,
                config().kissCooldownSeconds());
        if (items.give(player, ring)) {
            return true;
        }
        items.addPendingWeddingRing(player, ring);
        MarriageMessages.error(player, "Your inventory is full; the wedding ring stays safe until there is room.");
        return false;
    }

    private void recoverPendingRings(Player player) {
        List<ItemStack> pending = items.pendingWeddingRings(player);
        if (pending.isEmpty()) {
            return;
        }
        List<ItemStack> held = new ArrayList<>();
        boolean recovered = false;
        for (ItemStack stack : pending) {
            if (items.isWeddingRing(stack) && items.give(player, stack)) {
                recovered = true;
            } else {
                held.add(stack);
            }
        }
        if (held.isEmpty()) {
            items.clearPendingWeddingRings(player);
            if (recovered) {
                MarriageMessages.info(player, "Your held wedding ring is back where it belongs.");
            }
        } else {
            items.clearPendingWeddingRings(player);
            for (ItemStack stack : held) {
                items.addPendingWeddingRing(player, stack);
            }
            MarriageMessages.error(player, "Your inventory is still full; the wedding ring stays safe.");
        }
    }

    /** Writes the matching native cooldown onto the ring the player is holding. */
    private void applyRingCooldown(Player player, int seconds) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!items.isWeddingRing(hand)) {
            return;
        }
        MarriageItems.withUseCooldown(hand, seconds);
        player.getInventory().setItemInMainHand(hand);
    }

    private void collectRings(Player player, List<ItemStack> saved) {
        var inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (items.isWeddingRing(contents[slot])) {
                saved.add(contents[slot].clone());
                inventory.setItem(slot, null);
            }
        }
        if (items.isWeddingRing(inventory.getItemInOffHand())) {
            saved.add(inventory.getItemInOffHand().clone());
            inventory.setItemInOffHand(null);
        }
        var view = player.getOpenInventory();
        if (view.getType() == InventoryType.CRAFTING) {
            var grid = view.getTopInventory();
            int slots = Math.min(4, grid.getSize());
            for (int slot = 0; slot < slots; slot++) {
                ItemStack stack = grid.getItem(slot);
                if (items.isWeddingRing(stack)) {
                    saved.add(stack.clone());
                    grid.setItem(slot, null);
                }
            }
        }
    }

    /**
     * Puts the rings removed by {@link #handleDeath} back. The map entry is
     * consumed first, and each ring is skipped when another restore path (for
     * example a minigame kit rebuild) already returned the same bound ring, so
     * two paths can never leave the player holding two copies.
     */
    private void restoreDeathRings(Player player) {
        List<ItemStack> saved = deathRings.remove(player.getUniqueId());
        if (saved == null || saved.isEmpty()) {
            return;
        }
        boolean held = false;
        for (ItemStack stack : saved) {
            if (items.isWeddingRing(stack)) {
                UUID partnerId = items.weddingPartner(stack);
                if (partnerId != null && items.hasWeddingRingBoundTo(player, partnerId)) {
                    continue;
                }
            }
            if (!items.give(player, stack)) {
                items.addPendingWeddingRing(player, stack);
                held = true;
            }
        }
        if (held) {
            MarriageMessages.error(player, "Your inventory is full; a wedding ring stays safe until there is room.");
        }
    }

    private void spawnHalo(Player player) {
        Location centre = player.getLocation().add(0.0, 1.9, 0.0);
        if (centre.getWorld() == null) {
            return;
        }
        ItemDisplay display;
        try {
            display = centre.getWorld().spawn(centre, ItemDisplay.class, entity -> {
                entity.setItemStack(items.createWeddingRing(player.getName(), player.getUniqueId(), 0.0f));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                entity.setBillboard(Display.Billboard.FIXED);
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setGravity(false);
                entity.setSilent(true);
                entity.setViewRange(32.0f);
            });
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not spawn the wedding ring halo: "
                    + exception.getClass().getSimpleName() + ": " + exception.getMessage());
            return;
        }
        haloDisplays.add(display);
        final int[] ticks = {0};
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!display.isValid() || ticks[0] >= HALO_TICKS) {
                if (display.isValid()) {
                    display.remove();
                }
                haloDisplays.remove(display);
                if (task[0] != null) {
                    haloTasks.remove(task[0]);
                    task[0].cancel();
                }
                return;
            }
            float angle = ticks[0] * 0.22f;
            display.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(angle, 0.0f, 1.0f, 0.0f),
                    new Vector3f(0.8f, 0.8f, 0.8f), new AxisAngle4f()));
            ticks[0]++;
        }, 0L, 1L);
        haloTasks.add(task[0]);
    }

    private void scheduleExpiry(PendingProposal pending) {
        long delay = Math.max(1L, config().proposalTimeoutMillis() / 50L);
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            PendingProposal current = proposals.get(pending.key());
            if (current != pending) {
                return;
            }
            proposals.remove(pending.key());
            proposalTasks.remove(pending.key());
            blockReprompt(pending);
            Player target = Bukkit.getPlayer(pending.target());
            if (target != null) {
                target.closeDialog();
            }
            Player proposer = Bukkit.getPlayer(pending.proposer());
            if (proposer != null) {
                MarriageMessages.info(proposer, "The proposal expired. Nothing was used.");
            }
        }, delay);
        BukkitTask previous = proposalTasks.put(pending.key(), task);
        if (previous != null) {
            previous.cancel();
        }
    }

    /** A declined, closed or expired proposal suppresses the same pair for a while. */
    private void blockReprompt(PendingProposal pending) {
        long millis = config().proposalRepromptMillis();
        if (millis <= 0L) {
            return;
        }
        repromptBlockedUntil.put(pending.key(), System.currentTimeMillis() + millis);
    }

    private boolean checkProposalCooldown(Player proposer) {
        long remaining = cooldowns.remainingMillis(proposer.getUniqueId() + ":propose");
        if (remaining > 0L) {
            MarriageMessages.error(proposer, "Catch your breath before proposing again ("
                    + gg.guab.core.GuabMessages.seconds(remaining) + "s).");
            return false;
        }
        return true;
    }

    private void startProposalCooldown(Player proposer) {
        cooldowns.start(proposer.getUniqueId() + ":propose", config().proposalCooldownMillis());
    }

    private PendingProposal outgoing(UUID proposer, long now) {
        for (PendingProposal proposal : proposals.values()) {
            if (proposal.proposer().equals(proposer)
                    && !proposal.expired(now, config().proposalTimeoutMillis())) {
                return proposal;
            }
        }
        return null;
    }

    private PendingProposal liveProposal(UUID target, UUID proposer, long now) {
        if (target == null || proposer == null) {
            return null;
        }
        String key = PendingProposal.key(target, proposer);
        PendingProposal pending = proposals.get(key);
        if (pending == null) {
            return null;
        }
        if (pending.expired(now, config().proposalTimeoutMillis())) {
            removeProposal(pending);
            return null;
        }
        return pending;
    }

    private void removeProposal(PendingProposal pending) {
        if (pending == null) {
            return;
        }
        proposals.remove(pending.key(), pending);
        BukkitTask task = proposalTasks.remove(pending.key());
        if (task != null) {
            task.cancel();
        }
    }

    private MarriageConfig config() {
        return plugin.config();
    }

    private MarriageRecord requireMarriage(Player player) {
        MarriageRecord record = store.find(player.getUniqueId());
        if (record == null) {
            MarriageMessages.error(player, "You are not married.");
        }
        return record;
    }

    private Player onlinePartner(Player player, MarriageRecord record, String action) {
        Player partner = Bukkit.getPlayer(record.other(player.getUniqueId()));
        if (partner == null) {
            MarriageMessages.error(player, "Your partner must be online to " + action + ".");
        }
        return partner;
    }

    private boolean withinRange(Player player, Player partner, double range, String action) {
        if (!player.getWorld().equals(partner.getWorld())) {
            MarriageMessages.error(player, "You must be in the same world to " + action + ".");
            return false;
        }
        double distance = player.getLocation().distance(partner.getLocation());
        if (distance > range) {
            MarriageMessages.error(player, String.format(Locale.ROOT,
                    "Too far to %s (%.1f blocks; limit %.1f).", action, distance, range));
            return false;
        }
        return true;
    }

    private void hearts(Player player) {
        player.getWorld().spawnParticle(Particle.HEART,
                player.getLocation().add(0.0, 1.2, 0.0), 12, 0.5, 0.5, 0.5, 0.0);
    }

    private void burst(Location location) {
        if (location.getWorld() == null) {
            return;
        }
        location.getWorld().spawnParticle(Particle.HEART, location, 18, 0.35, 0.35, 0.35, 0.0);
    }

    PointsService points() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        if (registration == null) {
            if (!warnedNoPoints) {
                plugin.getLogger().warning("PointsService is not registered; marriage fees are free.");
                warnedNoPoints = true;
            }
            return null;
        }
        return registration.getProvider();
    }

    private boolean checkCooldown(Player player, String action, int seconds) {
        long remaining = cooldowns.remainingMillis(player.getUniqueId() + ":" + action);
        if (remaining > 0L) {
            MarriageMessages.error(player, "Wait " + gg.guab.core.GuabMessages.seconds(remaining) + "s.");
            return false;
        }
        return true;
    }

    private void startCooldown(Player player, String action, int seconds) {
        cooldowns.start(player.getUniqueId() + ":" + action, seconds * 1000L);
    }

    private void cancelWarmup(Player player) {
        Warmup warmup = warmups.remove(player.getUniqueId());
        if (warmup != null && warmup.task != null) {
            warmup.task.cancel();
        }
    }

    /**
     * Cancels a pending pink-waypoint timer and puts the saved colour back on
     * the player who owned it. Safe to call on quit, join and disable.
     */
    private void restoreWaypoint(Player player) {
        if (player == null) {
            return;
        }
        WaypointRestore restore = waypoints.remove(player.getUniqueId());
        if (restore == null) {
            return;
        }
        restore.cancel();
        if (player.isOnline()) {
            player.setWaypointColor(restore.colour);
        }
    }

    private static String formatLocation(Location location) {
        return location.getWorld().getName() + " " + String.format(Locale.ROOT, "%.1f, %.1f, %.1f",
                location.getX(), location.getY(), location.getZ());
    }

    private record PendingProposal(UUID proposer, String proposerName, UUID target,
                                   String targetName, long createdAt) {

        static String key(UUID target, UUID proposer) {
            return target + "|" + proposer;
        }

        String key() {
            return key(target, proposer);
        }

        boolean expired(long now, long timeoutMillis) {
            return now - createdAt >= timeoutMillis;
        }

        boolean involves(UUID player) {
            return proposer.equals(player) || target.equals(player);
        }
    }

    private static final class Warmup {
        private final Location from;
        private final UUID target;
        private BukkitTask task;

        private Warmup(Location from, UUID target) {
            this.from = from;
            this.target = target;
        }
    }

    private static final class WaypointRestore {
        private final Color colour;
        private final BukkitTask task;

        private WaypointRestore(Color colour, BukkitTask task) {
            this.colour = colour;
            this.task = task;
        }

        private void cancel() {
            if (task != null) {
                task.cancel();
            }
        }
    }
}
