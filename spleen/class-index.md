# Class index

Per-jar package/class listing with one-line roles, from Procyon 0.6.0
decompilation (2026-12-09). All classes decompiled cleanly. Decompiled sources
are **not** stored in this repo; regenerate them under `/tmp` if needed:

```bash
procyon -o /tmp/spleens/decompiled/SpleensUtils /tmp/spleens/SpleensUtils.jar
```

The `ProcyonInvokeDynamicHelper_*` classes that appear inside a few decompiled
files are decompiler artifacts for `invokedynamic` string concatenation, not
plugin code.

## SpleensUtils.jar — package `me.spleensutils`

Plugin main: `me.spleensutils.SpleensUtils`; 24 top-level classes.

| Class | Kind | Role |
|---|---|---|
| `SpleensUtils` | JavaPlugin | Main: config, module start/stop, Vault gating, `rigThreshold(game)`, casino stats/boards bootstrap, legacy data import, `/scasino` wiring. |
| `Feature` | abstract | Common base for modules: `Listener` + `TabExecutor`, `folderName()`, per-module data folder, config/logger/server accessors. |
| `DeathBlockFeature` | Feature | `/deathblock` item, tracked-block store, 1-tick kill check, break/explosion/piston handling. |
| `PlayerMilkFeature` | Feature | Bucket milking, milk-bucket PDC, consume interception, drink sound loop, weighted outcomes, death message. |
| `ParkourFeature` | Feature | `/sparkour` command surface, course/checkpoint registry, plate placement, timer/respawn/best tracking, leaderboards, rewards. |
| `RouletteFeature` | Feature | `/sroulette`, wheel construction/restore, betting GUI and commands, spin animation, rigging, payouts, holograms/announcements. |
| `BaccaratFeature` | Feature | `/sbaccarat`, baccarat table registry, table persistence, Vault economy access, stats/leaderboard refresh. |
| `BlackjackFeature` | Feature | `/sblackjack`, blackjack table registry, table persistence, Vault economy access, stats/leaderboard refresh. |
| `CasinoCommand` | TabExecutor | `/scasino leaderboard create / remove`. |
| `CasinoBoards` | Listener | Two-view casino leaderboard (TextDisplays + Interaction), per-player view switching, legacy board import/conversion. |
| `CasinoStats` | class | Combined won/lost totals per player, YAML load/save, import from old roulette/baccarat stats. |
| `Table` | class | Baccarat round state machine: betting, dealing/reveal order, hologram text, settlement, sounds, GUI refresh, bet refunds. |
| `BjTable` | class | Blackjack round state machine: dealing, turns, hit/stand/double/split, dealer plan, rigging, settlement, hologram. |
| `Dealer` | utility | Baccarat deal, third-card rules, modulo-10 totals, `Deal`/`Reveal` records. |
| `Payouts` | utility | Pure baccarat settlement maths and rigged-outcome selection. |
| `Shoe` | class | SecureRandom multi-deck card shoe with reshuffle thresholds. |
| `Card` | record | Rank/suit, baccarat value, display label and suit symbols. |
| `Choice` | enum | Baccarat outcomes `PLAYER`/`BANKER`/`TIE` with label, colour and GUI material. |
| `BetGui` | InventoryHolder | 54-slot baccarat bet GUI and click handling. |
| `BjGui` | InventoryHolder | 54-slot blackjack bet/action GUI and click handling. |
| `TableListener` | Listener | Baccarat bet-block right-click and `BetGui` click/drag routing. |
| `BjListener` | Listener | Blackjack bet-block right-click and `BjGui` click/drag routing. |
| `VaultHook` | utility | Static Vault `depositPlayer` wrapper used by parkour rewards. |
| `Fmt` | utility | `num`, `compact`, `ratio` number formatting. |

Nested types:

