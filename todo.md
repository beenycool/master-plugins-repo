# Plugin TODOs

Last updated: 2026-12-10

Overall: `█████████░` **96%** (124/129 checklist items)

| Plugin            | Progress                    |
| ----------------- | --------------------------- |
| guab-core        | `██████████` 100% (22/22)   |
| guab-blocks      | `██████████` 100% (12/12)   |
| guab-items       | `██████████` 100% (16/16)   |
| guab-rickroll    | `█████████░` 92% (23/25)    |
| guab-gambling    | `█████████░` 90% (18/20)    |
| guab-minigames   | `█████████░` 95% (18/19)    |
| guab-marriage    | `██████████` 100% (15/15)   |

Progress is per checklist line, updated by hand.

The loop: **minigames earn points → gambling risks them → items and blocks are the rewards.**

## guab-core — `██████████` 100% (22/22)

**What it does:** the shared foundation. Holds the 64-bit player points ledger, stats, HUD, preferences, the cross-plugin activity ledger and the native `/guab` hub. Every other plugin depends on it.

Status: live. `PointsService` is registered, `/points` and `/points top` work, the ledger backs the Vault economy, and the sidebar carries a top-3 leaderboard. Balances flush every 60 seconds; ledger reasons travel on events and persist to `history/<uuid>.yml`. `ActivityService` is the sanctioned "is this player busy?" state. `HubService`/`HubTile` now backs `/guab` and `/menu` with a four-button travel menu (Pub, Creeper PvP, Services, Spleens); Services merges points/stats/pub records/marriage into a Profile page and splits settings into Display/Feedback. Joining is quiet for returning players; only first-timers get the welcome line.

- [x] 64-bit `PointsService` interface: `get`, `set`, `add`, `take`, `transfer`, `top`
- [x] YAML-backed store (`points.yml`), clamp at zero, loads old int values
- [x] Register the service in `ServicesManager` so other plugins can load it
- [x] Async save every 60s + save on disable
- [x] `/points` command (self balance, staff inspect, top leaderboard)
- [x] Vault `Economy` bridge over the ledger (offline refunds, long amounts)
- [x] Sidebar balance, top-3 leaderboard, online count and tab-list header
- [x] Shared stats tracker (`stats.yml`, `/stats`, `/stats top`)
- [x] `/settings` clickable summary, split Display/Feedback dialogs and `/hud` per-feature toggles
- [x] Five-button `/guab` travel menu with Services > Profile and Settings pages
- [x] `/points history|pay|reset`, rank/session delta and `[audit]` logging
- [x] `history/<uuid>.yml` (last 20 entries) with reason text and coalesced async flush
- [x] `/top`, `/spawn`/`/lobby` and `/guab`/`/hub` shortcuts
- [x] `/guabcore save|status|reload` (alias `/gcore`, `guab.core.admin`)
- [x] Shared cooldown helper (`CooldownMap`) and message helpers (`GuabMessages`)
- [x] `ActivityService` leases, idempotent close, `clear(owner)`, `clearAll()` and `busyElsewhere`
- [x] `ActivityFlags` suppression for pranks, rickroll, kill plane, spouse PvP and HUD sections
- [x] `HudChannel` priority stack with queued lower-priority messages
- [x] Config-driven `hud.areas.<world>`, `hud.arrival.worlds`, first-visit titles and quiet returning joins
- [x] `HubService`/`HubTile` registry and `/guab`/`/menu` with a four-button travel menu (Pub, Creeper PvP, Services, Spleens)
- [x] Services > Settings with Display/Feedback pages, Save/Cancel and immediate HUD refresh
- [x] Services > Profile merging points, stats, pub records and marriage status

## guab-blocks — `██████████` 100% (12/12)

**What it does:** physical prank blocks. Staff tag a floor block; stepping on it can drop the floor, twist the victim's attributes, or silently swap them with another player.

Status: implemented and built. `/guabblocks add|remove|info|inspect|test|set|list|tp|reload`, `blocks.yml`, grouped fake pitfalls, attribute jinxes, silent swaps and the colour-coded inspector are in. Jinx modifiers restore on expiry, death, quit and disable. Unit tests cover grouping, the jinx registry/store and activity suppression.

