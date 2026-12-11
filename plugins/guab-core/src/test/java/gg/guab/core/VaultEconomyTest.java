package gg.guab.core;

import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultEconomyTest {

    @Test
    void keepsLargeAmountsAsSixtyFourBitValues() {
        assertEquals(2_147_483_648L, VaultEconomy.toPoints(2_147_483_648.0));
        assertEquals(4_294_967_297L, VaultEconomy.toPoints(4_294_967_297.0));
        assertEquals(9_000_000_000_000_000L, VaultEconomy.toPoints(9_000_000_000_000_000.0));
        assertEquals(2_147_483_646L, VaultEconomy.toPoints(2_147_483_646.0));
        assertEquals(4_294_967_297L, VaultEconomy.toCredit(4_294_967_297.0));
    }

    @Test
    void rejectsNonPositiveAndNonFiniteAmounts() {
        for (double amount : new double[] { 0.0, -0.0, -1.0, -100.4, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            assertEquals(0L, VaultEconomy.toPoints(amount), "withdraw " + amount);
            assertEquals(0L, VaultEconomy.toCredit(amount), "deposit " + amount);
        }
    }

    @Test
    void wholeAmountsAreExactInBothDirections() {
        for (double amount : new double[] { 1.0, 7.0, 100.0, 99_999.0 }) {
            long expected = (long) amount;
            assertEquals(expected, VaultEconomy.toPoints(amount));
            assertEquals(expected, VaultEconomy.toCredit(amount));
        }
    }

    @Test
    void withdrawalsAndHasRoundFractionsUp() {
        assertEquals(101L, VaultEconomy.toPoints(100.4));
        assertEquals(105L, VaultEconomy.toPoints(104.58));
        assertEquals(1L, VaultEconomy.toPoints(0.01));
    }

    @Test
    void depositsRoundFractionsDown() {
        assertEquals(100L, VaultEconomy.toCredit(100.4));
        assertEquals(104L, VaultEconomy.toCredit(104.58));
        assertEquals(0L, VaultEconomy.toCredit(0.99));
    }

    @Test
    void fractionalWithdrawalChargesTheRoundedUpAmount() {
        FakePoints points = new FakePoints(100);
        VaultEconomy economy = new VaultEconomy(points);
        OfflinePlayer player = player(UUID.randomUUID());

        EconomyResponse refused = economy.withdrawPlayer(player, 100.4);
        assertEquals(EconomyResponse.ResponseType.FAILURE, refused.type);
        assertEquals(100L, points.get(null), "a 100.4 charge must not be rounded down to 100");

        FakePoints richer = new FakePoints(101);
        VaultEconomy economy2 = new VaultEconomy(richer);
        EconomyResponse charged = economy2.withdrawPlayer(player, 100.4);
        assertEquals(EconomyResponse.ResponseType.SUCCESS, charged.type);
        assertEquals(101.0, charged.amount);
        assertEquals(0L, richer.get(null));
    }

    @Test
    void hasUsesTheSameRoundedUpDebit() {
        FakePoints points = new FakePoints(100);
        VaultEconomy economy = new VaultEconomy(points);
        OfflinePlayer player = player(UUID.randomUUID());

        assertFalse(economy.has(player, 100.4));
        assertFalse(economy.has(player, 101.0));
        assertTrue(economy.has(player, 99.99));
        assertTrue(economy.has(player, 0.0), "a free purchase is always affordable");

        assertFalse(economy.has(player, -1.0));
        assertFalse(economy.has(player, Double.NaN));
        assertFalse(economy.has(player, Double.POSITIVE_INFINITY));
        assertFalse(economy.has(player, Double.NEGATIVE_INFINITY));
    }

    @Test
    void fractionalDepositCreditsTheRoundedDownAmount() {
        FakePoints points = new FakePoints(0);
        VaultEconomy economy = new VaultEconomy(points);
        OfflinePlayer player = player(UUID.randomUUID());

        EconomyResponse credited = economy.depositPlayer(player, 104.58);
        assertEquals(EconomyResponse.ResponseType.SUCCESS, credited.type);
        assertEquals(104.0, credited.amount);
        assertEquals(104L, points.get(null), "a 104.58 payout must not mint 105 points");

        EconomyResponse tooSmall = economy.depositPlayer(player, 0.99);
        assertEquals(EconomyResponse.ResponseType.FAILURE, tooSmall.type);
        assertEquals(104L, points.get(null));
    }

    @Test
    void wholeDepositsAndWithdrawalsStayExact() {
        FakePoints points = new FakePoints(500);
        VaultEconomy economy = new VaultEconomy(points);
        OfflinePlayer player = player(UUID.randomUUID());

        EconomyResponse withdrawn = economy.withdrawPlayer(player, 200.0);
        assertEquals(EconomyResponse.ResponseType.SUCCESS, withdrawn.type);
        assertEquals(200.0, withdrawn.amount);
        assertEquals(300L, points.get(null));

        EconomyResponse deposited = economy.depositPlayer(player, 200.0);
        assertEquals(EconomyResponse.ResponseType.SUCCESS, deposited.type);
        assertEquals(200.0, deposited.amount);
        assertEquals(500L, points.get(null));
    }

    @Test
    void invalidAmountsFailWithoutChangingTheBalance() {
        FakePoints points = new FakePoints(100);
        VaultEconomy economy = new VaultEconomy(points);
        OfflinePlayer player = player(UUID.randomUUID());

        for (double amount : new double[] { 0.0, -1.0, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            assertEquals(EconomyResponse.ResponseType.FAILURE,
                    economy.withdrawPlayer(player, amount).type, "withdraw " + amount);
            assertEquals(EconomyResponse.ResponseType.FAILURE,
                    economy.depositPlayer(player, amount).type, "deposit " + amount);
            assertEquals(100L, points.get(null), "balance after " + amount);
        }
    }

    @Test
    void fractionalDigitsReportsWholePoints() {
        assertEquals(0, new VaultEconomy(new FakePoints(0)).fractionalDigits());
    }

    private static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(),
                new Class<?>[] { OfflinePlayer.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> "tester";
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    case "toString" -> "tester";
                    default -> null;
                });
    }

    /** Minimal ledger stand-in; the bridge only needs get/add/take. */
    private static final class FakePoints implements PointsService {

        private long balance;

        private FakePoints(long balance) {
            this.balance = Math.max(0L, balance);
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
            if (amount <= 0L || balance < amount) {
                return false;
            }
            balance -= amount;
            return true;
        }

        @Override
        public List<Map.Entry<UUID, Long>> top(int limit) {
            return List.of();
        }
    }
}
