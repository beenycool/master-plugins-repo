# AGENTS.md

Working notes for coding agents in this repository. `README.md` is the
human-facing feature manual and `todo.md` tracks per-plugin progress; this file
covers orientation, commands, invariants and the live/server workflow.

## 1. What this is

A suite of small Paper plugins for the private **Guab** Minecraft server
(Paper `26.3`, Java 25). One plugin per feature, all sharing a points ledger,
stats, HUD and preferences from `guab-core`. The gameplay loop is:
minigames earn points → gambling risks them → items/blocks are the rewards.

## 2. Modules

| Module | Jar | Responsibility |
|---|---|---|
| `plugins/guab-core` | `guab-core` | Points ledger (`PointsService`), Vault economy bridge, stats, HUD/sidebar/tab/nametag, preferences, `ActivityService`, pack handshake, native `/guab` hub (`HubService`/`HubTile`), `/points`, `/hud`, `/guab`, `/guabcore` |
| `plugins/guab-blocks` | `guab-blocks` | Physical fake/jinx/swap traps, admin inspector |
| `plugins/guab-items` | `guab-items` | Pub, beer/drunk meter, quiz, Cloud Step/Gale Charge, Pub hub tile |
| `plugins/guab-gambling` | `guab-gambling` | Casino venue, felt-table blackjack, wagers, Casino hub tile |
| `plugins/guab-minigames` | `guab-minigames` | Desert Creeper PvP (`guab_creeper`), kits, kill plane, saved inventories, Creeper PvP hub tile |
| `plugins/guab-marriage` | `guab-marriage` | Item-only engagement/wedding rings, proposals, homes, divorce (only op `/marriagering`) |
| `plugins/guab-rickroll` | `guab-rickroll` | Rickroll block, cinema video, activity-based suppression |
| `plugins/guab-webconsole` | `guab-webconsole` | Token-protected HTTP command endpoint |

`guab-core` is the foundation. Every gameplay module depends on it;
`guab-webconsole` is standalone and does not. Some gameplay modules also
`softdepend` on Vault, MineGames or SShop. Do not duplicate ledger logic in a
feature plugin — resolve `PointsService` from Bukkit's `ServicesManager`
(`GuabCore` registers `PointsService`, `StatsService`, `HudChannel`,
`PlayerPreferencesStore`, `PackStatusService`, `ActivityService`, `ProfileService`
and `HubService`).

### ActivityService (cross-plugin state)

`gg.guab.core.ActivityService` is the only sanctioned way to ask "is this player
busy?" — never use metadata flags or world-name checks for new code.

```java
enum Activity { BATTLE_PIT, DARTS, CASINO_TABLE, CINEMA, WEDDING }
record ActivityFlags(boolean suppressPranks, boolean suppressRickroll,
    boolean suppressKillPlane, boolean overrideSpousePvp,
    boolean hideHudSidebar, boolean hideNametagPoints, String areaLabel)

ActivityLease lease(Plugin owner, UUID player, Activity activity, ActivityFlags flags);
boolean isActive(UUID player, Activity activity);
boolean busyElsewhere(UUID player, Activity activity);
ActivityFlags flags(UUID player);
boolean suppresses(UUID player, Predicate<ActivityFlags> flag);
void clear(Plugin owner);
```

Rules: the **activity owner** creates the lease (Creeper Pit on join, cinema
while a show plays, casino while seated at a table, wedding while the retained
scene runs) and closes it on every exit path (leave, quit, kick, reset, world
unload, plugin disable). Consumers only read. Leases are
idempotent; resolving the service must be null-safe for older core jars.
`busyElsewhere` is how an owner refuses entry while another venue already has
the player.

`DARTS` survives only as a legacy enum constant from the removed darts room; no
current plugin leases it, and no darts command, tile or permission should return.

### HUD config

`hud.areas.<world>` labels `%area%` and the first-visit arrival title, and
`hud.arrival.worlds` lists which worlds get that title/sound. A live
`ActivityFlags.areaLabel` wins over both; unlisted worlds fall back to
`hud.area.default`. Keep new venue worlds in both places.

### Hub (`/guab`, `/menu` and `/hub`)

The hub is **owned by `guab-core`**: `GuabCore/plugin.yml` declares `/guab`
(aliases `/menu` and `/hub`), `HubCommand` opens it, and `HubService` is
registered in the services manager. Do not redeclare `/guab` in a feature
plugin.

