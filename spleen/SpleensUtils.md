# SpleensUtils 1.0.0

`SpleensUtils.jar` — one plugin containing several unrelated features plus the
casino tables and the combined casino leaderboard.

| Fact | Value |
|---|---|
| Main class | `me.spleensutils.SpleensUtils` |
| `api-version` | `26.1` (runs on the 26.3 server) |
| Compiled for | Java 25 |
| Compile deps | Paper API `[26.3.build,)`, VaultAPI 1.7.1 (both `provided`) |
| Jar | 183 KiB, 65 entries |
| Hard/soft deps | `softdepend: [Vault]` |

Feature modules are started in this order from `onEnable`: deathblock,
playermilk, parkour, roulette, baccarat, blackjack. Disabled or failed modules
leave their command wired to a stub that answers “That feature is turned off.”.
Roulette, baccarat and blackjack additionally refuse to start when Vault is
missing.

## Modules

| `modules.*` | Default | Feature class | Summary |
|---|---|---|---|
| `deathblock` | `true` | `DeathBlockFeature` | Placeable block that kills players standing on it |
| `playermilk` | `true` | `PlayerMilkFeature` | Milk players with a bucket, drink for random effects |
| `parkour` | `true` | `ParkourFeature` | Plate-based courses, checkpoints, timers, leaderboards |
| `roulette` | `true` | `RouletteFeature` | Built colour wheel, GUI/command betting |
| `baccarat` | `true` | `BaccaratFeature` | Baccarat tables with holograms and bet GUI |
| `blackjack` | `true` | `BlackjackFeature` | Blackjack tables with hit/stand/double/split |
| — | always on | `CasinoBoards`, `CasinoStats` | `/scasino` combined win/loss leaderboard |

The **live snapshot has no `modules.baccarat` or `modules.blackjack` keys**, so
both default to `true` there. Baccarat/blackjack keys are also missing from the
snapshot's feature sections, so their in-code defaults (below) are what the live
server uses.

## Commands

All commands come from the jar's `plugin.yml`; the notes column records what the
decompiled executor actually does.

| Command | Usage | Permission | Default | Notes (code-verified) |
|---|---|---|---|---|
| `/deathblock` | `/deathblock <block> [amount]` | `deathblock.give` *(declared)* | `op` | Executor checks `player.isOp()`, **not** the permission node. Omitting the block uses config `block`; amount clamped to 1–64. Gives a renamed “Death Block” item with PDC `deathblock:deathblock`. |
| `/sparkour` | `/sparkour <list\|top\|create\|edit\|delete\|checkpoint\|leaderboard\|reset\|settime\|removetime>` | none for `list`, `top`; `parkour.admin` for the rest | `op` | `checkpoint` hands out a tagged pressure plate. `leaderboard` places a TextDisplay top-10. `settime`/`removetime` parse `1:23.456`, `83.5` or `83`. |
| `/sroulette` | `/sroulette <open\|bet\|unbet\|create\|remove\|betblock\|board>` | none for `open`, `bet`, `unbet`; `roulette.admin` for `create`, `remove`, `betblock`, `board` | `op` | `bet <red\|black\|green> <amount\|all>`, `unbet <colour\|all> [amount]`. `board [remove]` manages the bets hologram. Breaking a placed betting block needs `roulette.admin`; wheel blocks cannot be broken at all. |
| `/scasino` | `/scasino leaderboard <create\|remove>` | `casino.admin` | `op` | Places/removes the two-view casino leaderboard at the player. Permission is enforced by `plugin.yml`; the executor does not re-check. |
| `/sblackjack` | `/sblackjack <create\|delete\|sethologram\|setbetblock\|list\|reload> [id]` | `sblackjack.admin` | `op` | `create` uses the player's location; `sethologram` moves the hologram to the player; `setbetblock` uses the block the player is looking at (max 6 blocks). `list` and `reload` also need the permission. |
| `/sbaccarat` | `/sbaccarat <create\|delete\|sethologram\|setbetblock\|list\|reload> [id]` | `sbaccarat.admin` | `op` | Same admin surface as blackjack, for baccarat tables. |