| Owner | Nested | Role |
|---|---|---|
| `RouletteFeature` | `Color` | Red/black/green slot enum (block material, text colour, label, `parse`). |
| ↳ | `State` | `IDLE`, `BETTING`, `SPINNING`. |
| ↳ | `BlockPos` | World UUID + x/y/z record for wheel and bet blocks. |
| ↳ | `Result` | Player name + net for the results hologram. |
| ↳ | `Wheel` | Wheel geometry: cells, slot starts, originals, pointer/title UUIDs, circle/ring builders, positions. |
| ↳ | `RouletteHolder` | 54-slot GUI holder with selected colour. |
| `ParkourFeature` | `BlockPos` | World UUID + x/y/z for plates. |
| ↳ | `Checkpoint` | Course, id (`start`/`finish`/number), hologram UUID. |
| ↳ | `Best` | Player name + best time in ms. |
| ↳ | `PlateHit` | Debounce record (position + timestamp). |
| ↳ | `SavedRun` | Persisted run: course, reached, elapsed, world/location/yaw/pitch. |
| ↳ | `Run` | Live run: course, start time, reached, respawn location. |
| `DeathBlockFeature` | `BlockPos` | World UUID + x/y/z for tracked blocks. |
| `PlayerMilkFeature` | `Outcome` | Name, chance, kill flag, potion effects. |
| `CasinoStats` | `Entry` | Per-player name, won, lost. |
| `CasinoBoards` | `Board` | Leaderboard location, two TextDisplays, Interaction. |
| ↳ | `Legacy` | Old interaction + display UUIDs pending conversion. |
| `Payouts` | `Result` | Deposit total + net. |
| `Dealer` | `Reveal` | Side (`PLAYER`/`BANKER`) + card, for the reveal order. |
| ↳ | `Deal` | Player/banker hands, reveal order, outcome. |
| `Table` | `State` | `WAITING`, `COUNTDOWN`, `CLOSED`, `DEALING`, `RESULT`. |
| ↳ | `BetLine` | Player name, choice, amount for hologram lines. |
| `BjTable` | `State` | `WAITING`, `COUNTDOWN`, `CLOSED`, `DEALING`, `PLAYING`, `DEALER`, `RESULT`. |
| ↳ | `Hand` | Cards, bet, doubled/fromSplit/done flags, total/bust/natural. |
| ↳ | `Seat` | Player UUID/name, base bet, hands, current hand, committed total. |

## SPlinko.jar — package `com.spleen.plinko`

Plugin main: `com.spleen.plinko.PlinkoPlugin`; 7 top-level classes.

| Class | Kind | Role |
|---|---|---|
| `PlinkoPlugin` | JavaPlugin | Main: settings/multipliers, RTP log, board and placed-block registries, economy, per-player bets, active balls, board create/remove, tagged block items, announcements, formatting/colour helpers. |
| `PlinkoBoard` | class | Board geometry, block build/clear, slot blocks and multiplier labels, bounds/contains, facing from yaw, slot index → `u`. |
| `BallRunner` | BukkitRunnable | One ball: 10 coin flips → slot/multiplier/payout, hop frames, `BlockDisplay` animation, settle (Vault deposit, action bar, announce), early finish. |
| `PlinkoCommand` | TabExecutor | `/splinko spawn/changebetblock/dropblock/remove/list/reload/help`, all `splinko.admin`. |
| `PlinkoListener` | Listener | Bet/drop block right-click, `BetMenu` clicks/drags, block place/break permissions, explosion protection. |
| `BetMenu` | InventoryHolder | 27-slot bet GUI: chips in slots 10–15, all-in at 16, current bet/balance info. |
| `PlinkoBlock` | record | `(type, world, x, y, z, boardId)` with `Type` enum `BET`/`DROP` and location key. |

Nested type: `PlinkoBlock.Type`.

## SShop.jar — package `com.spleen.shop`

Plugin main: `com.spleen.shop.ShopPlugin`; 6 top-level classes.

| Class | Kind | Role |
|---|---|---|
| `ShopPlugin` | JavaPlugin | Main: config/economy, `shop.yml` load/save, custom title/currency, item and decor maps, GUI open/refresh, edit/buy/prompt flows, price parsing, display-item purge, formatting. |
| `ShopMenu` | utility | 45-slot layout, 21 product slots, decor/info/balance/title icons, product lore (price, affordability, edit hints). |
| `ShopHolder` | InventoryHolder | Edit flag, inventory, last-rendered `ShopItem` per position (stale-price check). |
| `ShopItem` | record | `(slot, price, ItemStack)`. |
| `ShopCommand` | TabExecutor | `/shop`, `/shop edit`, `/shop reload`. |
| `ShopListener` | Listener | GUI click/drag/creative cancellation, own-inventory picking, chat prompt capture, close/join/quit purge, display-item drop/pickup guard. |

Nested types: `ShopPlugin.Prompt` (record: type, position, item, expiry) and
`ShopPlugin.PromptType` (`ADD`, `SET_PRICE`, `TITLE`).
