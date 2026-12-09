package gg.guab.gambling;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Draws a live hand on the felt: real {@code guab:card_*} item displays that
 * slide out of the shoe, chip stacks in the betting circle, floating totals and
 * clickable HIT/STAND/DOUBLE tokens. Every entity belongs to exactly one hand
 * and is removed when the hand ends, the player leaves, the world unloads or
 * the plugin disables.
 */
public final class BlackjackTableView implements Listener {

    private static final int TOKEN_COUNT = 3;

    private final GuabGamblingPlugin plugin;
    private final Blackjack blackjack;
    private final BlackjackDealer dealer;
    private final NamespacedKey displayKey;
    private final NamespacedKey tokenKey;

    private final Map<UUID, HandView> views = new HashMap<>();
    private final Map<UUID, Token> tokens = new HashMap<>();

    public BlackjackTableView(GuabGamblingPlugin plugin, Blackjack blackjack, BlackjackDealer dealer) {
        this.plugin = plugin;
        this.blackjack = blackjack;
        this.dealer = dealer;
        this.displayKey = new NamespacedKey(plugin, "blackjack_display");
        this.tokenKey = new NamespacedKey(plugin, "blackjack_token");
    }

    /** Called on the main thread whenever the table state changes. */
    public void onViewChanged(Player player) {
        if (player == null) {
            return;
        }
        Blackjack.View view = blackjack.view(player);
        if (view == null) {
            clear(player.getUniqueId());
            return;
        }
        if (dealer.origin() == null) {
            return;
        }
        HandView hand = views.get(player.getUniqueId());
        if (hand == null) {
            TableSeats seats = plugin.seats();
            int seat = seats == null ? TableSeats.NO_SEAT : seats.seatFor(player.getUniqueId());
            if (seat == TableSeats.NO_SEAT) {
                // Every felt position is owned by another live hand; the start
                // gate refuses a fourth hand, so never overwrite an owner.
                return;
            }
            hand = new HandView(player.getUniqueId(), seat);
            views.put(player.getUniqueId(), hand);
            spawnTotals(hand);
            spawnTokens(hand);
        }
        syncCards(hand, hand.dealerCards, view.dealer(), TableGeometry::dealerCard);
        syncCards(hand, hand.playerCards, view.player(), TableGeometry::playerCard);
        if (hand.chipBet != view.bet() || hand.chips.stream().anyMatch(chip -> !chip.isValid())) {
            clearChips(hand);
            spawnChips(hand, view.bet());
        }
        if (hand.dealerTotal == null || !hand.dealerTotal.isValid()
                || hand.playerTotal == null || !hand.playerTotal.isValid()) {
            if (hand.dealerTotal != null && hand.dealerTotal.isValid()) {
                hand.dealerTotal.remove();
            }
            if (hand.playerTotal != null && hand.playerTotal.isValid()) {
                hand.playerTotal.remove();
            }
            spawnTotals(hand);
        }
        updateTotals(hand, view);
    }