- The travel menu has four buttons: **Pub**, **Creeper PvP**, **Services** and
  **Spleens**. The **Casino** tile is retired with the venue: `guab-gambling`
  registers it only when `hub.tile: true`, so the default install has no casino
  button and no casino custom-click handling. Core owns Services and Spleens;
  the other plugins register their venue tile from `onEnable` and unregister it
  in `onDisable`.
- `HubTile` is an immutable record: id, order, icon/label/tooltip/visibility and
  a live status supplier. Ids are lower-case `[a-z0-9][a-z0-9._-]{0,47}`;
  duplicate ids from another plugin are rejected and every tile owned by a
  disabling plugin is dropped. The dialog caps at six visible tiles, so the
  four-button menu fits with room to spare.
- Tiles open **native dialogs**, not commands. The Pub and Spleens tiles are the
  only exceptions: they dispatch the third-party command because SShop and
  SpleensUtils expose no API. Core handlers use `HubAction.Core`; feature
  plugins use `HubAction.CustomClick` with their own `guab:` key and payload and
  listen for `PlayerCustomClickEvent`. `/guab <tile>` and a real button click
  share the same activation path, so never route a first-party tile through
  `performCommand`.
- Pub opens SShop's `/shop` **without teleporting**; Creeper joins/leaves the
  pit. The casino venue is closed to players (`event.enabled: false`, staff
  admin override only); blackjack is reached with `/blackjack`, which seats the
  player at the felt table. Live state
  belongs in the tile tooltip, not the label. The menu must not yank a player out
  of a live pit, blackjack hand, cinema show or wedding; the relevant button
  becomes Leave/Resume.
- The Spleens tile is the deliberate third-party bridge (SShop `/shop`,
  SpleensUtils `/sroulette open` and `/sparkour list`; Plinko help only for
  `splinko.admin`). The Pub tile's `/shop` hop is the other deliberate bridge
  now that beer buying is SShop-only. Do not use them as a template for new
  first-party tiles.
- **Services** opens one read-only **Profile** page (points, rank, combat
  counters, pub records and marriage status, fed by `ProfileService`) and
  **Settings**, with all eight toggles on one page (sidebar, tab, nametag,
  action bar, titles, sounds, rickroll motion, rickroll opt-out).
  Save applies immediately; keep labels in sync with `/hud` and `/settings`.
- All player-facing dialogs should use the public `GuabDialogs` builder in
  core, not a private copy of the Paper boilerplate.

### Creeper PvP arena and kit

- `creeper.biome` defaults to `desert`: the arena relocates its centre to a
  safe desert patch within the seed search, keeps an explicit anchor at that
  validated land centre, and prefers seeds within
  `creeper.max-height-variation` (15 blocks). Acceptance samples the **whole
  square** on a bounded sparse grid: 9×9 for borders up to 256 and 11×11 above
  (at most 121 samples), with the outermost samples inset one block; at least
  half the samples must be safe land. The limit is inclusive (15 passes, 16
  fails), and the value is clamped to **1–64**; missing, zero, negative or
  non-numeric input falls back or clamps. Existing marked arenas are kept even
  above the preference — the limit only drives new seed selection, and the log
  says so. `any` keeps the historical `0.5, 0.5`
  normal-terrain centre. The square border is clamped to **16–1024** blocks and
  defaults to **96**. `/pit status` reports the centre, biome, border and anchor.
- Creeper spawn eggs prime a charged creeper with a **1.5s fuse**
  (`creeper.fuse-ticks: 30`), not an instant blast; placed TNT stays credited
  with `creeper.tnt-fuse-ticks: 40`.
- Gamemodes are handled on join: Creative/Adventure/non-staff Spectator become
  **Survival** with flight off, and the original mode/flight is restored on every
  exit path (leave, kick, purge, auto-leave, quit, disable, reset). Staff in
  Spectator with `guab.battlepit.spectate` watch without fighter state, kit or
  combat. A fighter who changes mode is converted to a watcher (Spectator staff)
  or ejected on the next tick; do not let creative/spectator combat continue.
