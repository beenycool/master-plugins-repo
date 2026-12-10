# master-plugins-repo

> Top secret. Signed by mommy pgqn.

Small Paper plugins for the Guab Christmas server. Built for Paper `26.3` on Java 25, with one plugin per feature.

## Modules

| Module                   | Purpose                                            |
| ------------------------ | -------------------------------------------------- |
| `plugins/guab-core`      | Shared points ledger, stats, HUD, activity state and the native `/guab` hub |
| `plugins/guab-blocks`    | Physical fake pitfalls, attribute jinxes and swap traps |
| `plugins/guab-items`     | Pub, beer, darts, quiz, Gale Charge, Cloud Step and pub/darts hub tiles |
| `plugins/guab-rickroll`  | The rickroll block and cinema show                 |
| `plugins/guab-gambling`  | Casino venue, felt-table blackjack and wagers      |
| `plugins/guab-minigames` | Creeper PvP, kits, kill plane and saved inventories |
| `plugins/guab-marriage`  | Item-only engagement/wedding rings and couple homes |
| `plugins/guab-webconsole`| Token-protected HTTP command console              |

## Build

```bash
./gradlew build
```

Jars are written to `plugins/<module>/build/libs/`. Hub tiles/payloads/settings,
darts scoring/throws/slots, blackjack maths, seats and bet input, drunk-beer
effect/status rules and quiz rules, marriage rings/store and config migration,
creeper kit layout and arena scans, trap grouping, and the
points/HUD/preferences/activity helpers have unit tests; none of them needs a
live server:

```bash
./gradlew test
```

Run the repository checks (Gradle build/tests, shell/Python syntax, YAML,
jar and `plugin.yml` versions, and the optional rickroll pack) with:

```bash
tools/verify.sh
SKIP_BUILD=1 tools/verify.sh   # reuse the existing build
```

`tools/check-docs.py` is a separate, non-fatal docs check: it parses every
`plugin.yml` and reports command names, aliases and permissions that are not
mentioned in this README. It is intentionally not part of `tools/verify.sh`.

## Deploy

The live server is a PebbleHost Paper instance. There is no Docker or VM deploy
step; jars are uploaded over SFTP and the server is restarted from the panel or
over RCON.

Credentials live in `.env` at the repo root. `.gitignore` excludes it, so it is
never committed:

| Variable | Purpose |
|---|---|
| `PEBBLE_SFTP_HOST`, `PEBBLE_SFTP_PORT`, `PEBBLE_SFTP_USER`, `PEBBLE_SFTP_PASSWORD` | jar uploads |
| `RCON_HOST`, `RCON_PORT`, `RCON_PASSWORD` | console commands and restarts |
| `PACK_URL`, `PACK_DIR` | resource pack URL and the directory behind it |

1. Build and test:

   ```bash
   ./gradlew build
   ```

2. Upload the jars **while the server is stopped**, or during the restart
   window. Replacing a jar under a running server leaves the old classes loaded
   and produces `ClassNotFoundException` / `NoSuchMethodError` later:

   ```bash
   set -a; . ./.env; set +a
   export SSHPASS="$PEBBLE_SFTP_PASSWORD"
   sshpass -e sftp -P "$PEBBLE_SFTP_PORT" "$PEBBLE_SFTP_USER@$PEBBLE_SFTP_HOST" <<'EOF'
   cd plugins
   put plugins/guab-core/build/libs/guab-core-0.2.0.jar
   put plugins/guab-items/build/libs/guab-items-0.2.0.jar
   put plugins/guab-marriage/build/libs/guab-marriage-0.2.0.jar
   EOF
   ```

3. Restart from the PebbleHost panel (Restart, not Stop) or send `restart` over
   RCON. Paper's `/restart` runs the server's `start.sh`, which writes
   PebbleHost's `.reboot` marker, so the container comes back by itself.

4. Verify: `plugins` should list every plugin, the log should end with
   `Done (...)`, and `/points`, the casino and the points ledger should answer.

Keep the previous jars next to the new ones (`*.jar.bak-<date>`) so a bad build
can be rolled back by renaming files and restarting.

**CI**

`.github/workflows/ci.yml` runs on every pull request, every push to `main` and
manual dispatch. It builds and tests the whole suite, then runs
`SKIP_BUILD=1 bash tools/verify.sh`. `.github/workflows/deploy.yml` publishes a
rolling `deploy-latest` release of the jars; it does not touch the live server.

**Server details**

- PebbleHost SFTP and RCON endpoints are in `.env`
- Worlds, plugin data and configs live in the server root (`world*`, `plugins/`)
  and survive jar swaps
- Resource pack: `PACK_URL/guab-items.zip`; `resource-pack-sha1` in
  `server.properties` must match the served file after every pack change
- 20 slots; command blocks are disabled in `server.properties`
- Take a panel backup before risky world or plugin changes. To restore, stop the
  server, unpack the backup over the server root, then start it again.

## Rickroll

`GuabRickroll` marks blocks with `/rickroll setblock`. Stepping on one has a **5% chance** (`chance: 0.05`) of sending the player to a hidden cinema for the video and song. While it plays, the lyrics appear above the hotbar and a pink boss bar counts down the song. Use `/rickroll test` to rickroll yourself, or `/rickroll test <player>` as staff.

- **Commands.** `/rickroll setblock|remove|test [player]|stop [player|all]|stopall|pause|resume|status [player]|pack [player]|verify|reload`. `/rickroll stop` lets a victim end their own show without staff; `/rickroll status` shows the chance, cooldown, pack id/hash and the caller's opt-out/reduced-motion state. `/rickroll pack [player]` re-requests the pack, and `/rickroll verify` checks every frame model/texture, duration, SHA-1, sound event and the live screen.
- **Pause and opt-out.** `/rickroll pause` stops natural triggers while leaving `/rickroll test` available; `/rickroll resume` re-enables them. Players can use `/settings` (or `/hud rickroll on|off`) to opt out of natural triggers, and `/hud rickroll-motion on|off` for reduced motion, which keeps the film and lyrics but skips the camera dolly and flashing effects. Staff tests still work on opted-out players.
- **When it can fire.** Natural triggers are suppressed by the shared `ActivityService`: darts, casino tables, Creeper PvP and the cinema all hold a lease, so a player is left alone while any of them owns them. The cinema holds a `CINEMA` lease for the whole show, which also hides the HUD sidebar/nametag and stands the kill plane down. Spectators and creative players, the join/teleport grace period, the pause switch and the player's opt-out are separate checks. `trigger.ignore-worlds` is a deprecated fallback (empty by default); activity state is authoritative.
- **Pack handshake.** The server also serves `guab-items.zip`, so pack status events are UUID-scoped: only the UUID most recently requested for that player is accepted. Status events from the items pack are ignored instead of being mistaken for the rickroll pack.