- [x] `blocks.yml` store keyed by `world;x;y;z`
- [x] `/guabblocks add <fake|jinx|swap> [radius]`, `remove`, `info`, `inspect`, `set`, `test`, `list`, `tp`, `reload`
- [x] Fake pitfall: cracks, floor drop, grouped radius (1/3×3/5×5) and restore delay
- [x] `fake.max-group-blocks` cap and `restore-on-disable`
- [x] Jinx attribute twists: shrink, giant, frost, trip
- [x] Jinx duration range, slowness amplifier, post-effect flash and guaranteed restore
- [x] Legacy `potion` ids and old `effect:` names still load
- [x] Silent swap with safe-landing, vehicle/air and activity guards
- [x] Colour-coded `/guabblocks inspect` overlay and right-click block editor
- [x] Per-player and per-block cooldowns; no double trigger while standing still
- [x] Tab completion + `guab.blocks.admin` / `guab.blocks.bypass`
- [x] Config and unit tests for the new keys

## guab-items — `██████████` 100% (16/16)

**What it does:** the Wetherspoons pub, beer and drunk meter, quiz, the tagged gadget items and the Pub hub tile.

Status: live. PDC-tagged items, Gale Charge, Cloud Step, Mannequin bartender flavour, style effects, the persistent tipsy pill, the Baileys sequence and 16 branded pints are in. Beer buying is SShop-only: the Pub tile opens `/shop` without teleporting, and the old bar menu, `/round`, Golden Round/rickroll contracts, milk and tap/shelf purchase paths are gone. `/beer` and `/pints` remain read-only info and leaderboards.

- [x] PDC-tagged items so names cannot be faked
- [x] Gale Charge (`wind_charge`): forward launch, nearby knockback, soft landing
- [x] Cloud Step (`cloud_step`): banked mid-air jumps, fresh-press input and soft landing
- [x] `/guabitems give <player> <wind_charge|cloud_step|beer[:brand|style]|milk> [amount]`
- [x] Right-click handling for main and off hand, cooldowns and config values
- [x] Block crafting/renaming from producing fake copies
- [x] 16 branded pints across six styles, 3D models and 64-per-brand stacking
- [x] Mannequin bartender behind the bar, gaze, damage immunity and flavour lines
- [x] Style signatures (Speed/Resistance/Strength/Jump Boost/Regeneration), ABV-scaled durations, reworked tiers, hangover and amber tier particles
- [x] Persistent `Tipsy · 3.4u` pill with `beer.status-bar` and pit/cinema suppression
- [x] Baileys and Lime 30-tick curdle/invert/lightning/death sequence (SShop stock)
- [x] Pub quiz, Happy Hour (double units and quiz prizes) and milestones
- [x] Pint leaderboard and hologram above the bar
- [x] `/pints` plus read-only `/beer list|stats` information
- [x] Pub tile opens SShop `/shop` without teleporting; bar purchase menu, `/round`, Golden Round/rickroll contracts, milk and tap/shelf purchases removed
- [x] `/guabitems beerexport` writes `GuabItems/beer-shop.yml`; `tools/merge-sshop-beer.py` merges it into `SShop/shop.yml` (not a plugin command)

## guab-rickroll — `█████████░` 92% (23/25)

**What it does:** the 5% joke. A tagged block sends the victim to a hidden cinema, locks them in spectator, and plays the rickroll video and song, then puts them back exactly where they were.

Status: live. 30-second show cut from the start of the one-minute video, 12 fps, shared 256-color palette, synced lyrics, notched boss bar, brighter cinema, disconnect restore, and a 5%/5 min trigger. Natural triggers are suppressed through `ActivityService`; the cinema holds a `CINEMA` lease for the whole show and `trigger.ignore-worlds` is a deprecated fallback. Shows are counted in the shared stats tracker.