- Kit breakability is deliberate: sword and shield are **unbreakable**; armour,
  bow, crossbow, golden pickaxe and netherite axe are **breakable**. Enchants:
  sword Sharpness IV/Knockback I/Sweeping Edge II/Unbreaking II; armour
  Protection III on all four pieces (no Unbreaking, no Feather Falling); bow
  Power IV/Punch I/Flame/Unbreaking II; crossbow Quick Charge II/Multishot/
  Unbreaking II; pickaxe Efficiency III/Unbreaking II; axe Sharpness IV/
  Efficiency III/Unbreaking II. Do not restore the old level-V levels or make
  the armour/bow/pickaxe unbreakable again.

### Beer effects and status bar

- Every pint applies its style signature immediately: lager Speed I, stout
  Resistance I, ale Strength I, cider Jump Boost I, alcohol-free Regeneration I.
  `beer.effects.abv-scaling` scales duration 0.8×–1.4× around a 4% base.
- The tier ladder is Tipsy → Merry → Drunk → Wrecked → Absolutely Wetherspoons.
  Tiers refresh short slowness/entry effects; Drunk+ can leave a hangover
  (Nausea 10s, Weakness 10s, Slowness 5s) on wake/respawn; Wrecked+ gets an
  amber foot ring and a rare stumble, not constant blindness.
- The `Tipsy · 3.4u` pill persists everywhere while units remain when
  `beer.status-bar: true` (default). Battle Pit and Cinema own the action bar, so
  the pill is suppressed there. `beer.status-bar: false` restores the old
  tier-change/pub-only meter.
- Beer is **SShop-only** to buy: the Pub tile opens `/shop` without teleporting.
  The bar purchase menu, `/round`, Golden Round/rickroll contracts, milk and
  tap/shelf purchase paths are gone. `/beer` is information only
  (`list`, `stats`); keep `/pints`, the leaderboard/hologram, pub protection,
  bartender flavour and the quiz. Do not add a purchase command or a second shop
  in `guab-items`.
- Beer and blackjack debug logging has been removed. Do not add ad-hoc chat or
  log dumps back; use the existing message helpers and keep one line per event.

### Marriage is item-only

Players have **no marriage commands**. The only command is the op-only
`/marriagering` recovery tool (`give [player]`, `export`); do not reintroduce
player command surfaces.

- Engagement Ring: PDC `guabmarriage:engagement_ring`, sold by SShop. Right-click
  a player opens an Accept/Decline dialog (ring preview via `DialogBody.item`).
  Accept consumes the ring, charges `wedding.cost`, creates the marriage and
  gives both players a bound ring, a 4s halo and the bell.
- Bound Wedding Ring: PDC `guabmarriage:wedding_ring`, model `guab:wedding_ring`.
  Right-click partner = kiss (Regeneration I 4s, 30s cooldown); right-click air =
  3s stand-still teleport (60s cooldown); sneak+right-click = ping/home/divorce
  dialog. All buttons use `DialogAction.customClick`.
- Rings cannot be dropped, survive death, are repaired on join (inventory,
  offhand, ender chest), and are stripped if the partnership no longer exists.
  An offline partner's ring is cleaned on login after a divorce. Spouse PvP is
  peaceful except in `BATTLE_PIT` and `CINEMA`.
- Marriage has no hub tile. Its read-only status is a `ProfileService` section
  on the core Profile page (partner online/offline, wedding date, shared home,
  spouse-PvP state); it must not become a second command surface for rings.
- `/marriagering export` writes `plugins/GuabMarriage/engagement-ring-shop.yml`;
  the plugin also refreshes it on startup when missing/outdated.
- Config migration: `config-version: 2`, a missing or legacy `0`
  `teleport.warmup-seconds` becomes 3, and command-era keys (`gift.*`, `pvp.*`,
  `ring.cooldown-seconds`, `divorce.confirm-seconds`, etc.) are removed. Keep
  `MarriageConfigMigration` and its tests in sync with the shipped config.

## 3. Stack

- Java toolchain and `--release` 25; Gradle **9.8.2** wrapper, Kotlin DSL.
- `io.papermc.paper:paper-api:26.3.build.240-stable`, `compileOnly`.
- All modules are version `0.2.0`, group `gg.guab`.
- JUnit 5 (`junit-jupiter` 5.10.0) for unit tests; tests must run without a
  live server.
- No runtime libraries are shaded; only the Paper API at compile time.

## 4. Layout

