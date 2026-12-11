package gg.guab.gambling;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.entity.LookAnchor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The physical blackjack table: a tuxedo mannequin dealer behind a curved
 * dark-oak and green-felt table, a card shoe, a seat hitbox, the live-hand
 * action dialog and the bet dialog. Every static entity is tagged,
 * non-persistent and rebuilt from scratch so a {@code /casino build} re-run can
 * never leave duplicates behind.
 */
public final class BlackjackDealer implements Listener {

    private final GuabGamblingPlugin plugin;
    private final Blackjack blackjack;
    private final BlackjackBetDialog betDialog;
    private final BlackjackActionDialog actionDialog;
    private final NamespacedKey tableKey;
    private final NamespacedKey dealerKey;
    private final NamespacedKey seatKey;

    private Mannequin dealer;
    private TextDisplay hologram;
    private ItemDisplay shoe;
    private final List<Interaction> seats = new ArrayList<>();
    private BukkitTask lookTask;
    private boolean spawning;

    public BlackjackDealer(GuabGamblingPlugin plugin, Blackjack blackjack, BlackjackBetDialog betDialog) {
        this.plugin = plugin;
        this.blackjack = blackjack;
        this.betDialog = betDialog;
        this.actionDialog = new BlackjackActionDialog(plugin, blackjack, betDialog);
        this.tableKey = new NamespacedKey(plugin, "blackjack_table");
        this.dealerKey = new NamespacedKey(plugin, "blackjack_dealer");
        this.seatKey = new NamespacedKey(plugin, "blackjack_seat");
    }

    public void start() {
        spawn();
    }

    public void stop() {
        if (lookTask != null) {
            lookTask.cancel();
            lookTask = null;
        }
        if (dealer != null && dealer.isValid()) {
            dealer.remove();
        }
        dealer = null;
        if (hologram != null && hologram.isValid()) {
            hologram.remove();
        }
        hologram = null;
        if (shoe != null && shoe.isValid()) {
            shoe.remove();
        }
        shoe = null;
        for (Interaction seat : seats) {
            if (seat.isValid()) {
                seat.remove();
            }
        }
        seats.clear();
        Location origin = origin();
        if (origin != null && origin.getWorld() != null) {
            sweepStatic(origin.getWorld());
        }
    }

    /** Removes any tagged table entity a lost reference missed. */
    private void sweepStatic(World world) {
        for (Entity entity : world.getEntities()) {
            if (entity.getPersistentDataContainer().has(tableKey, PersistentDataType.BYTE)) {
                entity.remove();
            }
        }
    }

    /** Rebuild the static table, e.g. after {@code /casino build --guides}. */
    public void reload() {
        stop();
        spawn();
    }

    public void refresh() {
        reload();
    }