Declared permissions: `deathblock.give`, `parkour.admin`, `roulette.admin`,
`sbaccarat.admin`, `casino.admin`, `sblackjack.admin` — all `default: op`.
There is no base `/spleensutils` command.

## Config keys

Defaults below are the code fallbacks; where the shipped/live YAML differs it is
noted. Paths are relative to the root of `config.yml` unless prefixed
(e.g. `baccarat.*`).

### Global / anti-whale

| Key | Default | Meaning |
|---|---|---|
| `modules.deathblock` … `modules.blackjack` | `true` | Toggle each module (restart required). |
| `autorig` | absent live; shipped `100000` | If present, overrides **all** games' rig thresholds (roulette, baccarat, blackjack). `0` disables rigging. |
| `rigging.enabled` | `true` | Roulette-only: turn the colour-rigging check on/off. |
| `rigging.threshold` | `100000` | Roulette-only: a single player's bet on a colour above this excludes that colour as the landing colour. |
| `baccarat.rig-threshold` | `500000` | Baccarat-only, code-only key (not in the shipped YAML): a player's **total** round stake above this steers the deal to an outcome they lose (or the least-bad outcome if every outcome would pay them). |
| *(blackjack)* | `100000` | Not configurable: `rigThreshold("blackjack")` falls through to the default 100000 unless `autorig` is set. |

### Death block

| Key | Default | Meaning |
|---|---|---|
| `block` | `BLACK_GLAZED_TERRACOTTA` | Block type given by `/deathblock` with no argument. Must be a valid block item. |

### Parkour

| Key | Default | Meaning |
|---|---|---|
| `require-order` | `true` | Checkpoints must be reached in numeric order; finishing also requires the highest numbered checkpoint. When `false`, start → finish is enough. |
| `checkpoint-announce.enabled` | `true` | Broadcast checkpoint messages. |
| `checkpoint-announce.message` | `%player% has reached checkpoint %number%` | Placeholders `%player%`, `%number%`, `%course%`. |
| `finish-announce.enabled` | `true` | Broadcast finish messages. **Section absent from the live config**, so the default applies. |
| `finish-announce.message` | `%player% finished the parkour in %time%. Goodjob :D` | Placeholders `%player%`, `%time%`, `%course%`. |
| `rewards.enabled` | `false` | Pay a Vault reward on finish. Off on the live server. |
| `rewards.amount` | `10` | Reward in points. |
| `rewards.first-time-only` | `true` | Only pay the first completion of each course. |
| `rewards.currency-name` | `points` | Word shown in the reward message. |

### Player milk

| Key | Default | Meaning |
|---|---|---|
| `cooldown-seconds` | code `3`; live `5` | Per-player cooldown between milkings. |
| `drink-sound.enabled` | `true` | Play the drinking sound loop while an outcome is pending. |
| `drink-sound.duration-seconds` | `5` | Loop length. |
| `drink-sound.interval-ticks` | `20` | Sound interval (20 ticks = 1 s). |
| `messages.milked-target` | `%milker% Milked you` | Message to the target. |
| `messages.milked-milker` | `You milked %target%` | Message to the milker. |
| `messages.death` | `%player% died trying to drink %owner%'s Milk` | Death message for a lethal outcome. |
| `outcomes` | list, see below | Weighted outcome list; `chance` values are percentages and are summed in order. |

Default `outcomes` (sum = 100): `Bad milk ending` 20 (`kill: true`),
`speed-and-jump` 20 (speed/jump boost II, 20 s), `nausea` 15 (nausea V, 25 s),
`blind-and-dark` 10 (blindness II + darkness, 20 s), `glowing` 10 (300 s),
`wither` 10 (15 s), `poison` 10 (25 s), `slow-falling` 5 (20 s). Each entry may
have `effects: [{ effect, level, seconds }]` and/or `kill: true`.