```
plugins/<module>/
  build.gradle.kts
  src/main/java/gg/guab/<package>/
  src/main/resources/plugin.yml      # ${version} is expanded by Gradle
  src/main/resources/config.yml      # every key documented here
  src/test/java/...                  # pure-logic unit tests
pack/hud/                            # HUD font, item models, textures, sounds (generated)
pack/items/                          # minimal base assets committed to git
tools/                               # build/verify/pack scripts (Python + bash)
.github/workflows/ci.yml             # build + verify on PR/push
.github/workflows/deploy.yml         # publishes rolling `deploy-latest` release only
.env                                 # live credentials, gitignored, never commit
```

## 5. Commands

```bash
./gradlew build                      # compile + tests for every module
./gradlew test
./gradlew :plugins:guab-core:test
./gradlew :plugins:guab-marriage:test --tests '*MarriageConfigTest'
./gradlew build --offline --no-daemon   # works from the Gradle cache

bash tools/verify.sh                 # full repo verification (runs Gradle)
SKIP_BUILD=1 bash tools/verify.sh    # what CI runs after a build
python3 tools/check-docs.py          # non-fatal: README vs plugin.yml coverage

python3 tools/build-guab-hud-assets.py          # regenerate pack/hud assets
sudo python3 tools/build-guab-items-pack.py     # build both zips, print SHA-1s
sudo tools/build-rickroll-pack.sh <video.mp4>   # build the rickroll pack
python3 tools/trim-rickroll-pack.py --start 0 --duration 30 --out /tmp/rickroll.zip  # recut an installed pack
python3 tools/merge-sshop-beer.py --shop shop.yml --beers beer-shop.yml  # merge exported pints
```

`tools/verify.sh` checks shell/Python syntax, YAML, jar ↔ `plugin.yml` versions,
and the optional rickroll pack. Keep it green; CI runs it on every push.

## 6. Code conventions

- Package `gg.guab.<module>`; main class `<Module>Plugin`.
- `plugin.yml` must keep `version: '${version}'` and `api-version: '26.3'`;
  Gradle expands the version during `processResources`.
- Register commands and listeners in `onEnable`; cancel tasks and flush stores in
  `onDisable`.
- Use Paper's Dialog API for chest/dialog UIs. `GuabDialogs` (in
  `guab-core`) is the shared builder;
  `/guab` tiles must open native dialogs through `HubAction` and
  `PlayerCustomClickEvent`, not `performCommand`. The Pub and Spleens tiles are
  the deliberate command-bridge exceptions because SShop and SpleensUtils expose
  no API.
- Beer buying is **SShop-only**. Do not add a purchase command, bar menu,
  `/round`, Golden Round/rickroll contract or tap/shelf purchase path to
  `guab-items`; the Pub tile opens `/shop` instead. Keep `/beer` to information
  (`list`, `stats`) and leave drinking/effects in `guab-items`.
- Read config through typed `*Config` classes where they exist; put every new
  key in `config.yml` with a comment and sensible default.
- Unit-test pure logic (payout maths, parsing, stores) with JUnit; do not spin
  up a server or rely on Bukkit statics in tests.
- Prefer the Paper API and plain Java over new dependencies.
- Messages are player-facing British pub humour; keep the tone and use the
  existing message helpers rather than hardcoded prefixes. One line maximum per
  event — particles, sounds, displays and dialogs carry the rest. Never explain
  Java architecture to players.
- NPCs use `org.bukkit.entity.Mannequin`, not Villager. Dialogue/actions use the
  Paper Dialog API (`DialogBody.item`, `ActionButton`, `DialogAction.customClick`,
  `NumberRangeDialogInput`), not command buttons, unless a real command is the
  user-facing feature.
- Anything temporary (Mannequin, `ItemDisplay`, `TextDisplay`, `BlockDisplay`,
  attribute modifier, potion effect, boss bar, task) must be removed on hand
  end, leave, quit, world change/unload and plugin disable.

## 7. Economy invariants — do not regress

- `PointsService` is **64-bit**: `get/set/add/take/transfer/top` use `long`.
- `points.yml` stores longs and still loads old int values.
- `GuabPointsChangeEvent`, `PointsHistoryLog` and `/points` output use `long`.
- `add`/`take`/`transfer` have `String reason` overloads; the reason travels on
  `GuabPointsChangeEvent` and is persisted to
  `plugins/GuabCore/history/<uuid>.yml` (last 20 entries per player).
  `/points history` renders `+50  Battle Pit (kill)`.
- `VaultEconomy.toPoints` returns `long`; no `int` cast, no saturation cap, no
  `economy.max-withdraw` option.