- [x] 5% trigger block, per-player cooldown (300s)
- [x] `/rickroll setblock`, `remove`, `test`, `stop`, `stopall`, `pause`, `resume`, `status`, `pack`, `verify`, `reload`
- [x] Hidden void cinema world + room
- [x] ItemDisplay screen with per-frame `ITEM_MODEL` swapping
- [x] Resource pack build script + pack server (`:39002`)
- [x] Additive pack stacking: `rickroll.zip` contains only frames + audio
- [x] Per-player show-pack handshake (`PackManager`/`PackTracker`) with ASCII fallback, decline reminder and bounded retries
- [x] Generated card/chip/UI/milk item models and ten custom sounds
- [x] Shared-palette 256-color pipeline (dedupe, oxipng/advpng, `zip -9 -X`)
- [x] SHA-1 verification, frame count/fps/duration via `pack.properties`
- [x] Spectator lock, per-player midnight, restore on stop/quit/restart
- [x] Fallback when the pack is declined
- [x] 30-second show from 0:00 (single cut, 12 fps, shared 256-color palette)
- [x] Synced lyrics on the action bar (LRC timestamps)
- [x] Boss-bar countdown timer (0:30 to 0:00, notched)
- [x] `ActivityService` suppression for casino tables, Creeper PvP, weddings and the cinema
- [x] Cinema lease suppresses pranks/rickroll/kill plane and hides the HUD sidebar/nametag
- [x] Deprecated `trigger.ignore-worlds` remains as an empty fallback
- [x] Mark the first block in-game with `/rickroll setblock`
- [x] Report every show to the shared stats tracker
- [x] Decide full video vs loop: 30-second cut, no loop
- [x] VHS tracking beat, projector sounds and a short particle burst
- [x] `/settings` opt-out and reduced-motion preference; staff tests still work
- [ ] Check the new 10-block screen, red frame, lights, and stair direction
- [ ] Full 30-second show test, including disconnect mid-show

## guab-gambling — `█████████░` 90% (18/20)

**What it does:** the point sink. A walk-in casino for the one-night event: MineGames runs the physical tables (slots, mines, chicken, mob fights, dice) on top of the Guab points ledger, inside a venue built by this plugin.

Status: retired as a player venue (phase 1). The hall is closed to walk-ins (`event.enabled: false`), the Casino hub tile is off (`hub.tile: false`) and the venue is staff-entry only. Blackjack survives independently of the venue gate: `/blackjack` seats an idle player at the felt table, and in-flight hands still finish. The blackjack table is now a physical felt table with a Mannequin dealer, card/chip/total displays, quick bets plus a custom-bet page, a dealer/seat hand dialog (Hit/Stand/Double, then Deal again/Change bet) and hotbar controls; the legacy 54-slot chest GUI is gone. The Casino hub tile is retired; blackjack is reached with `/blackjack`, which seats an idle player at the table. The venue gate no longer stops new hands; in-flight hands still finish.

- [x] Load `PointsService` from GuabCore
- [x] Vault economy bridge so MineGames spends and refunds Guab points
- [x] Walk-in venue: `/casino build|setup|dispatch|status|reload|setspawn|leave|exit|open|close`
- [x] `--guides` sign mode and clean station labels by default
- [x] Pin VaultUnlocked + MineGames in the deploy pipeline
- [x] Place stations: three slots, mines, chicken, fight arena
- [x] Event limits: no per-bet cap, `/casino` open to everyone, 1,000-point first-join stake
- [x] Fight preview: fighters spawn frozen with their real gear during betting
- [x] Fix fight holograms duplicating across chunk unloads
- [x] Retune slots: 8 weighted reels (3 diamonds), 1.5x pair / 10x triple, ~92% RTP
- [x] Retune chicken: 4.6x colour bonus, live multiplier and pickups, offline winners paid
- [x] Felt blackjack table: Mannequin dealer, three seats, card/chip/total displays and bet dialog
- [x] Quick bets plus a custom-bet page for the full 64-bit range, min/max/balance validation and deal-time re-checks
- [x] Casino `/guab` tile (retired with the venue; `hub.tile: true` restores it)
- [x] Hotbar `1` hit / `2` stand / `3` double / `9` again
- [x] `/bj again` (no separate `/new` command); the legacy chest GUI was removed
- [x] `/casino leave|exit`, `/casino open|close` (staff entry gate; blackjack no longer gated by the venue)
- [x] `/casino snapshot [list]` flushes GuabCore first and lists existing snapshots
- [ ] Rehearse with two accounts, including a disconnect mid-round refund
- [x] Phase 1: Casino tile off, venue gate closed to players, blackjack decoupled from the gate and `/blackjack` auto-seats
- [ ] Phase 2: remove or relocate the stations and the hall build

