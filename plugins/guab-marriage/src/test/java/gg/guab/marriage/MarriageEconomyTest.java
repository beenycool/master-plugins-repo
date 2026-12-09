package gg.guab.marriage;

import gg.guab.core.PointsService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarriageEconomyTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    @Test
    void affordableWeddingTakesExactlyTheFee() {
        FakePoints points = new FakePoints(300L);

        assertTrue(MarriageEconomy.canAfford(points, PLAYER, 250L));
        assertTrue(MarriageEconomy.charge(points, PLAYER, 250L));
        assertEquals(50L, points.get(PLAYER));
    }

    @Test
    void unaffordableWeddingLeavesTheBalanceUntouched() {
        FakePoints points = new FakePoints(100L);

        assertFalse(MarriageEconomy.canAfford(points, PLAYER, 250L));
        assertFalse(MarriageEconomy.charge(points, PLAYER, 250L));
        assertEquals(100L, points.get(PLAYER));
    }

    @Test
    void zeroCostAndMissingLedgerAreFree() {
        FakePoints points = new FakePoints(0L);

        assertTrue(MarriageEconomy.charge(points, PLAYER, 0L));
        assertTrue(MarriageEconomy.charge(null, PLAYER, 250L));
        assertTrue(MarriageEconomy.canAfford(null, PLAYER, 250L));
        assertEquals(0L, points.get(PLAYER));
    }

    @Test
    void feeLinesShowTheCostOnlyWhenCharged() {
        assertEquals("", MarriageEconomy.feeLine(0L));
        assertEquals("", MarriageEconomy.feeLine(-10L));
        assertEquals("Costs 250 points.", MarriageEconomy.feeLine(250L));
        assertEquals("Costs 250 points, paid by Steve.", MarriageEconomy.feeLine(250L, " Steve "));
        assertEquals("Costs 250 points, paid by you.", MarriageEconomy.feeLine(250L, "you"));
    }

    @Test
    void affordabilityLineOnlyAppearsWhenTheFeeIsShort() {
        FakePoints poor = new FakePoints(100L);
        FakePoints rich = new FakePoints(300L);

        assertEquals("", MarriageEconomy.affordabilityLine(rich, PLAYER, 250L, "You"));
        assertEquals("", MarriageEconomy.affordabilityLine(poor, PLAYER, 0L, "You"));
        assertEquals("You cannot afford the fee yet (100 of 250 points).",
                MarriageEconomy.affordabilityLine(poor, PLAYER, 250L, "You"));
        assertEquals("Steve cannot afford the fee yet (100 of 250 points).",
                MarriageEconomy.affordabilityLine(poor, PLAYER, 250L, "Steve"));
        assertEquals("You cannot afford the fee yet (0 of 250 points).",
                MarriageEconomy.affordabilityLine(rich, null, 250L, null));
        // A missing ledger degrades to free rather than blocking the wedding.
        assertEquals("", MarriageEconomy.affordabilityLine(null, null, 250L, null));
    }

    @Test
    void chargePassesTheLedgerReason() {
        FakePoints points = new FakePoints(1_000L);

        assertTrue(MarriageEconomy.charge(points, PLAYER, 250L, "Wedding fee"));

        assertEquals(List.of("Wedding fee"), points.reasons());
        assertEquals(750L, points.get(PLAYER));
    }

    private static final class FakePoints implements PointsService {

        private long balance;
        private final List<String> reasons = new ArrayList<>();

        private FakePoints(long balance) {
            this.balance = balance;
        }

        private List<String> reasons() {
            return List.copyOf(reasons);
        }

        @Override
        public long get(UUID player) {
            return balance;
        }

        @Override
        public void set(UUID player, long amount) {
            balance = Math.max(0L, amount);
        }

        @Override
        public long add(UUID player, long amount) {
            balance = Math.max(0L, balance + amount);
            return balance;
        }

        @Override
        public boolean take(UUID player, long amount) {
            return take(player, amount, null);
        }

        @Override
        public boolean take(UUID player, long amount, String reason) {
            if (amount <= 0L) {
                return true;
            }
            if (balance < amount) {
                return false;
            }
            balance -= amount;
            reasons.add(reason);
            return true;
        }

        @Override
        public List<Map.Entry<UUID, Long>> top(int limit) {
            return List.of(Map.entry(PLAYER, balance));
        }
    }
}