- Vault itself is `double`: amounts are exact only up to `2^53`. The ledger can
  hold more; third-party Vault plugins cannot represent every `long`.
- The `below_name` scoreboard slot is an `int` in Minecraft; only that display
  clamps at `Integer.MAX_VALUE`. Sidebar, tab and `/points` use the full `long`.
- Never reintroduce int arithmetic or a withdrawal cap to "fix" overflow — the
  64-bit ledger is the fix. Large payouts used to wrap negative and eat stakes.

## 8. Resource packs

Two packs are stacked by the server:

- `guab-items.zip` — always on: 3D beer/card/chip items, wedding ring,
  dialog icons, HUD bitmap font, custom sounds.
- `rickroll.zip` — show-only, stacked on top: video frames, `rickroll.ogg`,
  `pack.properties`. It must not duplicate item/HUD assets.

Flow:

```bash
python3 tools/build-guab-hud-assets.py          # writes pack/hud
sudo python3 tools/build-guab-items-pack.py     # writes /tmp/guab-pack/*.zip, validates refs
```

Then copy both zips into the pack directory (`PACK_DIR` in `.env`, served at
`PACK_URL`) with a dated backup, and make `resource-pack-sha1` in the server's
`server.properties` equal the **exact SHA-1 of the new `guab-items.zip`**. The
rickroll plugin's `pack.properties` SHA-1 must match `rickroll.zip`. A mismatched
hash makes clients reject the pack (they silently play without textures).

The current show is a **30-second cut from the start of the one-minute video**
(song 0:19–0:49). `tools/trim-rickroll-pack.py --start 0 --duration 30` recuts
an installed pack when the source MP4 is unavailable; it renumbers frames,
trims the audio and writes matching `pack.properties`. `pack.file` is relative
(`resourcepack/rickroll.zip`) and `/rickroll verify` needs that local copy on the
game server; its summary is sent asynchronously, so RCON shows no output.

Show-pack declines get a spoiler-free, rate-limited `[Cinema]` reminder —
`[Cinema] The show pack was declined. Download it to watch the screen. [Download show pack]`.
Keep that wording free of the joke. The reminder
is gated by `pack.remind-on-decline: true` (default); `pack.decline-retries`
(default 2, clamped 0–5) and `pack.decline-retry-seconds` (default 10, clamped
1–60) drive automatic re-requests, and `pack.timeout-seconds` (default 180) ends
the wait with the fallback screen once the retries or timeout run out.

Media (`.mp4`, etc.) is gitignored and lives on the pack host.

## 9. Deployment (live server)

The live server is a **PebbleHost** Paper instance. Access details live in
`.env` at the repo root, which `.gitignore` excludes:

| Variable | Purpose |
|---|---|
| `PEBBLE_SFTP_HOST`, `PEBBLE_SFTP_PORT`, `PEBBLE_SFTP_USER`, `PEBBLE_SFTP_PASSWORD` | SFTP uploads |
| `RCON_HOST`, `RCON_PORT`, `RCON_PASSWORD` | console commands and restarts |
| `PACK_URL`, `PACK_DIR` | resource pack URL and served directory |

**Never commit `.env`, echo its values into logs, or paste secrets into a commit
message or `AGENTS.md`.** Treat SFTP and RCON passwords as rotating credentials.

Deploy flow:

1. `./gradlew build` (and `tools/verify.sh` if the change is broad).
2. Confirm a maintenance/restart window. Upload jars **while the server is
   stopped**, or immediately before the restart. Keep the previous file next to
   the new one as `*.jar.bak-YYYYMMDD` for rollback.
3. Restart from the PebbleHost panel (**Restart**, not Stop) or send `restart`
   over RCON. Paper's `/restart` runs the instance's `start.sh`, which writes
   PebbleHost's `.reboot` marker, so the container comes back by itself.
4. Verify: `plugins` lists every plugin, the log ends with `Done (...)`, and
   there are no `ClassNotFoundException` / `NoSuchMethodError` lines.

Rules:

- **Never hot-swap jars on a running server.** The JVM keeps already-loaded
  classes while newly referenced classes come from the replaced jar, which
  produces `ClassNotFoundException` / `NoSuchMethodError` (this happened before
  and needed a restart to clear).
- `stop` over RCON leaves the server offline; nothing auto-starts it. Prefer the
  panel's Restart button, or `restart` over RCON.
