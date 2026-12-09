# Spleens plugins — reference notes

This folder documents three **third-party** Paper plugins that run on the Guab
server. It is reference material only.

- Nothing here is built, shaded, packaged or deployed by this repository.
- The jars live on the server and are replaced by hand.
- No jars, decompiled sources or server configs are committed here; only these
  notes.
- Source material: the three jars, their embedded `plugin.yml`/`config.yml`, the
  live config snapshots, and decompilation with Procyon 0.6.0. Every class
  decompiled cleanly (no `javap` fallback was needed).

| Plugin | Version | Jar | Vault dependency | Data folder | One-line purpose |
|---|---|---|---|---|---|
| **SpleensUtils** | 1.0.0 | `SpleensUtils.jar` | `softdepend: [Vault]` | `plugins/SpleensUtils/` | Death blocks, player milk, parkour, roulette, baccarat, blackjack and the combined casino leaderboard |
| **SPlinko** | 1.0.0 | `SPlinko-1.0.0.jar` | `depend: [Vault]` | `plugins/SPlinko/` | Plinko boards where a ball drops through pegs into one of 11 multiplier slots |
| **SShop** | 1.0.0 | `SShop-1.0.0.jar` | `depend: [Vault]` | `plugins/SShop/` | 5-row chest-GUI shop that sells arbitrary items for Vault points |

Live install paths (server root):

```
plugins/SpleensUtils.jar
plugins/SPlinko-1.0.0.jar
plugins/SShop-1.0.0.jar
```

## How they integrate with this server

`GuabCore` registers the Vault economy service, backed by the 64-bit Guab points
ledger (`PointsService`). All three plugins resolve Vault through
`ServicesManager`; none of them keeps its own balance.

- Every prize, bet, charge and refund is therefore paid in **Guab points**.
- Vault's API is `double`, so amounts are exact only up to `2^53`
  (9,007,199,254,740,992). The ledger itself is `long`; a `double` round-trip can
  lose precision above that. In practice bets and prizes are far below it.
- SpleensUtils only starts roulette, baccarat and blackjack when the **Vault
  plugin** is present (it does not check the provider itself); SPlinko and SShop
  hard-depend on Vault.
- SpleensUtils' optional parkour reward and all casino payouts go through the
  same Vault economy.
- SShop sells the GuabMarriage Engagement Ring. Its exact entry is mirrored to
  `plugins/GuabMarriage/engagement-ring-shop.yml` by the op-only
  `/marriagering export`; GuabMarriage also refreshes the file on startup when
  it is missing or outdated. Restore that entry and run `/shop reload` if the
  shop is ever reset. See [SShop.md](SShop.md) for the full entry details.

## Deployment

These are **not** built from this repo and must not be added to the Gradle build.

- Replace them manually on the live server (PebbleHost), with the server stopped
  or immediately before a restart.
- Do not hot-swap the jars on a running server.
- Keep a copy of the previous jar for rollback.
- Their data folders (`plugins/SpleensUtils/`, `plugins/SPlinko/`,
  `plugins/SShop/`) and the Spleens configs are server state, not repo files.

## Do not modify

These plugins are owned by Spleens. Treat them as read-only:

- do not rebuild, patch, re-obfuscate or "fix" them;
- do not change their data or configs unless explicitly asked;
- roulette rigging (`rigging.enabled`/`rigging.threshold`, and the shared
  `autorig`/per-game thresholds) is intentional behaviour — documented here, not
  a bug to report;
- baccarat/SpleensUtils rigging behaviour is intentionally out of scope.

The per-plugin notes are in [SpleensUtils.md](SpleensUtils.md),
[SPlinko.md](SPlinko.md) and [SShop.md](SShop.md); the class listing is in
[class-index.md](class-index.md).