### Building the video pack

Build a resource pack from your own mp4. Media stays on the VM and is never committed to git.

```bash
sudo tools/build-rickroll-pack.sh /opt/guab-server/media/rickroll.mp4
sudo systemctl restart guab-server-pack.service
```

The pack is served at `:39002/rickroll.zip`. Its `pack.properties` passes the frame count, fps, duration and SHA-1 to the plugin. Send `rickroll reload` and `rickroll verify` over RCON (credentials in `.env`) after the service restarts.

**Current pack:** a 60-second cut starting at 0:19 (the first lyric), at 12 fps and 192x108, about 7.6 MB.

**How it stays small**

- All frames share one 256-color palette, so colors don't flicker between frames.
- Duplicate frames reuse a single texture.
- PNGs are losslessly recompressed with `oxipng` or `advpng`.
- The source is archived as AV1, but the pack uses PNG frames because Minecraft item textures can't be AV1.

Tune the output with `COLORS` and `DITHER`. `DITHER=none` gives a smaller, sharper result but can show banding on gradients.

## Prank blocks

`GuabBlocks` provides physical fake pitfalls, attribute jinxes and silent swap
traps. Staff stand on a block and tag it with
`/guabblocks add <fake|jinx|swap> [radius]`; the other subcommands are
`remove [world] <x> <y> <z>`, `info`, `inspect`, `test [player]`,
`set <chance|delay|cooldown|effect|duration|amplifier|sound> <value>`,
`list [page]`, `tp [world] <x> <y> <z>` and `reload`.

- **Fake pitfalls** crack for a few ticks, then the floor visibly drops away and
  restores after `fake.restore-delay-ticks`. Fake blocks accept a radius
  (`1` = one block, `2` = 3×3, `3` = 5×5); adjacent tagged blocks on the same Y
  layer open as one group, capped by `fake.max-group-blocks`. Open traps restore
  on disable when `fake.restore-on-disable` is true.
- **Jinxes** are short attribute twists rather than potion icons: `shrink`
  (scale 1.0 → 0.45), `giant` (1.0 → 1.55), `frost` (slippery friction) and
  `trip` (no step-up plus a touch of slowness for the configured amplifier). A
  single post-effect flash sells the hit. The old `potion.effects` list is no
  longer read; `blocks.yml` `effect:` values still map legacy potion names.
- **Swap** finds a safe, distant player and silently trades the two positions
  after a portal swirl wind-up. Vehicles, mid-air players and anyone in an
  activity are excluded, and no-partner attempts stay silent so the prank is not
  spoiled.
- `/guabblocks inspect` toggles colour-coded markers (orange fake, purple jinx,
  cyan swap) and right-click opens the block editor.
- Per-player and per-block cooldowns stop a trap firing twice while someone
  stands still. `guab.blocks.bypass` makes a player immune.

The full key list is in `GuabBlocks/config.yml`: `fake.*` (chance, crack/restore
timings, sounds, `max-group-blocks`, `restore-on-disable`), `jinx.*` (types,
duration range, slowness amplifier, post effect), `swap.*` (cooldown, exclude
radius, wind-up), `inspect.*` (range, refresh) and `cooldowns.*`.

## Points

`GuabCore` owns the shared wallet.