- Do not replace or edit the third-party plugins or their data unless asked:
  AxiomPaper, GrimAC, MineGames 1.0.6, SPlinko 1.0.0, SShop 1.0.0,
  SpleensUtils 1.0.0, VaultUnlocked 2.20.3, WorldEdit, spark, bStats, faststats.
- Baccarat/SpleensUtils rigging behaviour is intentionally out of scope; do not
  "fix" or document it as a bug.
- A jar swap only replaces the `guab-*` jars; worlds and plugin data survive.
- Darts is retired (removed live on 2026-12-10): the `guab_darts` world and
  `plugins/GuabItems/darts.yml` were backed up and deleted, and the live
  `GuabCore/config.yml` darts area/arrival entries were removed. Do not recreate
  the world or declare `/darts`; `Activity.DARTS` is a legacy enum constant only.
  If restoring an older backup, repeat the backup/delete and config cleanup.

### Spleens plugins (third-party)

Installed on the live server; owned by Spleens, not this repository. Use them
as-is and do not rebuild or patch them.

| Plugin | Version | Jar | Depends | What it does |
|---|---|---|---|---|
| SpleensUtils | 1.0.0 | `SpleensUtils.jar` | soft `Vault` | `/deathblock`, player milk, `/sparkour`, `/sroulette`, `/scasino` leaderboard, `/sblackjack` admin |
| SPlinko | 1.0.0 | `SPlinko-1.0.0.jar` | `Vault` | Plinko boards and balls, `/splinko` |
| SShop | 1.0.0 | `SShop-1.0.0.jar` | `Vault` | Chest-GUI shop, `/shop [edit|reload]` |

- Data and configs: `plugins/SpleensUtils/config.yml`,
  `plugins/SPlinko/config.yml`, `plugins/SShop/config.yml` and `shop.yml`.
- All three pay through Vault. `GuabCore` registers the Vault economy, so their
  prizes come out of the Guab points ledger (the Vault bridge is `double`, exact
  to 2^53).
- SpleensUtils has its own `/sparkour` parkour module. GuabMinigames' `/parkour`
  was removed; do not confuse the two or disable/delete the Spleens courses.
- SpleensUtils also ships roulette, baccarat and blackjack. The live config has
  `roulette: true` and `parkour: true`; GuabGambling owns the Guab casino build
  and its blackjack UI, so do not duplicate those features here.
- `roulette.rigging` (`enabled: true`, `threshold: 100000`) is intentional
  Spleens behaviour. Project rule: leave it alone and do not report it as a bug.
- SShop's Engagement Ring entry (`guabmarriage:engagement_ring` PDC,
  `guab:wedding_ring` model) is mirrored to
  `plugins/GuabMarriage/engagement-ring-shop.yml`. Run `/marriagering export`
  to rewrite it (the plugin also refreshes it on startup when missing/outdated);
  restore that entry and run `/shop reload` if the shop is ever reset.
- SShop is also the **only beer purchase surface**: the branded pints and the
  Baileys are `items.<slot>` entries in `plugins/SShop/shop.yml`, and the Pub
  tile opens `/shop`. Keep beer stock and prices there, not in
  `GuabItems/config.yml`. `/guabitems beerexport` writes
  `plugins/GuabItems/beer-shop.yml`; the separate
  `tools/merge-sshop-beer.py` merges those entries into the live `shop.yml`
  (timestamped backup, matched by brand PDC), then run `/shop reload`. The merge
  is a repo tool, not a plugin command and must not be presented as one.
- There is no separate Baccarat jar in `plugins/` right now; SpleensUtils also
  contains roulette/baccarat code. Check `plugins` before assuming a plugin
  exists.

Current live facts (verified 2026-12-10):

- Paper 26.3, `server-port=25565`, `max-players=20`, `online-mode=true`,
  `difficulty=easy`, `enable-command-block=false`.
- Worlds: `world`, `guab_casino`, `guab_cinema`, plus the disposable
  `guab_creeper` arena. `guab_darts` was deleted on 2026-12-10.
- Data lives in the PebbleHost server root (`plugins/`, `world*`,
  `server.properties`, `logs/latest.log`), not `/opt/guab-server`.
- `logs/latest.log` currently ends with `Done (10.595s)` from the 2026-12-11
  hardening deploy. If RCON refuses the connection, the instance is
  offline — start it from the panel first.