### Roulette

| Key | Default | Meaning |
|---|---|---|
| `betting-seconds` | `20` | Betting countdown once the first bet is placed. |
| `spin-seconds` | `10` | Wheel animation length. |
| `countdown-announce` | `[10, 5, 4, 3, 2, 1]` | Seconds-left marks that produce a chat announcement. |
| `announce-radius` | `40` | Blocks around the wheel that receive countdown chat. |
| `hologram.height` | `5.0` | Height of the title hologram above the wheel centre. |
| `hologram.scale` | `2.0` | Title text scale. |
| `hologram.pointer-scale` | code `2.0`; live `2.0`; shipped YAML `3.0` | Pointer arrow scale. |
| `board.scale` | `1.0` | Scale of the “bets this spin” and per-board holograms. |
| `debug-clicks` | `false` | Declared but never read by the code. |
| `announcements.enabled` | `true` | Server-wide win/loss messages. |
| `announcements.threshold` | `50000` | Net win/loss must be **strictly greater** than this. |
| `announcements.win-message` | `%player% just won %amount% points on %color%!` | Placeholders `%player%`, `%amount%`, `%color%`. |
| `announcements.loss-message` | `%player% just lost %amount% points on %color%. L noob` | Same placeholders. |
| `wheel.circle-radius` | `6` | Radius of the built ring (minimum 3). |
| `wheel.circle-greens` | `2` | Number of green slots (clamped to at most one third of the wheel). |
| `payouts.red` / `payouts.black` | `2` | Total returned per point staked (2 = even money). |
| `payouts.green-auto` | `true` | Compute green from the red/green slot ratio so the house edge matches. |
| `payouts.green` | `14` | Fixed green return when `green-auto` is false. |
| `bet-presets` | `[100, 500, 1000, 5000, 10000]` | GUI quick-bet buttons; only the first five are used. |

### Casino leaderboard (`/scasino`)

| Key | Default | Meaning |
|---|---|---|
| `casino-leaderboard.size` | `10` | Rows shown. |
| `casino-leaderboard.title-won` | `<gold><bold>Most points won</bold></gold>` | MiniMessage title of the “won” view. |
| `casino-leaderboard.title-lost` | `<gold><bold>Most points lost</bold></gold>` | MiniMessage title of the “lost” view. |
| `casino-leaderboard.hint` | `<gray>Right-click to switch</gray>` | Hint line. |
| `casino-leaderboard.empty` | `<gray>No bets recorded yet</gray>` | Empty-state line. |

**This whole section is missing from the live config**, so the MiniMessage
defaults above apply.

### Baccarat (`baccarat.*`)

| Key | Default | Meaning |
|---|---|---|
| `hologram-title` | `<gold><bold>Baccarat</bold></gold>` | MiniMessage table title. |
| `bet-time-seconds` | `10` | Betting countdown. |
| `closed-pause-seconds` | `3` | Pause on “Bets closed” before dealing. |
| `deal-delay-ticks` | `30` | Delay between card reveals (20 ticks = 1 s). |
| `result-seconds` | `8` | Result display time if nobody starts a new round. |
| `min-bet` | `100` | Minimum single bet. |
| `banker-commission` | `0.05` | Banker pays 1:1 minus 5%. |
| `tie-payout` | `8` | Tie pays 8:1 profit. |
| `decks` | `8` | Shoe size (restart required). |
| `max-bet-lines` | `8` | Bet lines on the hologram before “+N more”. |
| `hologram-height` | `2.5` | Blocks above the base location. |
| `announce-win-threshold` | `50000` | Broadcast wins above this net. |
| `announce-loss-threshold` | `50000` | Broadcast losses above this net. |
| `messages.win` / `.lose` / `.announce` / `.announce-lose` | MiniMessage strings | `{player}`, `{amount}` (`25k`, `1.5M`). |
| `sound-radius` | `20` | Blocks that hear countdown sounds. |
| `sound-volume` | `0.6` | Sound volume. |
| `sounds.tick` / `.warning` / `.closed` | `block.note_block.hat` / `pling` / `bell` | Countdown sounds. |