Event-night ops: pause auto-deploy with `.deploy-paused`, snapshot `points.yml`, and close with `/casino close` (or `event.enabled: false` + `/casino reload`).

## guab-minigames — `█████████░` 95% (18/19)

**What it does:** the point faucet. Creeper PvP awards points for kills and pays bounties, which then feed gambling and item rewards.

Status: live. The Creeper Pit runs in the disposable `guab_creeper` vanilla-terrain world, now centred on a flat desert patch by default, with a clamped square border, explicit anchor, random safe spawns, charged creeper eggs, auto-primed TNT, a rebalanced kit, kill restock and saved inventories. The arena regenerates after two minutes empty or on `/pit reset`.

- [x] Disposable `guab_creeper` world: fresh seed, 96 border, hard, no structures, no mobs, block drops off
- [x] Desert-centred arena by default (`creeper.biome: any` opt-out), whole-arena 9×9/11×11 height sampling, inclusive 15/16 preference, 1–64 clamp, existing arenas kept, explicit anchor and 16–1024 border clamp
- [x] Keep-inventory from config and immediate respawn
- [x] Random safe surface spawns, 18-block spacing and 4s spawn protection
- [x] `/battlepit join` / `leave` / `quit` and activity lease
- [x] Kill reward, death penalty, streak action bar and weapon kill feed
- [x] Charged creeper spawn eggs with a 1.5s fuse and credited explosion kills
- [x] Placed TNT becomes credited primed TNT with a 2s fuse
- [x] Exact Creeper kit (`/kit` / `/battlepit kit`) with tagged gear and 30s cooldown
- [x] Kit rebalance: unbreakable sword/shield, breakable armour/bow/crossbow/pickaxe/axe, and the lower IV/III enchant set
- [x] Kill restock of consumables and +8 HP
- [x] `/battlepit stats|top|bounty` and persisted `pit-stats.yml`
- [x] Saved inventory restore on leave, disconnect, crash and graceful stop
- [x] Two-minute empty reset and `/battlepit reset`
- [x] Kill plane below the play area (`/killplane`, default Y -66) with activity fallback
- [x] Respawn bell and arrow-hit HP feedback
- [x] Admin `setexit`, `kick`, `purge`, `reset`, `reload`; random spawns replace `setspawn`
- [x] `guab.battlepit.*` and `guab.kit.use` permissions
- [ ] Additional point-earning minigames

## guab-marriage — `██████████` 100% (15/15)

**What it does:** item-only marriage. An SShop Engagement Ring proposes, two Bound Wedding Rings handle kissing, travel, the couple home and divorce, and the shared points ledger pays the fees.

Status: implemented and built. The proposal is a right-click item with an Accept/Decline dialog; accepting consumes the ring, creates the marriage, gives both players bound rings, a 4s halo and the bell. Ring repair, stale-ring cleanup, offline divorce cleanup, the two-step ring dialog and the read-only Marriage Profile section are in. `/marriagering` is the only command and is op-only.

- [x] `marriages.yml` couple store (sorted UUID key, home, since)
- [x] SShop Engagement Ring (`guabmarriage:engagement_ring`, `guab:wedding_ring` model)
- [x] Right-click proposal dialog with ring preview, fee and 60s timeout
- [x] Accept consumes one ring, charges the fee and creates the marriage
- [x] Bound Wedding Rings (`guabmarriage:wedding_ring`) plus 4s halo and bell
- [x] Kiss: Regeneration I 4s, hearts, bell and 30s cooldown
- [x] Travel: 3s stand-still warm-up, 60s cooldown and minigame block
- [x] Ring Dialog: pink locator ping + distance, Couple Home, two-step divorce
- [x] Rings cannot be dropped and are restored after death
- [x] Join repair across inventory/offhand/ender chest and stale-ring strip
- [x] Offline partner's ring cleaned on login after divorce
- [x] `/marriagering give [player]` and `/marriagering export`
- [x] Startup refresh of `plugins/GuabMarriage/engagement-ring-shop.yml`
- [x] `config-version: 2` migration (warmup `0` → 3, legacy keys removed) and unit tests
- [x] Read-only Marriage section on the core Profile page (partner, date, home, spouse-PvP state)

