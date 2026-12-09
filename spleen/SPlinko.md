# SPlinko 1.0.0

`SPlinko-1.0.0.jar` — a Plinko gambling game. An admin spawns a peg board; players
right-click a drop block to send a ball down it, and the ball lands in one of 11
slots with a fixed multiplier. Bets and payouts go through Vault, i.e. Guab
points.

| Fact | Value |
|---|---|
| Main class | `com.spleen.plinko.PlinkoPlugin` |
| `api-version` | `26.3` |
| Compiled for | Java 25 |
| Compile deps | Paper API `26.3.build.49-alpha`, VaultAPI 1.7 (both `provided`) |
| Jar | 39 KiB |
| Dependency | `depend: [Vault]` |
| Data folder | `plugins/SPlinko/` |

## Commands

`/splinko` is **admin-only**: every subcommand, including `help`, is gated on
`splinko.admin` (default `op`). Players do not use commands — they right-click the
placed bet/drop blocks.

| Command | Arguments | Permission | Default | Notes |
|---|---|---|---|---|
| `/splinko` | *(none)* | `splinko.admin` | `op` | Prints help. |
| `/splinko help` | — | `splinko.admin` | `op` | Same help text. |
| `/splinko spawn` | — | `splinko.admin` | `op` | Builds a board 8 blocks in front of the player, facing the player's yaw. Fails if it would overlap another board or exceed world height. |
| `/splinko changebetblock` | — | `splinko.admin` | `op` | Gives the tagged “Plinko Change Bet Block” item. |
| `/splinko dropblock` | — | `splinko.admin` | `op` | Gives the tagged “Plinko Drop Block” item; when placed it links to the nearest board within 60 blocks. |
| `/splinko remove` | — | `splinko.admin` | `op` | Removes the nearest board within 40 blocks, its blocks and linked drop blocks. |
| `/splinko list` | — | `splinko.admin` | `op` | Lists board id, world and base coordinates. |
| `/splinko reload` | — | `splinko.admin` | `op` | Reloads `config.yml` and refreshes slot blocks/labels on existing boards. |

## Config keys

The live snapshot is identical to the jar's shipped `config.yml`.

| Key | Default | Meaning |
|---|---|---|
| `multipliers` | `[27, 8, 2.5, 1.2, 0.5, 0.3, 0.5, 1.2, 2.5, 8, 27]` | Payout multiplier for the 11 slots, left to right. Must be exactly 11 values or the defaults are used; negatives are clamped to 0. |
| `default-bet` | `100` | Bet used until the player picks one in the bet GUI. Minimum 1. |
| `chips` | `[100, 500, 1000, 5000, 10000]` | Bet-GUI chip buttons. Positive values only, at most 6 (the sixth material is netherite); “All in” is always added. |
| `row-spacing` | `1.5` | Vertical gap between peg rows, clamped 1.0–2.0 when a board is built. Existing boards keep their stored spacing. |
| `max-balls-per-player` | `5` | Concurrent balls per player (minimum 1). |
| `announce-threshold` | `50000` | Broadcast a single ball's net win/loss at or above this. `<= 0` disables announcements. |
| `messages.big-win` | `&6{player} &ehas won &a{amount} &eplaying plinko!` | Legacy `&` colour codes; `{player}`, `{amount}`. |
| `messages.big-loss` | `&c{player} &7has lost &c{amount} &7playing plinko! &4L NOOB!` | Same placeholders. |
| `blocks.frame` | `NONE` | Frame block around the board. `NONE`/`AIR` = no frame; applied on `/splinko reload`. |
| `blocks.back` | `DARK_OAK_PLANKS` | Backing block. |
| `blocks.peg` | `END_ROD` | Peg block (directional blocks are turned to face the player). |
| `blocks.divider` | `IRON_BARS` | Slot dividers. |
| `blocks.bet` | `GOLD_BLOCK` | Block given by `changebetblock`. |
| `blocks.drop` | `EMERALD_BLOCK` | Block given by `dropblock`. |
| `blocks.ball` | `GOLD_BLOCK` | Block used for the animated ball display. |

Invalid material names fall back to the defaults above. The RTP is printed to the
console on startup and on `/splinko reload`.

## Board construction and use

- `/splinko spawn` picks the cardinal facing from the player's yaw (S/W/N/E) and
  places the base 8 blocks ahead at the player's block Y.
- Geometry: 23 columns wide (`u` from −11 to +11), 10 peg rows (row `r` has
  `r + 1` pegs at `u = 2j − r`), 11 slots at even `u` from −10 to +10, dividers at
  the odd columns. Depth 0 is the back/frame wall; pegs, dividers and slots are at
  depth 1.
- Height: `lastPegV = 4 + ceil(spacing)`; total height
  `lastPegV + round(9 × spacing) + 4` (24 blocks at the default 1.5 spacing).
- Slot blocks and floating multiplier labels are coloured by value: `>= 5` red
  concrete/red text, `>= 1` orange/gold, `< 1` yellow/yellow. A “Plinko” title is
  displayed above the board.