### Blackjack (`blackjack.*`)

| Key | Default | Meaning |
|---|---|---|
| `hologram-title` | `<gold><bold>Blackjack</bold></gold>` | MiniMessage table title. |
| `bet-time-seconds` | `10` | Betting countdown. |
| `closed-pause-seconds` | `3` | Pause before dealing. |
| `turn-seconds` | `15` | Per-turn timer; auto-stand on expiry (minimum 5). |
| `deal-delay-ticks` | `20` | Delay between cards. |
| `result-seconds` | `8` | Result display time. |
| `min-bet` | `100` | Minimum bet. |
| `chips` | `[100, 500, 1000, 5000, 10000]` | GUI chip buttons (up to five). |
| `max-players` | `7` | Seats at one table. |
| `decks` | `6` | Shoe size (restart required). |
| `blackjack-payout` | `1.5` | Profit on a natural: `1.5` = 3:2. |
| `dealer-hits-soft-17` | `false` | Dealer stands on all 17 by default. |
| `max-hands` | `4` | Maximum hands after splits. |
| `double-after-split` | `true` | Allow doubling a split hand. |
| `split-aces-one-card` | `true` | Split aces receive one card each. |
| `max-bet-lines` | `8` | Bet lines on the hologram. |
| `hologram-height` | `2.5` | Hologram offset. |
| `announce-win-threshold` / `announce-loss-threshold` | `50000` | Broadcast thresholds. |
| `messages.win` / `.lose` / `.announce` / `.announce-lose` | MiniMessage strings | `{player}`, `{amount}`. |
| `sound-radius` / `sound-volume` | `20` / `0.6` | Sound reach/volume. |
| `sounds.tick` / `.warning` / `.closed` / `.card` | `hat` / `pling` / `bell` / `item.book.page_turn` | Table sounds. |

### Live config vs the jar's shipped `config.yml`

The live snapshot is an older/trimmed config. Compared with the YAML inside the
jar it lacks: `modules.baccarat`, `modules.blackjack`, `autorig`, the whole
`finish-announce` section, the whole `casino-leaderboard` section, and the whole
`baccarat`/`blackjack` sections. Everything missing falls back to the code
defaults listed above. Values that differ where both exist:
`hologram.pointer-scale` is 2.0 live and 3.0 in the jar's shipped YAML (code
fallback 2.0), and live `cooldown-seconds` is 5 versus the code fallback 3.

## Data files and folders

Everything lives under `plugins/SpleensUtils/`:

| Path | Written by | Contents |
|---|---|---|
| `config.yml` | `saveDefaultConfig` | The keys above. |
| `deathblock/data.yml` | `DeathBlockFeature` | `blocks: ["<worldUuid>;x;y;z", …]` for placed death blocks. |
| `parkour/data.yml` | `ParkourFeature` | `courses`, `checkpoints.<n>.{world,x,y,z,course,id,hologram}`, `leaderboards.<entityUuid>: <course>`. |
| `parkour/times.yml` | `ParkourFeature` | `times.<course>.<playerUuid>.{name,ms}` — personal bests. |
| `parkour/runs.yml` | `ParkourFeature` | `runs.<playerUuid>.{course,reached,elapsed,world,x,y,z,yaw,pitch}` — resumable runs. |
| `roulette/wheel.yml` | `RouletteFeature` | World, centre, radius, layout, slot colours, original block data, pointer/title entity UUIDs, pointer index. |
| `roulette/betblocks.yml` | `RouletteFeature` | `blocks.<n>.{world,x,y,z,holo}` — placed betting blocks. |
| `roulette/boards.yml` | `RouletteFeature` | `bets: [<TextDisplay UUID>, …]` — bets holograms. |
| `baccarat/tables.yml` | `BaccaratFeature` | `tables.<id>.hologram.{world,x,y,z}` and `.betblock.*`. |
| `blackjack/tables.yml` | `BlackjackFeature` | Same shape as baccarat. |
| `casino/stats.yml` | `CasinoStats` | `players.<uuid>.{name,won,lost}` — combined casino net totals. |
| `casino/boards.yml` | `CasinoBoards` | `boards.<n>.{world,x,y,z}` plus legacy conversion entries. |