- `resource-pack-sha1` currently matches `guab-items.zip`
  (`9958af43e39a0fcc6c00aef86ff6d737f4b48090`); the live
  `plugins/GuabRickroll/pack.properties` SHA-1 matches the served `rickroll.zip`
  (`897571666a85d7de3a38b8ae740aad51e11efdf2`, 360 frames @ 12 fps, 30 s,
  cut from 0:00).
  Re-check both after any pack build.
- Latest deploy (2026-12-10) replaced six jars: core, items, gambling, marriage,
  minigames and rickroll. All uploaded jar MD5s matched the local builds;
  SpleensUtils, SPlinko and SShop hashes were unchanged. The items jar was then
  refreshed so the Pub tile opens `/shop` without teleporting
  (`guab-items-0.2.0.jar.bak-20261210-pub`), then the minigames jar was refreshed
  so all four Creeper armour pieces are Protection III and breakable
  (`guab-minigames-0.2.0.jar.bak-20261210-armour`), then the minigames and
  rickroll jars were refreshed again: armour is Protection III only (no
  Unbreaking/Feather Falling) and the show is the 30-second 0:00 recut
  (`guab-minigames-0.2.0.jar.bak-20261210-prot3only`,
  `guab-rickroll-0.2.0.jar.bak-20261210-show30`).
- Hardening deploy (2026-12-11): zero-sum kill reward (up to 50 from the victim's
  loss), crafting-grid save/restore and kit stripping, restock cap, bounty placer
  tracking, pit vitals restore, egg/TNT server cooldowns, smart outside exit and
  barrier floor, staff-only explicit rickroll shows, venue-safe couple homes,
  ring container scans, quiz two guesses, casino fire/bucket guards, blackjack
  table gates, Vault conservative rounding and webconsole hardening. Backups are
  `plugins/guab-*.jar.bak-20261211-harden`.
- Casino phase 1 is live: no `/guab` Casino tile (`hub.tile: false`), the venue
  gate is closed to players (`event.enabled: false`, staff admin entry remains),
  and blackjack still runs: `/blackjack` seats an idle player at the felt table.
  `/pit status` reports **border 96**; the arena centre stayed at
  `-287.5/-143.5`.
- SShop loaded **18 items**: the 16 branded pints in product slots 2–17, Wind
  Charge in 0 and the Engagement Ring in 1; decor preserved. `/shop reload`
  succeeds. The beer stock lives in `plugins/SShop/shop.yml`; `beer-shop.yml` is
  only the export from `/guabitems beerexport`.
- `/darts` and `/round` are unknown commands. The Creeper arena centre is
  dynamic: player-run `/pit reset`s have moved it between `32.5/480.5`,
  `-271.5/-15.5` and `1248.5/-1519.5`. The current world is kept on boot; never
  hardcode an anchor. The boot log reports the actual centre and variation.
- The live server root keeps a copy of the show pack at `resourcepack/rickroll.zip`
  (relative `pack.file`) so `/rickroll verify` can read it; the served copy is
  still `PACK_DIR/rickroll.zip` on the pack host.
- Live `GuabCore/config.yml` no longer contains `guab_darts`; old ignored keys
  in `GuabItems/config.yml` and `GuabGambling/config.yml` may still be present and
  can be pruned by hand.
- Backups: `plugins/*.jar.bak-20261210-gui`,
  `plugins/GuabCore/config.yml.bak-20261210-gui`,
  `plugins/SShop/shop.yml.bak-20261210-beer`,
  `server.properties.bak-20261210-pack`,
  `plugins/GuabRickroll/{config.yml,pack.properties}.bak-20261210-show30`, and
  the dated pack backups in `PACK_DIR` (`guab-items.zip.bak-20261210-beer`,
  `rickroll.zip.bak-20261210-pack`, `rickroll.zip.bak-20261210-show30`,
  `rickroll.zip.bak-20261210-show10`).