    /** Re-place every live hand, e.g. after {@code /casino build} or a reload. */
    public void rerenderAll() {
        clearAll();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (blackjack.hasHand(player)) {
                onViewChanged(player);
            }
        }
    }

    public void stop() {
        clearAll();
    }

    private void syncCards(HandView hand, List<CardDisplay> displays,
                           List<Blackjack.CardView> cards, Slot slot) {
        for (int index = 0; index < cards.size(); index++) {
            Blackjack.CardView card = cards.get(index);
            if (index < displays.size()) {
                CardDisplay display = displays.get(index);
                if (!display.entity.isValid()) {
                    ItemDisplay replacement = spawnCard(hand.seat, index, card, slot);
                    if (replacement != null) {
                        display.entity = replacement;
                        display.hidden = card.hidden();
                    }
                    continue;
                }
                if (display.hidden && !card.hidden()) {
                    display.entity.setItemStack(cardStack(card));
                    display.hidden = false;
                }
                continue;
            }
            ItemDisplay entity = spawnCard(hand.seat, index, card, slot);
            if (entity != null) {
                displays.add(new CardDisplay(entity, card.hidden()));
            }
        }
    }

    private ItemDisplay spawnCard(int seat, int index, Blackjack.CardView card, Slot slot) {
        Location origin = dealer.origin();
        Location from = dealer.shoeLocation();
        Location to = dealer.worldLocation(slot.at(seat, index));
        if (origin == null || from == null || to == null || origin.getWorld() == null) {
            return null;
        }
        Location start = from.clone().add(0, index * 0.03, 0);
        float yaw = origin.getYaw();
        ItemDisplay display = origin.getWorld().spawn(start, ItemDisplay.class, entity -> {
            entity.setItemStack(cardStack(card));
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setPersistent(false);
            entity.setViewRange(1.0f);
            entity.setTeleportDuration(4);
            entity.setTransformation(new Transformation(
                    new Vector3f(),
                    new Quaternionf()
                            .rotateY((float) Math.toRadians(TableGeometry.cardYaw(yaw, seat) + 180.0))
                            .rotateX((float) Math.toRadians(-90.0)),
                    new Vector3f(TableGeometry.CARD_SCALE, TableGeometry.CARD_SCALE, 1.0f),
                    new Quaternionf()));
            entity.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte) 1);
        });
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (display.isValid()) {
                display.teleport(to);
            }
        });
        return display;
    }

    private void spawnChips(HandView hand, long bet) {
        hand.chipBet = bet;
        List<String> stack = CardModels.chipStack(bet);
        int index = 0;
        for (String model : stack) {
            Location at = dealer.worldLocation(TableGeometry.chips(hand.seat, index++));
            if (at == null || at.getWorld() == null) {
                continue;
            }
            ItemDisplay chip = at.getWorld().spawn(at, ItemDisplay.class, entity -> {
                entity.setItemStack(BlackjackDealer.model(new ItemStack(Material.PAPER), model));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                entity.setBillboard(Display.Billboard.FIXED);
                entity.setBrightness(new Display.Brightness(15, 15));
                entity.setPersistent(false);
                entity.setViewRange(0.9f);
                entity.setTransformation(new Transformation(
                        new Vector3f(),
                        new Quaternionf().rotateX((float) Math.toRadians(-90.0)),
                        new Vector3f(TableGeometry.CHIP_SCALE, TableGeometry.CHIP_SCALE, 0.5f),
                        new Quaternionf()));
                entity.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte) 1);
            });
            hand.chips.add(chip);
        }
    }

    private void clearChips(HandView hand) {
        for (ItemDisplay chip : hand.chips) {
            if (chip.isValid()) {
                chip.remove();
            }
        }
        hand.chips.clear();
    }

    private void spawnTotals(HandView hand) {
        hand.dealerTotal = spawnTotal(TableGeometry.dealerTotal(hand.seat));
        hand.playerTotal = spawnTotal(TableGeometry.playerTotal(hand.seat));
    }

    private TextDisplay spawnTotal(TableGeometry.Point point) {
        Location at = dealer.worldLocation(point);
        if (at == null || at.getWorld() == null) {
            return null;
        }
        return at.getWorld().spawn(at, TextDisplay.class, display -> {
            display.text(Component.text("…", NamedTextColor.GRAY));
            display.setBillboard(Display.Billboard.CENTER);
            display.setSeeThrough(false);
            display.setShadowed(true);
            display.setPersistent(false);
            display.setViewRange(0.8f);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(90, 0, 0, 0));
            display.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(),
                    new Vector3f(0.7f, 0.7f, 0.7f), new Quaternionf()));
            display.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    private void updateTotals(HandView hand, Blackjack.View view) {
        if (hand.dealerTotal != null && hand.dealerTotal.isValid()) {
            boolean hidden = view.dealer().stream().anyMatch(Blackjack.CardView::hidden);
            Component text = Component.text("Dealer: " + view.dealerTotal()
                    + (hidden ? " + ?" : ""), hidden ? NamedTextColor.GOLD : NamedTextColor.WHITE);
            hand.dealerTotal.text(text);
        }
        if (hand.playerTotal != null && hand.playerTotal.isValid()) {
            boolean bust = view.playerTotal() > 21;
            hand.playerTotal.text(Component.text("You: " + view.playerTotal(),
                    bust ? NamedTextColor.RED : NamedTextColor.WHITE));
        }
    }

    private void spawnTokens(HandView hand) {
        BlackjackControls.Action[] actions = {
                BlackjackControls.Action.HIT,
                BlackjackControls.Action.STAND,
                BlackjackControls.Action.DOUBLE
        };
        for (int index = 0; index < TOKEN_COUNT; index++) {
            BlackjackControls.Action action = actions[index];
            TableGeometry.Point point = TableGeometry.actionToken(hand.seat, index);
            Location at = dealer.worldLocation(point);
            if (at == null || at.getWorld() == null) {
                continue;
            }
            Interaction interaction = at.getWorld().spawn(at, Interaction.class, entity -> {
                entity.setInteractionWidth(0.42f);
                entity.setInteractionHeight(0.3f);
                entity.setResponsive(true);
                entity.setPersistent(false);
                entity.getPersistentDataContainer().set(tokenKey, PersistentDataType.BYTE, (byte) 1);
                entity.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte) 1);
            });
            TextDisplay label = at.getWorld().spawn(at.clone().add(0, 0.07, 0), TextDisplay.class, display -> {
                display.text(Component.text(
                        BlackjackControls.label(action, keyFor(action)), NamedTextColor.GOLD));
                display.setBillboard(Display.Billboard.CENTER);
                display.setSeeThrough(false);
                display.setShadowed(true);
                display.setPersistent(false);
                display.setViewRange(0.8f);
                display.setDefaultBackground(false);
                display.setBackgroundColor(Color.fromARGB(80, 0, 0, 0));
                display.setTransformation(new Transformation(
                        new Vector3f(), new Quaternionf(),
                        new Vector3f(0.55f, 0.55f, 0.55f), new Quaternionf()));
                display.getPersistentDataContainer().set(displayKey, PersistentDataType.BYTE, (byte) 1);
            });
            hand.tokenEntities.add(interaction);
            hand.tokenEntities.add(label);
            tokens.put(interaction.getUniqueId(), new Token(hand.owner, action));
        }
    }

    private int keyFor(BlackjackControls.Action action) {
        return switch (action) {
            case HIT -> plugin.getConfig().getInt("blackjack.table.keys.hit", 1);
            case STAND -> plugin.getConfig().getInt("blackjack.table.keys.stand", 2);
            case DOUBLE -> plugin.getConfig().getInt("blackjack.table.keys.double", 3);
            case AGAIN -> plugin.getConfig().getInt("blackjack.table.keys.again", 9);
        };
    }

    private void clear(UUID player) {
        HandView hand = views.remove(player);
        if (hand == null) {
            return;
        }
        for (CardDisplay display : hand.dealerCards) {
            if (display.entity != null && display.entity.isValid()) {
                display.entity.remove();
            }
        }
        for (CardDisplay display : hand.playerCards) {
            if (display.entity != null && display.entity.isValid()) {
                display.entity.remove();
            }
        }
        clearChips(hand);
        if (hand.dealerTotal != null && hand.dealerTotal.isValid()) {
            hand.dealerTotal.remove();
        }
        if (hand.playerTotal != null && hand.playerTotal.isValid()) {
            hand.playerTotal.remove();
        }
        for (Entity entity : hand.tokenEntities) {
            if (entity.isValid()) {
                entity.remove();
            }
            tokens.remove(entity.getUniqueId());
        }
        hand.tokenEntities.clear();
    }

    private void clearAll() {
        for (UUID player : new ArrayList<>(views.keySet())) {
            clear(player);
        }
        views.clear();
        tokens.clear();
    }

    /** Safety net: remove any orphaned display left by a lost reference. */
    private void sweep(World world) {
        if (world == null) {
            return;
        }
        for (Entity entity : world.getEntities()) {
            if (entity.getPersistentDataContainer().has(displayKey, PersistentDataType.BYTE)
                    || entity.getPersistentDataContainer().has(tokenKey, PersistentDataType.BYTE)) {
                entity.remove();
            }
        }
    }

    private void perform(Player player, BlackjackControls.Action action) {
        if (action == BlackjackControls.Action.HIT) {
            dealer.chipSound(player);
            blackjack.hit(player);
        } else if (action == BlackjackControls.Action.STAND) {
            dealer.chipSound(player);
            blackjack.stand(player);
        } else if (action == BlackjackControls.Action.DOUBLE) {
            Blackjack.View view = blackjack.view(player);
            if (view != null && view.canDouble() && !view.revealing()) {
                dealer.chipSound(player);
                blackjack.doubleDown(player);
            } else {
                player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.GRAY)
                        .append(Component.text("Double is only available on your first two cards.",
                                NamedTextColor.GRAY)));
            }
        } else if (action == BlackjackControls.Action.AGAIN) {
            if (blackjack.hasHand(player)) {
                player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.GRAY)
                        .append(Component.text("Finish this hand first.", NamedTextColor.GRAY)));
                return;
            }
            blackjack.start(player, blackjack.lastBet(player));
        }
    }

    private void handleToken(Player player, Entity clicked) {
        Token token = tokens.get(clicked.getUniqueId());
        if (token == null) {
            return;
        }
        if (!token.owner.equals(player.getUniqueId())) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.GRAY)
                    .append(Component.text("That is another player's hand.", NamedTextColor.GRAY)));
            return;
        }
        if (!blackjack.hasHand(player)) {
            player.sendMessage(Component.text("[Blackjack] ", NamedTextColor.GRAY)
                    .append(Component.text("No hand in play. Right-click the seat to bet.",
                            NamedTextColor.GRAY)));
            return;
        }
        perform(player, token.action);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTokenInteract(PlayerInteractEntityEvent event) {
        if (!tokens.containsKey(event.getRightClicked().getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            // Only the main hand may fire an action; swallow the off-hand
            // event so one click cannot run HIT/STAND twice.
            return;
        }
        handleToken(event.getPlayer(), event.getRightClicked());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTokenAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)
                || !tokens.containsKey(event.getEntity().getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        handleToken(player, event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onHotbar(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        if (!dealer.isSeated(player)) {
            return;
        }
        int key = event.getNewSlot() + 1;
        BlackjackControls.Action action = BlackjackControls.actionFor(key,
                keyFor(BlackjackControls.Action.HIT),
                keyFor(BlackjackControls.Action.STAND),
                keyFor(BlackjackControls.Action.DOUBLE),
                keyFor(BlackjackControls.Action.AGAIN));
        if (action == null) {
            return;
        }
        boolean hasHand = blackjack.hasHand(player);
        if (!hasHand) {
            // Only the re-deal key is captured when no hand is live, so hotbar
            // navigation near the table stays normal outside a hand.
            if (action != BlackjackControls.Action.AGAIN || blackjack.result(player) == null) {
                return;
            }
        }
        event.setCancelled(true);
        perform(player, action);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Location origin = dealer.origin();
        if (origin == null) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.getWorld().equals(origin.getWorld())) {
            clear(player.getUniqueId());
        } else if (blackjack.hasHand(player)) {
            onViewChanged(player);
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        String tableWorld = plugin.getConfig().getString("blackjack.dealer.world",
                plugin.config().worldName());
        if (!event.getWorld().getName().equals(tableWorld)) {
            return;
        }
        // Do not resolve dealer.origin() here: Bukkit may already hide the
        // unloading world, and the displays still have to go before it does.
        clearAll();
        sweep(event.getWorld());
    }

    private interface Slot {
        TableGeometry.Point at(int seat, int index);
    }

    private record Token(UUID owner, BlackjackControls.Action action) {
    }

    private static final class CardDisplay {
        private ItemDisplay entity;
        private boolean hidden;

        private CardDisplay(ItemDisplay entity, boolean hidden) {
            this.entity = entity;
            this.hidden = hidden;
        }
    }

    private static final class HandView {
        private final UUID owner;
        private final int seat;
        private final List<CardDisplay> dealerCards = new ArrayList<>();
        private final List<CardDisplay> playerCards = new ArrayList<>();
        private final List<ItemDisplay> chips = new ArrayList<>();
        private final List<Entity> tokenEntities = new ArrayList<>();
        private TextDisplay dealerTotal;
        private TextDisplay playerTotal;
        private long chipBet = -1L;

        private HandView(UUID owner, int seat) {
            this.owner = owner;
            this.seat = seat;
        }
    }

    private ItemStack cardStack(Blackjack.CardView card) {
        return BlackjackDealer.model(new ItemStack(Material.PAPER), CardModels.card(card));
    }
}