Notes:

- `playermilk` has folder name `playermilk` but writes no files; the folder only
  exists if old-data migration created it.
- On first start of a feature, `copyOldData` copies non-`config.yml` files from
  the old split plugins (`plugins/DeathBlock`, `PlayerMilk`, `Parkour`,
  `Roulette`, `Baccarat`, `Blackjack`) into the matching subfolder, but only if
  that subfolder does not already exist.
- On first run of `casino/stats.yml`, `CasinoStats` imports old
  `plugins/SpleensUtils/roulette/stats.yml` or `plugins/Roulette/stats.yml`
  (`gained`) and `plugins/SpleensUtils/baccarat/stats.yml` or
  `plugins/Baccarat/stats.yml` (`won` + `lost`).
- Roulette bets, baccarat bets and blackjack bets are kept **in memory only**.
  They are refunded on normal disable/table stop, but a hard crash or kill would
  lose staked points. Wheel/table positions and stats are persisted.

## Notable behaviour

### Roulette

- `/sroulette create` builds a ring of coloured concrete around the player,
  records each block's original data, and spawns title/pointer TextDisplays.
  The wheel geometry and colours are restored from `wheel.yml` on start (the
  blocks themselves stay in the world); wheel blocks cannot be broken.
- Betting starts when the first bet is placed; the countdown runs
  `betting-seconds`, then the pointer spins for `spin-seconds` with an
  ease-out hop (at least one full loop, ~60/n loops).
- Bets are taken from Vault at bet time; the minimum is 1 point and there is no
  maximum beyond the player's balance. `bet`/`unbet` accept `k`, `m`, `b`
  suffixes and `all` (whole balance). Removing all bets during the countdown
  cancels it and returns the wheel to idle. Bets are refunded if the wheel is
  removed or the plugin disables.
- Payout is **total return**: `floor(stake × multiplier)`. Red/black return 2×.
  With `payouts.green-auto`, green returns
  `floor((payouts.red × redSlots / greenSlots) × 100) / 100` (e.g. 15 red /
  2 green → 15×); otherwise the fixed `payouts.green`.
- Slots: greens are spaced evenly around the ring, the rest alternate red/black;
  red is `(n − green + 1) / 2` (integer division), black gets the remainder.
- Rigging: after betting closes, any colour with a **single player's** stake
  strictly above the threshold is removed from the possible landing colours; if
  every colour is blocked, the whole wheel is allowed again. The landing colour
  is otherwise uniformly random among the allowed slots.
- Win/loss announcements fire when `net > threshold` or `net < -threshold`
  (strict), using the configured templates, and are sent to all online players
  plus console.
- Countdown announcements go to everyone within `announce-radius` of the wheel
  plus every current bettor.
- `/sroulette betblock` gives a gold block tagged `roulette:bet_block`; placing
  it spawns a “Roulette / Click to bet” hologram. Right-click opens the 54-slot
  GUI; `roulette.admin` holders can break it to remove it.