    public void moveTo(Player player) {
        Location old = origin();
        stop();
        if (old != null) {
            plugin.venue().clearBlackjackTable(old);
        }
        Location location = player.getLocation();
        plugin.getConfig().set("blackjack.dealer.world", location.getWorld().getName());
        plugin.getConfig().set("blackjack.dealer.x", location.getX());
        plugin.getConfig().set("blackjack.dealer.y", location.getY());
        plugin.getConfig().set("blackjack.dealer.z", location.getZ());
        plugin.getConfig().set("blackjack.dealer.yaw", location.getYaw());
        plugin.saveConfig();
        plugin.venue().buildBlackjackTable();
        plugin.venue().placeBlackjackSign(false);
        spawn();
        if (plugin.table() != null) {
            plugin.table().rerenderAll();
        }
        player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.GOLD)
                .append(Component.text("Dealer and table moved here.", NamedTextColor.GRAY)));
    }

    private void spawn() {
        if (spawning) {
            return;
        }
        spawning = true;
        try {
            spawnNow();
        } finally {
            spawning = false;
        }
    }

    private void spawnNow() {
        if (lookTask != null) {
            lookTask.cancel();
        }
        Location location = origin();
        if (location == null || location.getWorld() == null) {
            return;
        }
        World world = location.getWorld();
        world.getChunkAt(location).load();
        removeOld(world);

        dealer = world.spawn(location, Mannequin.class, mannequin -> {
            mannequin.setProfile(profile());
            mannequin.setImmovable(true);
            mannequin.setGravity(false);
            mannequin.setSilent(true);
            mannequin.setInvulnerable(true);
            mannequin.setPersistent(false);
            mannequin.setRemoveWhenFarAway(false);
            mannequin.setCollidable(false);
            mannequin.setRotation(location.getYaw(), 0.0f);
            mannequin.customName(Component.text("Blackjack Dealer", NamedTextColor.GOLD));
            mannequin.setCustomNameVisible(true);
            mannequin.setDescription(Component.text("Right-click to take a seat · pays 3:2",
                    NamedTextColor.GRAY));
            dress(mannequin);
            mannequin.getPersistentDataContainer().set(dealerKey, PersistentDataType.BYTE, (byte) 1);
            mannequin.getPersistentDataContainer().set(tableKey, PersistentDataType.BYTE, (byte) 1);
        });

        hologram = world.spawn(location.clone().add(0, 2.35, 0), TextDisplay.class, display -> {
            display.text(Component.text("BLACKJACK", NamedTextColor.GOLD)
                    .append(Component.newline())
                    .append(Component.text("Right-click the dealer or seat to play", NamedTextColor.WHITE))
                    .append(Component.newline())
                    .append(Component.text("Pays 3:2 · dealer stands on 17", NamedTextColor.GRAY)));
            display.setBillboard(Display.Billboard.CENTER);
            display.setSeeThrough(false);
            display.setShadowed(true);
            display.setPersistent(false);
            display.setViewRange(1.0f);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
            display.getPersistentDataContainer().set(tableKey, PersistentDataType.BYTE, (byte) 1);
        });

        Location shoeLocation = worldLocation(TableGeometry.shoe());
        /* The shoe is a small upright stack of cards on the dealer's left. */
        shoe = world.spawn(shoeLocation, ItemDisplay.class, display -> {
            display.setItemStack(model(new ItemStack(Material.PAPER), "card_back"));
            display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            display.setBillboard(Display.Billboard.FIXED);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setPersistent(false);
            display.setViewRange(0.9f);
            display.setTransformation(new Transformation(
                    new Vector3f(),
                    new Quaternionf().rotateY((float) Math.toRadians(-location.getYaw())),
                    new Vector3f(0.9f, 0.9f, 0.9f), new Quaternionf()));
            display.getPersistentDataContainer().set(tableKey, PersistentDataType.BYTE, (byte) 1);
        });

        for (int index = 0; index < TableGeometry.SEATS; index++) {
            Location seatLocation = worldLocation(TableGeometry.seatFeet(index));
            if (seatLocation == null) {
                continue;
            }
            Interaction interaction = world.spawn(seatLocation, Interaction.class, entity -> {
                entity.setInteractionWidth(1.5f);
                entity.setInteractionHeight(2.0f);
                entity.setResponsive(true);
                entity.setPersistent(false);
                entity.getPersistentDataContainer().set(seatKey, PersistentDataType.BYTE, (byte) 1);
                entity.getPersistentDataContainer().set(tableKey, PersistentDataType.BYTE, (byte) 1);
            });
            seats.add(interaction);
        }

        lookTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::faceNearestPlayer, 10L, 10L);
    }

    private void faceNearestPlayer() {
        pruneLeases();
        if (dealer == null || !dealer.isValid()) {
            return;
        }
        Player nearest = null;
        double best = 8.0 * 8.0;
        for (Player player : dealer.getWorld().getPlayers()) {
            double distance = player.getLocation().distanceSquared(dealer.getLocation());
            if (distance < best) {
                best = distance;
                nearest = player;
            }
        }
        if (nearest == null) {
            dealer.setRotation(configYaw(), 0.0f);
            return;
        }
        dealer.lookAt(nearest.getX(), nearest.getY() + nearest.getEyeHeight(), nearest.getZ(), LookAnchor.EYES);
    }

    /**
     * Drops seat leases when a player walks away from the table. A live hand
     * keeps its lease until settle/timeout so walk-away hands stay suppressed;
     * a player who only opened the bet dialog loses it as soon as they leave.
     */
    private void pruneLeases() {
        CasinoTableLeases leases = plugin.leases();
        if (leases == null) {
            return;
        }
        for (UUID id : leases.held()) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()
                    || (!blackjack.hasHand(player) && !isSeated(player))) {
                leases.release(id);
            }
        }
        // A live hand always keeps the table lease; this also restores one that
        // was dropped by a world change or a core reload mid-hand.
        for (UUID id : blackjack.handPlayers()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                leases.hold(id);
            }
        }
    }

    private void dress(Mannequin mannequin) {
        EntityEquipment equipment = mannequin.getEquipment();
        if (equipment == null) {
            return;
        }
        equipment.setItemInMainHand(model(new ItemStack(Material.PAPER), "beer"), true);
        equipment.setItemInOffHand(model(new ItemStack(Material.PAPER), "chip_500"), true);
        if (hasConfiguredSkin()) {
            // A tuxedo skin replaces the fallback black suit; armour would hide it.
            return;
        }
        equipment.setChestplate(dyed(Material.LEATHER_CHESTPLATE, Color.fromRGB(24, 24, 28)), true);
        equipment.setLeggings(dyed(Material.LEATHER_LEGGINGS, Color.fromRGB(24, 24, 28)), true);
        equipment.setBoots(dyed(Material.LEATHER_BOOTS, Color.fromRGB(12, 12, 14)), true);
    }

    private ItemStack dyed(Material material, Color colour) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof LeatherArmorMeta leather) {
            leather.setColor(colour);
            stack.setItemMeta(leather);
        }
        return stack;
    }

    private boolean hasConfiguredSkin() {
        String value = plugin.getConfig().getString("blackjack.dealer.skin.value", "");
        return value != null && !value.isBlank();
    }

    private ResolvableProfile profile() {
        String value = plugin.getConfig().getString("blackjack.dealer.skin.value", "");
        if (value == null || value.isBlank()) {
            return Mannequin.defaultProfile();
        }
        String signature = plugin.getConfig().getString("blackjack.dealer.skin.signature", "");
        PlayerProfile profile = Bukkit.createProfile(UUID.randomUUID(), "GuabDealer");
        profile.setProperty(signature == null || signature.isBlank()
                ? new ProfileProperty("textures", value)
                : new ProfileProperty("textures", value, signature));
        return ResolvableProfile.resolvableProfile(profile);
    }

    /** The static item display on the felt that cards slide out of. */
    public Location shoeLocation() {
        return worldLocation(TableGeometry.shoe());
    }

    /** A local table-relative point as a world location. */
    public Location worldLocation(TableGeometry.Point local) {
        Location origin = origin();
        if (origin == null || origin.getWorld() == null) {
            return null;
        }
        TableGeometry.Point world = TableGeometry.rotate(local, origin.getYaw());
        return new Location(origin.getWorld(),
                origin.getX() + world.x(),
                origin.getY() + world.y(),
                origin.getZ() + world.z());
    }

    /** True while the player is close enough to the table for hotbar keys to act. */
    public boolean isSeated(Player player) {
        Location origin = origin();
        if (origin == null || player == null || player.getWorld() == null
                || !player.getWorld().equals(origin.getWorld())) {
            return false;
        }
        return player.getLocation().distanceSquared(origin) <= 7.0 * 7.0;
    }

    /**
     * True when the player is online in the configured casino world and close
     * enough to the dealer or a seat to use the table. New hands and every
     * live-hand action require this; /bj only seats an idle player.
     */
    public boolean isAtTable(Player player) {
        return player != null && player.isOnline() && isSeated(player);
    }

    /**
     * Walks a player to the centre seat, facing the dealer. A player already at
     * the table is left alone. Returns {@code false} without moving anyone when
     * the table world is unavailable or the teleport is refused.
     */
    public boolean seat(Player player) {
        if (player == null || !player.isOnline()) {
            return false;
        }
        if (isAtTable(player)) {
            return true;
        }
        Location origin = origin();
        Location seat = worldLocation(TableGeometry.seatFeet(0));
        if (origin == null || seat == null || seat.getWorld() == null) {
            error(player, "The blackjack table is unavailable right now.");
            return false;
        }
        seat.setDirection(origin.toVector().subtract(seat.toVector()));
        if (!player.teleport(seat)) {
            error(player, "Could not seat you at the blackjack table.");
            return false;
        }
        player.setFallDistance(0.0f);
        return true;
    }

    private void removeOld(World world) {
        for (Entity entity : world.getEntities()) {
            if (entity.getPersistentDataContainer().has(tableKey, PersistentDataType.BYTE)) {
                entity.remove();
            }
        }
        dealer = null;
        hologram = null;
        shoe = null;
        seats.clear();
    }

    /** The world the physical table lives in, whether or not it is loaded. */
    String tableWorldName() {
        return plugin.getConfig().getString("blackjack.dealer.world", "guab_casino");
    }

    public Location origin() {
        World world = Bukkit.getWorld(tableWorldName());
        if (world == null) {
            return null;
        }
        return new Location(world,
                plugin.getConfig().getDouble("blackjack.dealer.x", -5.5),
                plugin.getConfig().getDouble("blackjack.dealer.y", 65.0),
                plugin.getConfig().getDouble("blackjack.dealer.z", -13.0),
                configYaw(),
                0.0f);
    }

    private float configYaw() {
        return (float) plugin.getConfig().getDouble("blackjack.dealer.yaw", 0.0);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Entity clicked = event.getRightClicked();
        boolean isDealer = clicked instanceof Mannequin
                && clicked.getPersistentDataContainer().has(dealerKey, PersistentDataType.BYTE);
        boolean isSeat = clicked instanceof Interaction
                && clicked.getPersistentDataContainer().has(seatKey, PersistentDataType.BYTE);
        if (!isDealer && !isSeat) {
            return;
        }
        event.setCancelled(true);
        open(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(dealerKey, PersistentDataType.BYTE)) {
            event.setCancelled(true);
        }
    }

    /** Default right-click: the live-hand actions, or the compact bet dialog. */
    public void open(Player player) {
        if (!player.hasPermission("guab.casino.use")) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                    .append(Component.text("You need guab.casino.use to play blackjack.", NamedTextColor.GRAY)));
            return;
        }
        if (!plugin.getConfig().getBoolean("blackjack.enabled", true)) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                    .append(Component.text("Blackjack is closed.", NamedTextColor.GRAY)));
            return;
        }
        CasinoTableLeases leases = plugin.leases();
        if (leases != null && isAtTable(player)) {
            // Right-clicking the dealer or seat is taking a seat while standing
            // at the table. Idempotent, so re-seating never stacks leases.
            leases.hold(player.getUniqueId());
        }
        // The action dialog also owns the post-hand result screen (Deal again /
        // Change bet); only a player with neither a hand nor a stored result
        // gets the bet builder.
        if (blackjack.hasHand(player) || blackjack.result(player) != null) {
            boolean live = blackjack.hasHand(player);
            actionDialog.open(player);
            if (live) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING,
                        SoundCategory.PLAYERS, 0.5f, 1.2f);
            }
            return;
        }
        betDialog.open(player);
    }

    /** Called by the key listener after a successful action, for table feedback. */
    void chipSound(Player player) {
        player.playSound(player.getLocation(), "guab:chip_click", SoundCategory.PLAYERS, 0.45f, 1.1f);
    }

    private void error(Player player, String message) {
        player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.RED)
                .append(Component.text(message, NamedTextColor.GRAY)));
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        // Do not resolve origin() here: Bukkit may already hide the unloading
        // world, which would skip the cleanup and leave the look task running.
        if (!event.getWorld().getName().equals(tableWorldName())) {
            return;
        }
        stop();
        sweepStatic(event.getWorld());
    }

    /**
     * Non-persistent entities vanish with their chunk, so rebuild the table when
     * the casino chunk comes back without a dealer.
     */
    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Location origin = origin();
        if (origin == null || !event.getWorld().equals(origin.getWorld())) {
            return;
        }
        if (!event.getChunk().equals(origin.getChunk())) {
            return;
        }
        if (dealer == null || !dealer.isValid()) {
            spawn();
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (event.getWorld().getName().equals(tableWorldName())) {
            spawn();
        }
    }

    public String describe() {
        Location location = origin();
        if (location == null) {
            return "unplaced";
        }
        return location.getWorld().getName() + " " + String.format(Locale.ROOT, "%.1f %.1f %.1f",
                location.getX(), location.getY(), location.getZ());
    }

    static ItemStack model(ItemStack stack, String id) {
        if (stack == null || id == null || id.isBlank()) {
            return stack;
        }
        NamespacedKey key = NamespacedKey.fromString("guab:" + id);
        if (key == null) {
            return stack;
        }
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(key);
        stack.setItemMeta(meta);
        return stack;
    }
}