## Hub and polish pass (2026-12-10)

Done in this pass:

- **Core:** native `/guab`/`/menu` hub moved into `guab-core` (`HubService`/`HubTile`) with a four-button travel menu (the Casino tile is retired); Services > Profile plus split Display/Feedback Settings pages carrying the eight boolean toggles. The old items-side `GuabMenuCommand`/`GuabMenuDialog` are gone.
- **Items:** style signature effects with ABV scaling, reworked tiers, hangover, amber particles, persistent `Tipsy · 3.4u` pill (`beer.status-bar`, suppressed in the pit/cinema), and the Pub hub tile. The tile opens SShop `/shop`; the bar purchase menu and its purchase paths are gone. Beer debug logging removed.
- **Gambling:** Casino hub tile retired and the venue gate closed to walk-ins; blackjack quick bets plus a custom-bet page with 64-bit validation and deal-time re-checks; the legacy chest GUI was removed, and live hands now use a dealer/seat dialog with Hit/Stand/Double plus Deal again/Change bet after a result.
- **Minigames:** 96-block default border, staff Spectator watching and forced-Survival gamemode handling; desert-centred arena by default (`any` opt-out), whole-arena 9×9/11×11 height sampling with the inclusive 15/16 preference and 1–64 clamp (existing arenas kept), explicit anchor, 16–1024 border clamp and a `/pit status` centre/biome/border line; creeper eggs keep the configured 1.5s fuse.
- **Minigames kit:** sword/shield unbreakable, armour/bow/crossbow/golden pickaxe/netherite axe breakable, all armour Protection III with the lower IV/III enchant set.
- **Marriage:** read-only Marriage section added to the core Profile page; the old hub tile was removed.

Remaining:

- Live server verification of the four-button hub, the Pub tile → SShop `/shop` handoff, the new beer effects/status pill, the desert arena and the blackjack action dialog.
- Rehearse the live slots, mines, chicken, fight and blackjack stations with two accounts.
- Rebuild the rickroll pack from the current media and deploy the new SHA-1/hash; finish the screen/show QA.

## Rework pass (2026-12-09)

Done in this pass:

- **Core:** `ActivityService` leases/flags/`busyElsewhere`, HUD priority stack, ledger reasons and `history/<uuid>.yml`, quiet returning joins, config-driven `hud.areas` and `hud.arrival.worlds`.
- **Blocks:** physical grouped fake pitfalls, four attribute jinxes with guaranteed restore, silent safe swaps and the inspect overlay/editor.
- **Items:** Mannequin bartender flavour, style effects, tipsy pill, no double chat and the Baileys sequence.
- **Gambling:** felt blackjack table with Mannequin dealer, seat bet dialog, card/chip/total displays, hotbar keys, felt chips and clean/`--guides` venue signs.
- **Minigames:** Creeper Pit in `guab_creeper`, charged creeper eggs, auto-primed TNT, exact kit, kill restock, random spawns/protection, empty reset and saved inventories.
- **Marriage:** item-only rings, proposal/ring dialogs, halo/bell, repair/cleanup rules, config v2 migration and `/marriagering` recovery.
- **Rickroll:** activity-based suppression and the cinema lease; `trigger.ignore-worlds` demoted to a deprecated fallback.

## Platform

Decision (2026-11-05): stay on Paper. Pumpkin (Rust) was reviewed — it is pre-1.0, plugins are
WASM, and rickroll's features map reasonably well, but the API is unstable and the world/render
parity risk is not worth a cutover yet. Revisit when Pumpkin reaches 1.0, or run a parallel
PatchBukkit spike on a spare port if curiosity wins.