- `/sroulette board` places a shared bets/results hologram (top 10 by stake,
  total pot, then last round's biggest wins/losses). `board remove` removes the
  nearest within 15 blocks.

### Baccarat

- Table states: waiting → countdown (on first bet) → closed → dealing → result.
  The hologram shows status, the dealt cards, the bet lines (up to
  `max-bet-lines`), the total pot and the payout line
  (`Player 1:1 | Banker 0.95:1 | Tie 8:1`).
- Deals from an 8-deck shoe (SecureRandom, reshuffles below 20 cards) using
  standard baccarat third-card rules (`Dealer.deal`), totals modulo 10.
- Settlement (`Payouts.settle`): player win returns stake + stake; banker
  returns stake + `floor(stake × (1 − commission))`; tie returns stake +
  `stake × tiePayout`; on a tie, player/banker stakes are pushed (returned);
  losing stakes are kept.
- Bets are withdrawn immediately and refunded on table stop/disable; the
  minimum bet is enforced per click/bet.
- Rigging: if a player's **total** round stake exceeds the threshold, the deal is
  redrawn (up to 1000 complete deals) until the outcome is one where every such
  player's net is negative. If no outcome is profitable for the house, the
  least-bad outcomes are allowed. Cards consumed by retries stay consumed.
- `/sbaccarat create` uses the player's position as the hologram base;
  `setbetblock` links the block being looked at; `delete` refunds in-progress
  bets; `reload` reloads config but deck-count changes need a restart.
- Any win/loss above the announce thresholds is broadcast with MiniMessage
  templates.

### Blackjack

- States: waiting → countdown → closed → dealing → playing → dealer → result.
  Each player gets one hand, the dealer gets two cards with one hole card
  hidden until the dealer's turn.
- Actions: hit, stand, double (first two cards, enough balance, optionally after
  split), split (same rank, up to `max-hands`, costs another bet, aces get one
  card each by default). A natural is two cards totalling 21 and pays
  `bet + floor(bet × blackjack-payout)`; a push returns the bet; dealer bust or
  lower total pays 2× the hand; dealer natural beats non-natural hands.
- The active player has `turn-seconds` (minimum 5) to act, then auto-stands;
  a disconnected player also auto-stands.
- Rigging: if any seat's committed stake exceeds the threshold, the dealer's
  hole card and draw sequence are sampled up to 100 times and the plan that
  minimises total payout to the over-threshold seats is used.
- `/sblackjack` mirrors the baccarat admin surface; `delete` refunds bets.

### Parkour

- `/sparkour checkpoint start|finish|1|2|…` gives a
  `LIGHT_WEIGHTED_PRESSURE_PLATE` tagged with PDC `parkour:checkpoint`
  (`course;id`). Placing it registers the checkpoint and spawns a label display.
  Only `parkour.admin` can break plates; explosions and pistons cannot move or
  destroy them.
- Start records the run and a respawn spot; checkpoints update the respawn spot
  and (optionally) announce; finish computes the time, stores a personal best,
  updates leaderboards and (optionally) pays the reward.
- With `require-order: true`, skipping a checkpoint blocks progress and finish;
  with it `false`, only start → finish is required.
- Runs survive quit/restart in `runs.yml`; on join the player is told the course,
  checkpoint and elapsed time. Respawning sends them to the last checkpoint.
- `/sparkour top <course>` prints the top 10; a placed leaderboard TextDisplay
  refreshes when a new best is set.
- Times are formatted `mm:ss.SSS`; `settime` accepts `1:23.456`, `83.5` or `83`.

### Death blocks

- `/deathblock [block] [amount]` gives a named item tagged
  `deathblock:deathblock`. Placing it tracks the block; breaking it drops
  nothing; explosions remove it; pistons are cancelled.
- A 1-tick task kills any non-dead, non-spectator player whose bounding box is
  standing on a tracked block (`setHealth(0)`).

### Player milk

- Right-clicking another player while holding an **empty bucket** replaces it
  with a glinting `MILK_BUCKET` named “<Name>'s Milk”, tagged
  `playermilk:milk_owner`. One bucket is consumed; the milker's cooldown applies
  (silently cancels during cooldown).
- Drinking is intercepted: the vanilla consume is cancelled, the bucket is
  removed, the drinking sound loop plays, then one weighted outcome is rolled
  from `outcomes`. `kill: true` kills the drinker and rewrites the death message
  with `%owner%`.

### Casino leaderboard

- `/scasino leaderboard create` places two TextDisplays (won and lost views) plus
  a 3.5 × 3.2 Interaction entity, with per-player visibility so each player sees
  one view. Right-clicking the interaction switches views (300 ms debounce);
  `/scasino leaderboard remove` removes the nearest within 15 blocks.
- Stats are all-time totals of winning rounds and losing rounds, recorded per
  round from **roulette, baccarat and blackjack** (`CasinoStats.record`). Note
  the `plugin.yml` description says “roulette + baccarat combined”, but blackjack
  also records to the same file.
- `casino/boards.yml` also converts the old roulette leaderboard format
  (Interaction + display UUIDs) on first load.

## Class / package map

Package `me.spleensutils`:

| Class | Role |
|---|---|
| `SpleensUtils` | Plugin main: config, module lifecycle, Vault gating, casino stats/boards bootstrap, legacy data copying, `rigThreshold(game)`. |
| `Feature` | Base class for modules: `Listener` + `TabExecutor`, per-module data folder, config/logger helpers. |
| `DeathBlockFeature` | `/deathblock`, tagged block tracking, kill task, explosion/piston protection. |
| `PlayerMilkFeature` | Bucket milking, milk item PDC, drink interception, weighted effects, death message. |
| `ParkourFeature` | `/sparkour`, courses/checkpoints, plate tags, timers, bests, runs, leaderboards, rewards. |
| `RouletteFeature` | `/sroulette`, wheel build/restore, betting, GUI, spin, payouts, rigging, announcements. |
| `BaccaratFeature` | `/sbaccarat`, table lifecycle and persistence. |
| `BlackjackFeature` | `/sblackjack`, table lifecycle and persistence. |
| `CasinoCommand` | `/scasino leaderboard create / remove`. |
| `CasinoBoards` | Two-view TextDisplay + Interaction casino leaderboard, legacy import/conversion. |
| `CasinoStats` | Combined won/lost totals per player, YAML persistence, legacy import. |
| `Table` | Baccarat round state machine, hologram, bets, settlement, sounds. |
| `BjTable` | Blackjack round state machine, hands, splits/doubles, dealer plan/rigging, settlement. |
| `Dealer` | Baccarat deal + third-card rules, modulo-10 totals, `Deal`/`Reveal` records. |
| `Payouts` | Pure settlement maths and rigged-outcome selection for baccarat. |
| `Shoe` | SecureRandom multi-deck shoe with reshuffle threshold. |
| `Card` | Rank/suit record, baccarat card value, display label. |
| `Choice` | Baccarat outcome enum (PLAYER/BANKER/TIE) with colour and GUI material. |
| `BetGui` | 54-slot baccarat betting GUI. |
| `BjGui` | 54-slot blackjack betting/action GUI. |
| `TableListener` | Baccarat block right-click and GUI click/drag routing. |
| `BjListener` | Blackjack block right-click and GUI click/drag routing. |
| `VaultHook` | Tiny static Vault `depositPlayer` helper (parkour rewards). |
| `Fmt` | Number/compact/ratio formatting helpers. |

Notable nested types: `RouletteFeature.Wheel/Color/State/BlockPos/Result`,
`Table.State/BetLine`, `BjTable.State/Hand/Seat`, `ParkourFeature.Run/SavedRun/Best/Checkpoint`,
`CasinoStats.Entry`, `CasinoBoards.Board/Legacy`, `Payouts.Result`,
`Dealer.Deal/Reveal`, `PlayerMilkFeature.Outcome`, `DeathBlockFeature.BlockPos`.