- 2026-12-11 hardening jars: `plugins/guab-{core,items,minigames,gambling,marriage,rickroll}-0.2.0.jar.bak-20261211-harden`.
- 2026-12-10 20:10 deploy backups: `guab-core-0.2.0.jar.bak-20261210-profilehub`,
  `guab-items-0.2.0.jar.bak-20261210-quiz`,
  `guab-minigames-0.2.0.jar.bak-20261210-border96`,
  `guab-gambling-0.2.0.jar.bak-20261210-casino-phase1`,
  `guab-rickroll-0.2.0.jar.bak-20261210-show0`,
  `GuabCore/config.yml.bak-20261210-hub4`,
  `GuabMinigames/config.yml.bak-20261210-border96`,
  `GuabRickroll/{config.yml,pack.properties}.bak-20261210-show0`,
  `GuabGambling/config.yml.bak-20261210-casino-phase1`, and the live server-root
  `resourcepack/rickroll.zip.bak-20261210-show10`.

## 10. This workstation / media host

`145.241.198.214` is the machine this repo usually lives on. It also runs:

- `guab-server-pack.service` — Python HTTP server for `PACK_DIR` on port 39002
  (the resource pack host). Leave it running.
- A **legacy Docker dev stack**: the `guab-mc` container on `:30565`
  (MOTD “Guab Parkour - dev”, ~3 GB heap), plus `guab-server-webhook.service`
  and `guab-server-deploy.timer`, which auto-deploy releases to that dev
  container. This is **not** the live server; stopping/removing it needs
  explicit approval.
- `/opt/guab-server/data` belongs to that old dev container, not to PebbleHost.

## 11. Verification expectations

Before committing:

```bash
./gradlew build
SKIP_BUILD=1 bash tools/verify.sh
```

CI (`.github/workflows/ci.yml`) runs the full build, then
`SKIP_BUILD=1 bash tools/verify.sh`, then the non-blocking docs check. The
deploy workflow only publishes a rolling `deploy-latest` release of the jars and
does not touch the live server. Add tests for new pure logic; keep existing
tests passing.

## 12. Gotchas

- Pack hash mismatch is the most common "my textures are broken" cause.
- `resource-pack-id` warnings on boot are cosmetic.
- SpleensUtils registers a duplicate `roulette.admin` permission; harmless.
- `/points` needs a player context when run from console; use `/points <player>`.
- PebbleHost SFTP occasionally drops a batch session mid-upload; confirm with
  `ls -l` and retry before assuming the file is wrong.
- The `below_name` display clamps at int max; everything else is 64-bit.
- Gradle works `--offline`; the pack builder may download brand images.
- Keep `todo.md` limited to server plugins; do not add non-plugin chores there.
- The marriage ceremony (`WeddingScene`, `PreviewPartner`, `WeddingVowDialog`)
  creates temporary displays/villagers and freezes players. It must clean up on
  disable and have a crash-safe restore for frozen players on join.
- Do not commit `build/`, `.env`, or media files.
- Marriage has no player commands; the only declared command is op-only
  `/marriagering`. Marriage status lives on the core Profile page, not a
  command surface.
- The Pub tile opens SShop's `/shop` without teleporting; do not rebuild a Guab
  bar purchase menu, `/round` or a flat brand wall. Beer stock and prices
  live in SShop's `shop.yml`, not in `GuabItems/config.yml`. `/guabitems
  beerexport` writes `GuabItems/beer-shop.yml`; the merge belongs to
  `tools/merge-sshop-beer.py`, never a plugin command.
- Blackjack live-hand actions are a dealer/seat dialog (**Hit**, **Stand**,
  **Double** when legal, **Close**; then **Deal again** / **Change bet** after a
  result), not felt HIT/STAND/DOUBLE holograms. Hotbar `1`/`2`/`3`/`9` remain
  shortcuts; do not reintroduce the holograms or a chest GUI.
- `WeddingScene`, `PreviewPartner` and `WeddingVowDialog` are retained but not
  reachable from the item-only flow; do not wire them up without a product
  decision.
- The `/guab` travel menu is owned by `guab-core`; do not reintroduce
  `GuabMenuCommand`, `GuabMenuDialog` or a feature-plugin `/guab` declaration.
  Register a `HubTile` instead and unregister it in `onDisable`.
- Clean up every display/Mannequin in `onDisable`; a missing cleanup leaves
  ghost cards, rings or villagers after `/reload`.

## 13. Where the truth lives

- `README.md` — features, commands, config keys, deploy and pack workflows.
- `todo.md` — per-plugin checklist and progress (manually maintained).
- `plugins/*/src/main/resources/plugin.yml` — authoritative command surface.
- `spleen/` — reference notes for the third-party Spleens plugins (not built here).
- `AGENTS.md` (this file) — agent workflow, invariants and server operations.