- Your balance appears in the sidebar, the tab-list header and under your nametag, refreshed every second.
- Point gains and losses play a short pickup/bass sound and a green `+50` / red `-25` action bar; rapid changes are netted over a quarter second so a bet and its payout read as one result.
- Action-bar messages share a priority stack (`critical` > `timer` > `points` > `meter` > `hint` > `ambient`), so a kill flash or blackjack timer can interrupt a hint and the hint returns when it expires instead of leaving a blank bar.
- `ActivityService` is the cross-plugin "is this player busy?" ledger. Darts, the battle pit, casino seats and the cinema hold leases; consumers use them to suppress pranks, rickrolls, the kill plane, spouse PvP and HUD sections without world-name checks.
- The tab header supports `%area%`: a live activity label (or a venue's context label) wins, then `hud.areas.<world>` (`Casino`, `Darts`, `Cinema` by default), then `hud.area.default`. Worlds in `hud.arrival.worlds` get a first-visit title and chime. The sidebar and nametag balance hide while spectating or while an activity asks for a quiet HUD (the cinema, for example).
- Points lines carry a small coin icon from the Guab bitmap font (`guab:hud`). Set `hud.font-icons: false` in `GuabCore/config.yml` to fall back to plain text if the resource pack is not installed.
- `/points` (aliases `/guabpoints`, `/bal`, `/balance`) shows your balance with your rank and the points gained or lost this session. `/points top [count]` and `/top [count]` (aliases `/pointstop`, `/pointleaderboard`) show the leaderboard; the count is clamped to 1–20 and tab completion offers 5/10/15/20.
- `/points history [player]` lists recent changes newest-first with the time, amount, reason and before/after balance, e.g. `+50  Battle Pit (kill)`. The last 20 entries per player persist to `plugins/GuabCore/history/<uuid>.yml`, so history survives restarts. Looking at another player's history needs `guab.points.others`.
- `/points pay <player> <amount>` sends your own points to an online or known player. It refuses self-payments, non-positive amounts and overdrafts, and needs `guab.points.pay`.
- Staff with `guab.points.admin` can use `/points set|add|take <player> <amount>` and `/points reset <player|all>`. A reset first shows a 30-second `[Confirm]`/`[Cancel]` prompt instead of wiping a balance immediately.
- Every staff mutation, payment and reset is written to the server log with an `[audit]` prefix, including the actor and the before/after balance.
- `/guabcore save|status|reload` (alias `/gcore`) needs `guab.core.admin`. `save` flushes points, stats, player preferences and points history immediately; `status` reports the ledger, stat player count, save interval, HUD state and Vault; `reload` reapplies dynamic config and restarts the save timer. HUD `enabled` and `update-ticks` changes still need a restart; sidebar lines, tab text, area/arrival labels and welcome messages apply on reload.
- `/hud` (alias `/sidebar`) with no arguments still flips the sidebar. `/hud [sidebar|tab|nametag|sounds|actionbar|titles|rickroll-motion|rickroll] [on|off|toggle]` toggles one HUD or feedback channel; `/settings` (aliases `/prefs`, `/preferences`) opens the eight-toggle settings dialog; `/settings summary` prints the old clickable summary. The `/guab` Settings tile opens the same dialog. Preferences are stored per player and survive relogs.
- Hiding the sidebar leaves the nametag balance in place. `rickroll` opts out of natural rickrolls and `rickroll-motion` enables reduced motion; both default to off.
- `/stats [player]` (aliases `/tracker`, `/records`) shows deaths, void deaths, kills and rickrolls, and `/stats top [metric] [count]` shows a leaderboard (count tab completion offers 5/10/15/20, clamped to 1–20). Your own stats need `guab.stats.use`; other players and leaderboards need `guab.stats.others`.
- `/spawn` (aliases `/sp`, `/lobby`) teleports to the configured spawn; `/guab` (aliases `/menu`, `/hub`) opens the hub. Spawn needs `guab.spawn.use`; the hub needs `guab.menu.use`.
- Joining is quiet for returning players: only a first-time player sees the one-line welcome (with points and a clickable `/guab` hint). There is no join balance dump, `[Open menu]`/`[Settings]` row or `[Enter casino]` button.
- Balances are stored in `plugins/GuabCore/points.yml`, flushed every minute and on shutdown.
- If Vault is installed, GuabCore registers the ledger as the server's Vault economy, so third-party plugins spend Guab points directly.
- Balances are stored as 64-bit integers end to end (`points.yml`, commands, HUD, events, history and the Vault bridge), so large payouts no longer wrap at the 32-bit boundary. Vault itself uses `double`, so values are exact up to 2^53; the ledger can hold more, but third-party plugins that speak Vault cannot represent every 64-bit value.

## Guab hub

`GuabCore` owns `/guab` (aliases `/menu`, `/hub`). It opens a native dialog with up to nine tiles: **Pub**, **Casino**, **Creeper PvP**, **Darts**, **Marriage**, **Spleens**, **Points**, **Stats** and **Settings**. Core owns Spleens, Points, Stats and Settings; `guab-items` registers Pub/Darts, `guab-gambling` Casino, `guab-minigames` Creeper PvP and `guab-marriage` Marriage through the shared `HubService`. A disabled plugin simply drops its tile instead of leaving a dead button.

- **Native actions.** Each tile resolves its own label, icon, tooltip and live status line for the player opening the hub, then opens its native dialog (or joins/leaves Creeper PvP). Tiles do not run commands; feature plugins handle their own custom-click keys and payloads.
- **Spleens.** The Spleens tile links the third-party plugins: **Shop** (`/shop`, including the Engagement Ring), **Roulette** (`/sroulette open`), **Parkour** (`/sparkour list`) and **Plinko help** for `splinko.admin`; the Plinko/baccarat/roulette boards themselves stay physical in the casino.
- **Settings.** The Settings tile has eight boolean toggles — sidebar, tab list, nametag points, sounds, action bar, arrival titles, rickroll reduced motion and rickroll opt-out — with Save and Cancel. Saving applies the preferences immediately.
- **Shortcuts.** `/guab <tile>` jumps straight to a tile and tab completion lists the visible ids (`pub`, `casino`, `creeper`, `darts`, `marriage`, `spleens`, `points`, `stats`, `settings`). The whole hub needs `guab.menu.use`.
- **Read-only pages.** Points shows balance, rank and the top three; Stats shows the four shared counters; Marriage shows partner, wedding date, shared home and spouse-PvP state. Ring actions stay on the wedding ring items.

## Casino event

The casino is a walk-in venue for the one-night event. `GuabGambling` builds it and MineGames powers it.

### Setup

1. The pinned dependencies (`VaultUnlocked 2.20.3` and `MineGames 1.0.6`) are
   already installed in `plugins/` on the live server. Nothing to reinstall when
   you swap the Guab jars.

2. In game as an op, build the venue and check the hooks:

   ```
   /casino build             # creates the guab_casino world and paints the station pads
   /casino build --guides    # same rebuild, with the setup commands written on the station signs
   /casino status            # admin-only: confirms MineGames, Vault and the points ledger are hooked up
   ```

   `/casino build` **preserves** the hand-built Wetherspoons footprint (`x -24..-16`, `z -16..-10`); it does not create the pub. On a fresh world the pub must be built manually or restored from a snapshot, and the command's output says `pub area preserved`. Without `--guides` the finished venue shows clean station labels; rebuild without the flag to hide the setup text again.

3. Stand on each pad below and run its create command.
4. Open the event with `/casino open`, or set `event.enabled: true` under `GuabGambling` and run `/casino reload`.

`/casino open` and `/casino close` are admin-only; they flip and save
`event.enabled`, reload the plugin and broadcast the change. `/casino close`
blocks new blackjack hands and the dealer, but hands already in play can still
hit, stand or double and settle normally. `/casino status` is also admin-only
and reports the world, event, blackjack GUI, active hands, dealer, MineGames,
Vault and the points ledger.

Players then walk in with `/casino` (alias `/gcasino`). `/casino leave` (alias `/casino exit`)
closes any open menu and returns them to `venue.exit-*`, or the default world
spawn when that is blank. The venue blocks non-admin building and cancels
damage and hunger.

### Station pads

All pads are in the `guab_casino` world at `y=65` (relative to `0, 64, 0`).

| Station  | Pad color | Stand at                                  | Command                  |
| -------- | --------- | ----------------------------------------- | ------------------------ |
| Slots    | Lime      | `19 65 -10`, `19 65 -5`, `19 65 0`        | `/slotsadmin create 3 1` |
| Mines    | Blue      | `19 65 7` (on the beacon)                 | `/minegameadmin create`  |
| Chicken  | Yellow    | `-15 65 12`                               | `/chickenadmin create 7` |
| Fights   | Orange    | `-15 65 0` (arena origin)                 | `/fightadmin create 9 2` |
| Dice     | n/a       | Anywhere                                  | `/dice`                  |

### Blackjack

The blackjack table is a physical felt table in the casino hall, with a **Mannequin** dealer behind it (`-5.5, 65, -13` by default, outside the pub). The table seats three. Right-click the dealer or a seat to sit down and open the compact **bet dialog** (or reopen a live hand): a **Bet: N points** slider, an optional exact-bet field, **Last bet**, **Min**, **All in** and **Deal**. New hands need the event open and the player at the table; another activity always wins.

- **The felt.** Cards use generated `guab:card_*` models and slide out of the shoe; chips stack on the felt per seat; red/black suits and a real card back are drawn; dealer/player totals float beside each hand. Live hands show clickable **HIT / STAND / DOUBLE** felt tokens labelled with their hotbar key.
- **Bet entry.** The slider renders `Bet: 1,000 points` and stops at **2^24**, the largest integer a float represents exactly. Type a bigger or precise stake in the exact field (`1,000` is accepted); a typed bet overrides the slider and is validated against the minimum, maximum and live balance instead of being silently clamped. Deal re-checks the table and balance, and a rejected bet stays in the field so it can be corrected.
- **Hotbar.** While seated, keys **1 = hit**, **2 = stand**, **3 = double** and **9 = deal again** (configurable in `blackjack.table.keys`; set a key to `0` to disable it). A token click and its hotbar key do the same action.
- **Chest fallback.** `/bj gui` (also `/bj menu`, `/bj table`) opens the optional 54-slot chest table with bet/table/result screens. It is never opened by default, and `blackjack.gui.enabled: false` removes it.
- **Commands.** `/blackjack <bet>` (aliases `/bj`, `/21`) deals a hand, and `/bj again [bet]` repeats your last bet without retyping it. `/bj hit`, `/bj stand`, `/bj double` and `/bj history` play it out from chat. `/new` has been removed; use `/bj again`.
- **Rules.** Blackjack pays 3:2 (`blackjack-payout: 1.5`), the dealer stands on 17, the shoe uses six decks, the minimum is 10 points and there is no maximum by default. Hands auto-stand after `blackjack.timeout-seconds` (120 seconds); a disconnect settles the hand.
- **Venue signs.** `/casino build` writes clean station labels. `/casino build --guides` adds the setup commands to the signs (including the blackjack sign beside the dealer); rebuild without it to hide them again.
- Staff move the dealer and table to their current position with `/blackjack setdealer` (also `/bj setdealer`).

If the plugin is disabled or redeployed while hands are in play, `Blackjack.stop()` refunds each active stake (including a doubled stake) before clearing the table, so a deploy cannot eat a player's points.

### Chicken

Players bet on red, blue, gold or green, then either cash out at the live multiplier or ride the lightning for the 4.6× colour bonus. The 7×7 board has 10 black (dead) tiles, so the chance of landing on the chosen colour is **39/196 ≈ 19.9%**. The chicken's multiplier climbs as it walks and golden pickups add to it, so cashing out early is a real choice rather than a flat refund. Winners are paid even if they disconnect before the round resolves.

If the chicken sticks at `1.00×`, set `multiplier-increase-per-second: 0.03` and `pickup-multiplier: 0.25` in `plugins/MineGames/config.yml`, then run `/minegames reload` (or restart the server).

### Wetherspoons

A small Wetherspoons pub sits in the north-west corner of the casino hall (`x -24..-16`, `z -16..-10`). A **Mannequin bartender** stands behind the bar with a pint in his off hand; he watches the nearest customer, cannot be hurt or pushed, and right-clicks open the **two-step bar dialog**. Page one is four taps — **Draught lagers**, **Stouts, ales & cider**, **Specials & milk**, **Rounds & contracts** — plus a **Same again** button after your first order. Pick a tap, then a pint; each page carries 3D previews and prices. Shift-right-click a barrel for a quick random **1-point house pint**, or run `/beer` / right-click a menu shelf to open the same dialog.

The pub is a **hand-built structure**. `/casino build` leaves its footprint untouched, but it does not recreate the walls, bar, shelves, dartboard or tap, so a fresh world needs the pub restored from a snapshot or rebuilt by hand.

The menu has **16 branded pints** across six styles: Lager, Stout, Ale, Cider, Alcohol-Free and the lethal **Baileys and Lime**. Every pint carries its own real brand name and matching bottle/can picture in the inventory — Stella, Guinness, Carling, Peroni, Strongbow and the rest — instead of all saying just “Beer”. Each style still has its own ABV, price, flavour lines and potion effects. Beer stacks to **64 per brand**. Drinking is a real 26.3 `CONSUMABLE` component with the full gulp animation; right-clicking a barrel, shelf or dealer no longer drinks the pint in your hand by accident. Old tagged pints are migrated to their branded item the first time they are used or when the player logs in.

Staff can hand out stacks with `/guabitems give <player> beer 64` (alias `/gi give`), a specific brand with `/guabitems give <player> beer:stella 64`, or a style with `/guabitems give <player> beer:stout 64` (styles pick a random brand).

The item textures live in `guab-items.zip` on the pack host (`:39002`) and are applied as the server resource pack; the server stacks `rickroll.zip` on top, so beer and HUD assets stay available during a show without being duplicated into the rickroll pack. The branded pint textures are real product photos from Open Food Facts (CC BY-SA 3.0) where a clean cutout exists, the Baileys bottle is a public-domain Wikimedia Commons photo, and the dartboard face is Wikimedia Commons' unlabelled dartboard (CC BY-SA 3.0). Brands whose OFF photo is a scene shot, plus the generic house pint, are drawn procedurally so they still look like a clean 3D pint.

The same packs also carry the HUD bitmap font (`assets/guab/font/hud.json` plus `assets/guab/textures/font/hud.png`), the generated card/chip/UI/dart/milk/wedding-ring item models, and thirteen custom sound events (including the `guab:wedding_bell` peal). Regenerate those source assets deterministically with:

```bash
python3 tools/build-guab-hud-assets.py
```

That writes the font PNG, generated item models and the thirteen OGG files under `pack/hud/`. It needs Pillow, numpy and ffmpeg. Then rebuild the packs with:

```bash
sudo tools/build-guab-items-pack.py
```

It copies the HUD assets into the guab-items zip, merges the custom sound events into `assets/guab/sounds.json` without removing the `guab:rickroll` entry, and validates that every referenced OGG exists. It writes `/tmp/guab-pack/guab-items.zip` and `/tmp/guab-pack/rickroll.zip` and prints their SHA-1 values. Copy them into `/opt/guab-server/resourcepack/`, update `resource-pack-sha1` in `data/server.properties` and `sha1` in `data/plugins/GuabRickroll/pack.properties`, then restart Paper. Run this after `tools/build-rickroll-pack.sh`, because the rickroll script recreates the base zip.

Beer items use generated 3D models: each 4-pixel row of the 64×64 texture becomes a 1-unit-tall cuboid following the alpha silhouette, with 1.5–4 units of depth, label art wrapped around the sides, and full GUI/hand/ground display transforms. The builder flood-fills photo backgrounds with tolerance, keeps the largest connected component, pads/crops the subject, and falls back to a brand-coloured procedural can/bottle (or a drawn house pint) when a photo has no usable cutout. Only the guab-items pack carries the generic `guab:beer` pint, every brand model/texture and the generated card/chip/UI/milk/dart/wedding-ring assets; the rickroll pack is frames + audio only and stacks on top. Item→model and texture→PNG references, coordinates (0–16) and UVs (0–16) are validated before zipping, and sorted JSON plus fixed ZIP timestamps keep hashes reproducible. Pass `--preview DIR` for flat depth-offset previews.

**Pub features**

- **Weighted drunk meter** — every pint contributes real alcohol units based on ABV and volume. They decay over the configured window (15 minutes by default), and every pint immediately applies its style signature: **lager Speed I**, **stout Resistance I**, **ale Strength I**, **cider Jump Boost I** and **alcohol-free Regeneration I**. `beer.effects.abv-scaling` stretches or shortens the duration by brand strength (0.8×–1.4×, base 4%). The tier ladder is `Tipsy → Merry → Drunk → Wrecked → Absolutely Wetherspoons`: refreshed slowness and short entry effects replace constant blindness, while Wrecked and Absolutely Wetherspoons get an amber ring at the feet and a rare stumble instead of taking the room away. Waking from a bed or respawning after Drunk+ applies a short **hangover** (Nausea 10s, Weakness 10s, Slowness 5s). Effects step down as the meter drops and disappear when you sober up; milk clears the meter and every pub effect immediately.
- **Tipsy pill** — a compact `Tipsy · 3.4u` pill stays above the hotbar everywhere when the meter is at Tipsy or above; below that it reads `Buzz · 2.4u` (or hides under 0.5u) while there are units in the meter, including outside the pub. With `beer.status-bar: true` (the default) it refreshes every second; set it to `false` for the old tier-change/pub-only behaviour. Battle Pit, Darts and the Cinema own the action bar, so the pill is suppressed there and returns when the activity ends.
- **Tactile pour** — a 3D pint lands on the bar counter with bubbles and one pour sound, then clinks into your hand. Remote orders (outside the pub or with the bypass) skip the counter and arrive immediately; if you disconnect mid-pour the charge is refunded. A purchase shows one action-bar toast, not a second chat scroll.
- **Happy Hour** — staff can run `/pub happyhour <minutes|off>`. Pints are half price, drinks contribute double units and quiz prizes are doubled for the duration.
- **Pints leaderboard** — lifetime pints and units are saved to `pints.yml`, `/pints [top|units]` lists them with clickable **Top pints** / **Top units** buttons, and a hologram above the bar shows the top three plus total pints served.
- **Milestones** — the 1st, 10th, 25th, 50th and 100th lifetime pint each pay a one-off points reward.
- **`/round [beer]`** — buys that brand (or a random brand from a style) for everyone within 14 blocks of the pub centre. It first posts a **cost preview** with clickable **Confirm** / **Cancel** buttons and a 30-second expiry; no points are taken until `/round confirm`. The default house round stays 1 point each.
- **`/beer`** (aliases `/pint`, `/spoons`) — opens the dialog menu; `/beer list` shows every branded pint with clickable buy buttons, `/beer buy <beer> [amount]`, `/beer milk`, `/beer stats` and `/beer again [amount]` (repeat your last order, optionally with a new amount).
- **`/pub happyhour <minutes|off>`** — starts or stops the pub-wide Happy Hour: half-price pints, double drunk units and doubled quiz prizes. Needs `guab.pub.quiz.admin` or `guab.pub.admin`.
- **Golden Round** — a 500-point social purchase in the bar menu: every eligible player online gets a house pint, with fireworks and a server-wide announcement.
- **Rickroll contract** — a 1,500-point purchase in the bar menu that hires a rickroll on another online player, respecting a five-minute buyer cooldown and the rickroll plugin's own opt-outs.
- **Milk** — sold from the bar menu for 5 points. It is only available when `beer.milk.enabled` is true, needs `guab.pub.use`, refuses spectators and players who are already sober, and is blocked outside the pub unless the player has `guab.pub.menu.remote`. Drinking it clears the drunk meter and the nausea/slowness effects, so you can sober up without waiting.
- **Pub setup commands** — staff with `guab.items.admin` can use `/guabitems tapinfo` (tap block and radius), `/guabitems status` (pub centre, tap, board, shelves and worlds), and `/guabitems shelf <add|remove>` while looking at a shelf block.
- **Baileys and Lime** — a 3-point cursed cocktail, menu-only and deliberately excluded from the random house tap. Drinking it runs a 1.5-second sequence: the Baileys curdles, the screen inverts, a lightning bolt lands, then you drop dead with a custom death message. It still counts as a pint on the leaderboard.
- **Gale Charge and Cloud Step** — the tagged gadget items. **Gale Charge** launches you along your look direction, shoves nearby players away and softens your landing; **Cloud Step** (the old jump feather) banks three mid-air jumps, spends one per fresh jump press while airborne (up to nine banked) and grants four seconds of fall-damage immunity. Staff hand them out with `/guabitems give <player> <wind_charge|cloud_step> [amount]`.
- **Pub quiz** — every 10 minutes (or `/quiz`) a question goes out in chat; the first correct answer wins 100 points.
- **Beer menu shelves** — right-click a shelf to open the dialog menu; left-click still refuses to let anyone take the display bottles. The shelves are stocked with persistent branded `ItemDisplay` bottles, so the bar looks like a real back bar; set `pub.menu.shelf-displays: false` to keep them empty.
- **Carpet** — the pack overrides `red_carpet` with the Wetherspoons-style pattern, so the pub rug and the casino aisles share it.

### Darts

The pub dartboard is the **entrance** to the dedicated `guab_darts` room. Right-click it (or run `/darts`, alias `/dart`) and pick **101, 301 or 501** (default **101**). You are teleported to a physical railed oche and handed a custom **thrown Dart** item — the old bow-and-arrow kit is gone. Right-click to throw a low-gravity projectile with a visible dart display; it pins into the board and a floating label (`T20`, `BULL 50`, `BUST`, `CHECKOUT`, `MISS`) drifts up. Scoring uses the real board geometry.

**How to play:** right-click the pub board, pick a leg, then right-click the dart to throw. Each visit is three darts. Beginner assist is on by default: an impossible finish is ignored rather than busting the whole visit, and any dart can check out. With `pub.darts.beginner-assist: false`, a bust stands and the last dart must be a double (bullseye 50 counts). `/darts help` prints the rules, `/darts quit` returns you to the pub, and the checkout hint appears on the action bar.

- **Physical room.** The `guab_darts` world has four oak-railed oches, a lit 3×3 target, pinned darts and floating hit labels, and no mobs or PvP. The rails are real blocks, not a movement lock, so you can step away from the oche.
- **Capacity and forfeits.** A 1v1 claims two of the four oches; a fifth player is told the room is full. Leaving a 1v1, `/darts quit` during one, disconnecting mid-leg or changing world ends the leg; a 1v1 world change is a forfeit and the opponent is credited with the win.
- **Quick commands.** `/darts again` (aliases `/darts rematch`, `/darts replay`) starts the last mode/legs again; `/darts practice [101|301|501]` starts a practice leg with no stats or rewards; `/darts status` shows your score, darts left, opponent, drunk tier and whether you are away from the oche.
- **Records.** `/darts stats [player]` works for offline players from `darts.yml` and needs no admin permission. `/darts top [legs|180s|checkout|best]` lists the leaderboard.
- **Resume dialog.** Right-clicking the board while a leg is live opens a contextual dialog with **Resume**, **Quit** (a forfeit in a 1v1) and **My stats** instead of starting a second leg.
- **Shared hit board.** A floating board between the oches shows every active player's current score and last hit.
- **Proper legs.** Each visit is three darts and the score counts down. Checkout hints show the shortest finish, e.g. `T20 T20 BULL` for 170.
- **Drunk wobble.** Every pint in the last window adds Gaussian aim error, so the target genuinely gets harder as the night goes on.
- **Career records.** `darts.yml` stores legs played/won, darts thrown, best leg, 180s, checkouts, highest checkout and best visit.
- **Match night.** `/darts start [101|301|501] [legs]` starts directly. Checkouts pay points based on the mode, darts used and checkout value, capped by config. 180s get fireworks and a title; checkouts get a celebration and a pub-wide announcement.
- **1v1.** `/darts challenge <player> [bet]` escrows both stakes up to `max-stake`; the target accepts with `/darts accept <challenger>`.
- **Admin.** `/darts board` sets the pub entrance from the block you are looking at; `/darts reload` reloads the rules.

The board face, ring sizes, throw speed/drop/timeout, wobble, rewards, max stake and cooldowns are in `pub.darts` in `GuabItems/config.yml`.

### Snapshots

`/casino snapshot` (admin-only) writes `data/backups/casino-snapshot-<timestamp>.zip` containing `points.yml`, the GuabCore/GuabGambling configs and every MineGames YAML. It first flushes GuabCore (`/guabcore save`), so `points.yml` is current rather than up to a minute behind the table. `/casino snapshot list` lists the existing snapshots newest-first with their size. It does not include the venue world or the hand-built pub; use the world backup for those.

Restore a snapshot with the server stopped (or nobody online), unpacking it at
the server root so the zip's `plugins/...` paths land in the right place:

```bash
unzip -o backups/casino-snapshot-YYYYMMDD-HHMMSS.zip
```

Then start Paper again. Take a snapshot before changing points or table config;
the panel backup covers the rest.

### Third-party jars

`VaultUnlocked 2.20.3`, `MineGames 1.0.6`, `SpleensUtils 1.0.0`, `SPlinko 1.0.0`,
`SShop 1.0.0`, `GrimAC` and `WorldEdit` are installed in `plugins/`. Jar swaps
only replace the `guab-*` jars and leave these alone.

## Creeper PvP

`GuabMinigames` runs the Creeper Pit, a free-for-all in the disposable
`guab_creeper` world. The command is `/battlepit` (aliases `/pit`, `/bp`).

- **The arena.** `guab_creeper` is real vanilla terrain, regenerated from scratch
  with a fresh seed. By default it relocates its centre to the flattest safe
  patch of the nearest **desert** (`creeper.biome: desert`; set `any` to keep the
  historical `0.5, 0.5` normal-terrain centre) and prefers seeds whose sampled
  surface varies by no more than `creeper.max-height-variation` (15 blocks). The
  square border is clamped to 16–1024 blocks (180 by default), hard difficulty,
  no structures, no natural mobs, block drops off, keep-inventory from
  `battlepit.keep-inventory` (true by default) and immediate respawn. Explosions
  and water behave normally, so craters are real. The validated land centre is
  kept as an explicit anchor for status and the world spawn.
- **Spawning.** `/battlepit join` picks a random safe surface spot in the inner
  60% of the border, at least 18 blocks from every other fighter, and grants 4
  seconds of spawn protection (cancelled early if you attack). Deaths respawn
  immediately with a fresh kit at another random safe spot.
- **Scoring.** Kills pay **50**, deaths cost **25**, and the action bar carries
  the current streak, fighter count and shield time. Kills broadcast the weapon
  (`bow`, `creeper`, `tnt`, `explosion` or the held item) and pay bounties on top.
  `/battlepit status` shows the world, border, **centre and biome**, anchor, exit,
  rewards and fighters; `/battlepit stats [player]` shows lifetime plus session
  K/D, best streak and points; `/battlepit top [kills|deaths|streak]` reads
  `pit-stats.yml`.
- **Bounties.** `/battlepit bounty <player> <amount>` escrows the placer's
  points, gives the target a glowing outline and pays whoever kills them.
- **The kit.** `/kit` or `/battlepit kit` takes the 30-second-cooldown Creeper
  loadout: **unbreakable** chainmail (Protection III helmet, Blast Protection III
  chest/legs, Protection III + Feather Falling III boots, all Unbreaking II), an
  **unbreakable** Netherite Sword (Sharpness IV, Knockback I, Sweeping Edge II,
  Unbreaking II), four stacks of 64 charged creeper spawn eggs, 32 TNT, two
  stacks of 16 ender pearls, 64 golden apples, two stacks of 64 cobblestone, an
  **unbreakable** shield, 32 cobwebs, a **breakable** bow (Power IV, Punch I,
  Flame, Unbreaking II), 10 Slowness arrows, 9 Strong Harming arrows, 15 Wind
  Charged splash potions, two totems (one in the off hand), a water bucket, a
  **breakable** Efficiency III/Unbreaking II golden pickaxe, a **breakable**
  Quick Charge II/Multishot/Unbreaking II crossbow, a **breakable** Sharpness
  IV/Efficiency III/Unbreaking II Netherite Axe, permanent Speed II and
  Resistance I. Tagged gear cannot be dropped or placed; cobblestone, TNT,
  cobwebs and the water bucket stay placeable.
- **Creeper ordnance.** A spawn egg primes a **charged creeper** with a **1.5s
  fuse** (`creeper.fuse-ticks: 30`), not an instant blast. Placing TNT never
  places a block: it primes credited TNT with a 2s fuse. Both explosions credit
  the placer, and a kill restocks missing consumables and heals **8 HP**.
- **Cleanup.** After two minutes with no fighters the arena unloads, deletes and
  regenerates itself. `/battlepit reset` does that immediately and moves any
  fighters out first.
- **Inventories.** Your inventory is saved on join and restored on leave,
  disconnect and graceful stop. A crash or restart save is restored when you next
  join. Inventory is kept on death in the pit.
- **Commands.** `/battlepit join|leave|quit|kit|status|stats [player]|top [kills|deaths|streak]|bounty <player> <amount>`, plus admin `/battlepit setexit|kick <player>|purge|reset|reload` (`guab.battlepit.admin`). There is no `setspawn`: spawns are always random.
- Spawn protection, the desert/`any` biome, height preference, border size,
  creeper/TNT fuses, empty reset, exit mode, arrow-hit HP and the respawn bell are
  configurable under `battlepit`, `creeper`, `kit` and `respawn-bell` in
  `GuabMinigames/config.yml`.

## Marriage

`GuabMarriage` is item-only. There are no player marriage commands: the two
rings and their dialogs are the whole interface. The only command is the
op-only `/marriagering` recovery tool.

- **Engagement Ring.** SShop sells it (slot 1 by default) for 50 Guab points.
  The item carries PDC `guabmarriage:engagement_ring` and the `guab:wedding_ring`
  model. Hold it in your main hand and right-click another player within 5
  blocks; they get a native **Accept/Decline** dialog with a 3D ring preview,
  the proposer's name, the `wedding.cost` fee from `GuabMarriage/config.yml` and
  any shortfall. The ring is only consumed when they accept — declining,
  closing the dialog or the 60-second timeout leaves it with the proposer.
- **Accepting** consumes one Engagement Ring, takes the wedding fee, creates the
  marriage and gives both players a **Bound Wedding Ring**
  (`guabmarriage:wedding_ring`, model `guab:wedding_ring`) plus a 4-second
  spinning ring halo and the `guab:wedding_bell` peal. `wedding.announce`
  controls the server broadcast; the shipped config sets both wedding and
  divorce fees to 0, so the ring itself is the only cost.
- **Bound Wedding Ring.** The ring is bound to the partner UUID:
  - right-click your partner (within `kiss.range`, 4 blocks) = **kiss**: hearts,
    the bell and Regeneration I for 4 seconds, on a 30-second cooldown;
  - right-click air = **travel**: stand still for the 3-second warm-up, then
    teleport to an online partner, on a 60-second cooldown. Moving cancels it,
    and it is blocked while either spouse is in Creeper PvP, darts or the
    cinema;
  - sneak + right-click = **Ring Dialog**: a pink locator waypoint on the
    partner plus their distance, **Couple Home** (Set Here / Teleport Home, 60s
    cooldown) and a two-step **Divorce** confirmation. The dialog is also
    blocked in those minigames.
- **Ring durability.** Bound rings cannot be dropped and survive death: they are
  removed from the death drops and restored on respawn. On join the plugin
  checks the inventory, offhand and ender chest, repairs a missing or duplicated
  ring, and strips stale rings when the marriage no longer exists. An offline
  partner's ring is cleaned up on their next login after a divorce.
- **Spouse PvP** is peaceful everywhere except Creeper PvP (`guab_creeper`),
  darts and the cinema, decided from `ActivityService` rather than a toggle.
- **Storage and config.** Couples live in `plugins/GuabMarriage/marriages.yml`;
  fees, cooldowns, ranges and the proposal timeout live in
  `GuabMarriage/config.yml` and are shown in the dialogs. The config is migrated
  on load: `config-version: 2`, a missing/`0` `teleport.warmup-seconds` becomes
  3, and command-era keys such as `gift.*`, `pvp.*`, `ring.cooldown-seconds` and
  `divorce.confirm-seconds` are removed.
- **Admin recovery.** `/marriagering give [player]` (op) mints an Engagement
  Ring, and `/marriagering export` writes the exact SShop entry to
  `plugins/GuabMarriage/engagement-ring-shop.yml`. The same file is refreshed on
  startup when it is missing or differs from the current item definition.
- **SShop integration.** SShop sells arbitrary items through Vault, and
  `GuabCore` registers the points ledger as the Vault economy, so the ring price
  is in Guab points. SShop's editor preserves the ring's PDC and item model. If
  `SShop/shop.yml` is ever reset, restore the entry from
  `plugins/GuabMarriage/engagement-ring-shop.yml` and run `/shop reload`.
- The core `/guab` hub has a **Marriage** tile that opens a read-only status
  dialog: partner online/offline, wedding date, shared home and spouse-PvP state.
  Rings remain the only way to propose, kiss, travel or divorce.
- The ring model and bell ship in `guab-items.zip`. After changing pack assets,
  rebuild it with `tools/build-guab-items-pack.py` (see the Wetherspoons pack
  section) and update `resource-pack-sha1`.

## Commands

This is the full command surface from each `plugin.yml`. Permissions are in the
next table; a command without one is open to everyone (with any in-code checks
noted in its section above).

| Command | Aliases | Module | What it does |
| ------- | ------- | ------ | ------------ |
| `/points` | `/guabpoints`, `/bal`, `/balance` | core | Balance, top, history, pay and staff set/add/take/reset |
| `/top` | `/pointstop`, `/pointleaderboard` | core | Points leaderboard |
| `/hud` | `/sidebar` | core | Toggle the sidebar or one HUD/feedback preference |
| `/settings` | `/prefs`, `/preferences` | core | Open the eight-toggle settings dialog (`summary` for chat) |
| `/stats` | `/tracker`, `/records` | core | Player stats and leaderboards |
| `/spawn` | `/sp`, `/lobby` | core | Teleport to spawn |
| `/guab` | `/menu`, `/hub` | core | Open the hub or jump to a tile (Pub, Casino, Creeper PvP, Darts, Marriage, Spleens, Points, Stats, Settings) |
| `/guabcore` | `/gcore` | core | Save, status and config reload (op) |
| `/guabblocks` | — | blocks | Add/remove/inspect/test/set/list/tp/reload prank blocks (admin) |
| `/casino` | `/gcasino` | gambling | Enter/leave, build, setup, dispatch, setspawn, status, snapshot, reload, open/close |
| `/blackjack` | `/bj`, `/21` | gambling | Deal a hand, `again`, hit/stand/double/history, `gui`, `setdealer` |
| `/guabitems` | `/gi` | items | Give items, reload, tapinfo/status, shelf add/remove (admin) |
| `/round` | — | items | Buy a round with a Confirm/Cancel preview |
| `/pints` | — | items | Pint count and leaderboard |
| `/beer` | `/pint`, `/spoons` | items | Open the bar dialog or buy/list/stats/milk/again |
| `/pub` | — | items | `happyhour <minutes|off>` and pub admin |
| `/darts` | `/dart` | items | Start/again/practice/challenge/accept/quit/status/stats/top/help, board/reload (admin) |
| `/quiz` | — | items | Start/stop/skip/status the pub quiz |
| `/marriagering` | — | marriage | `give [player]` or `export` (op only) |
| `/battlepit` | `/pit`, `/bp` | minigames | Join/leave/quit/kit/status/stats/top/bounty, plus admin setexit/kick/purge/reset/reload |
| `/kit` | — | minigames | Take the Creeper Pit kit |
| `/killplane` | — | minigames | Show/change the kill plane |
| `/rickroll` | — | rickroll | Manage blocks, shows, pack, pause and verification |

## Permissions

The gameplay permissions are enforced in code as well as on the commands, so a player without a permission gets a clear message rather than a silent no-op.

| Permission | Default | Covers |
| ---------- | ------- | ------ |
| `guab.points.pay` | true | `/points pay <player> <amount>` |
| `guab.points.others` | op | `/points <player>` and `/points history [player]` |
| `guab.points.admin` | op | `/points set\|add\|take\|reset`, including `/points reset all` |
| `guab.stats.use` | true | Your own `/stats` |
| `guab.stats.others` | true | `/stats <player>` and `/stats top` |
| `guab.spawn.use` | true | `/spawn`, `/sp` and `/lobby` |
| `guab.core.admin` | op | `/guabcore save\|status\|reload` (`/gcore`) |
| `guab.blocks.admin` | op | `/guabblocks add\|remove\|info\|inspect\|test\|set\|list\|tp\|reload` |
| `guab.blocks.bypass` | false | Never trigger fake, jinx or swap blocks |
| `guab.items.admin` | op | `/guabitems give\|reload\|tapinfo\|status\|shelf` |
| `guab.items.use` | true | The tagged prank items (Gale Charge and Cloud Step) only |
| `guab.pub.use` | true | Beer, milk, `/beer`, `/round`, `/pints`, the tap and shelves |
| `guab.pub.protection.bypass` | op | Break the pub's protected tap, shelves and dartboard |
| `guab.pub.menu.remote` | op | Order beer or milk outside the pub radius |
| `guab.pub.darts.use` | true | The dartboard, `/darts` legs, practice, 1v1 invites and records |
| `guab.pub.darts.admin` | op | `/darts board\|reload` |
| `guab.pub.quiz.start` | op | Start a pub quiz question with `/quiz start` |
| `guab.pub.quiz.admin` | op | Stop, skip and inspect the pub quiz |
| `guab.pub.admin` | op | Pub-wide controls such as Happy Hour |
| `guab.menu.use` | true | `/guab`, `/menu`, `/hub` and the feature dialogs' Back to hub buttons |
| `guab.casino.use` | true | `/casino enter`, blackjack, the felt table and the dealer NPC |
| `guab.casino.admin` | op | `/casino open\|close\|build\|setup\|dispatch\|setspawn\|status\|snapshot\|reload` and `/blackjack setdealer` |
| `guab.casino.build` | op | Changing blocks inside `guab_casino` |
| `guab.battlepit.use` | true | Join/leave, status and session stats for the battle pit |
| `guab.battlepit.admin` | op | `setexit`, `kick`, `purge`, `reset` and `reload` |
| `guab.battlepit.bounty` | true | `/battlepit bounty <player> <amount>` |
| `guab.marriage.admin` | op | `/marriagering give [player]` and `/marriagering export` |
| `guab.kit.use` | true | `/kit` |
| `guab.killplane.admin` | op | `/killplane on\|off\|set\|world\|reload` |
| `guab.killplane.status` | true | `/killplane status` without admin rights |
| `guab.killplane.bypass` | false | Never be killed by the kill plane |
| `guab.rickroll.admin` | op | `/rickroll` management, other players' shows and verification |

`guab.items.use` no longer gates beer; a player with `guab.items.use` but without `guab.pub.use` cannot buy or drink at the pub. `/rickroll stop` on your own show and `/rickroll status` for yourself work without `guab.rickroll.admin`; staff-only actions check it in code.

## Web console

`GuabWebConsole` exposes a token-protected HTTP endpoint so a command can be run with `curl`. It binds to **loopback** (`127.0.0.1:39100`) by default; reach it through an SSH tunnel to the server:

```bash
ssh -N -L 39100:127.0.0.1:39100 user@145.241.198.214
```

Prefer the header token over the legacy query token:

```bash
curl -H "Authorization: Bearer SECRET" \
     "http://127.0.0.1:39100/command?cmd=list"
```

The POST body is read only after the IP check, rate limit and token check, and is capped at `web.max-body-bytes` (16,384 by default); commands are capped at `web.max-command-length` (1,000). See `plugins/guab-webconsole/README.md` for the full endpoint list, config and the bind caveat.

## Adding a plugin

1. Add `"plugins:guab-name"` to `settings.gradle.kts`.
2. Copy an existing module folder, then rename the package, main class and `plugin.yml`.
3. Add `depend: [GuabCore]` to `plugin.yml` if it needs the points ledger.