- The bet block is tagged in its PDC (`splinko:item` = `BET`); right-click opens a
  27-slot bet menu with the configured chips (slots 10-15) and “All in” (slot 16).
  The selected bet is stored per player in memory and is **not** persisted across
  restarts.
- The drop block is tagged `DROP` and linked to a board id when placed. Right-click
  it to drop a ball; if there is no linked board it reports “This drop block isn't
  linked to a board”.
- Board blocks and placed blocks are protected from non-admins and from
  explosions. Admins can break a placed block to get the item back. Admins can
  also break individual board blocks, which leaves the board record and the rest
  of the structure in place — use `/splinko remove` to remove the whole board.

## Ball simulation and payout

The outcome is decided when the ball is created, not by physics:

1. Ten independent fair coin flips are made, one per row.
2. `slot = number of “right” flips`, so slot counts follow the binomial
   distribution: out of 1024 runs the slots occur `1, 10, 45, 120, 210, 252, 210,
   120, 45, 10, 1` times.
3. `payout = floor(bet × multipliers[slot])` — this is the **total** returned,
   including the stake. `net = payout − bet`, so a `0.3` slot returns 30% of the
   stake.
4. The ball is a non-persistent `BlockDisplay` (0.5 scale) that teleports along
   3 sub-frames per hop, following the same left/right decisions, with a note-block
   click whose pitch rises by row; it then holds for 8 runnable steps
   (~16 ticks, ≈0.8 s), pays, shows an action bar and announces if the net is
   large enough.

RTP derived from the defaults:

```
ways  = 1, 10, 45, 120, 210, 252, 210, 120, 45, 10, 1   (sum 1024)
contrib = 1×27 + 10×8 + 45×2.5 + 120×1.2 + 210×0.5 + 252×0.3
        + 210×0.5 + 120×1.2 + 45×2.5 + 10×8 + 1×27
      = 1012.6
RTP   = 1012.6 / 1024 = 98.89%   (house edge 1.11%)
```

The code computes exactly this: `sum(ways[i] × multipliers[i]) / 1024`, prints
`Plinko return to player: 98.89% (house edge 1.11%)`, and warns if `multipliers`
does not contain 11 values.

Betting flow (`dropBall`): check economy → check `max-balls-per-player` → take
`bet` with `withdrawPlayer` → create and start the ball. There is no maximum bet
other than the player's balance; the bet is at least 1 and “All in” sets it to
the balance. Win announcements use
`net >= announce-threshold` / `net <= -announce-threshold` and abbreviate amounts
(`25k`, `1.5M`). Removing a board or disabling the plugin calls `finishNow()` on
its balls, which settles any unpaid ball before removing it.

## Data files

Under `plugins/SPlinko/`:

| File | Contents |
|---|---|
| `boards.yml` | `boards.<id>` entries with world, base x/y/z, facing and spacing. |
| `blocks.yml` | `blocks.<n>.{type,world,x,y,z,board}` for placed BET/DROP blocks. |

In-memory only: current bet per player, active balls, next board id (recomputed
from loaded ids).

### Persistence caveat (observed in decompiled code, not runtime-tested)

`saveBoards()` writes keys by concatenation without a dot:

```java
String path = "boards." + board.id();
yaml.set(path + "world", ...);   // "boards.1world"
yaml.set(path, board.baseX());   // "boards.1" = int
```

`loadBoards()` expects `boards.<id>.world` / `.x` / `.y` / `.z` as a section.
The same pattern appears in `saveBlocks()` (`blocks.<n>type`, `blocks.<n>world`,
`blocks.<n>board`). If this behaves as the bytecode suggests, boards and blocks
saved by the plugin will not reload after a restart even though the physical
blocks remain in the world. Check `/splinko list` after a restart and keep a
hand-written/backed-up `boards.yml` if boards must survive. This is a third-party
quirk — do not patch the jar.

## Class map

Package `com.spleen.plinko`:

| Class | Role |
|---|---|
| `PlinkoPlugin` | Main: config/multipliers, RTP log, board and block registries, economy lookup, bets, ball lifecycle, announcements, board build/remove, PDC-tagged block items, formatting/colour helpers. |
| `PlinkoBoard` | Geometry (23 × height, 10 peg rows, 11 slots), block building, slot blocks/labels, bounds/contains, facing from yaw. |
| `BallRunner` | One ball: 10 coin flips → slot, precomputed hop frames, `BlockDisplay` animation, payout and announcement on settle. |
| `PlinkoCommand` | `/splinko spawn/changebetblock/dropblock/remove/list/reload/help`. |
| `PlinkoListener` | Right-click routing for bet/drop blocks, bet-menu clicks/drags, block place/break with `splinko.admin`, explosion protection. |
| `BetMenu` | 27-slot per-player bet selection GUI (chips + all-in). |
| `PlinkoBlock` | Record `(type, world, x, y, z, boardId)` with `BET`/`DROP` enum. |
