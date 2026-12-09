# SShop 1.0.0

`SShop-1.0.0.jar` — a chest-GUI shop. Players open `/shop` and click items to buy
them with Vault balance (Guab points). Items and prices are administered in game
with `/shop edit` or by editing `shop.yml`.

| Fact | Value |
|---|---|
| Main class | `com.spleen.shop.ShopPlugin` |
| `api-version` | `26.3` |
| Compiled for | Java 25 |
| Compile deps | Paper API `26.3.build.49-alpha`, VaultAPI 1.7 (both `provided`) |
| Jar | 29 KiB |
| Dependency | `depend: [Vault]` |
| Data folder | `plugins/SShop/` |

## Commands

| Command | Usage | Permission | Default | Notes |
|---|---|---|---|---|
| `/shop` | `/shop` | — | — | Opens the 45-slot shop GUI. Player-only; console gets “Only players can open the shop.” |
| `/shop edit` | `/shop edit` | `shop.edit` | `op` | Opens the same GUI in edit mode. Player-only. |
| `/shop reload` | `/shop reload` | `shop.edit` | `op` | Reloads `config.yml` and `shop.yml`, then re-renders open shop views. |
| `/shop <anything else>` | — | — | — | Prints the usage line. |

`plugin.yml` declares only `shop.edit` (`default: op`); `/shop` itself has no
permission node, so everyone may browse and buy. `shop.edit` is re-checked by the
click handlers as well as by the command.

## Config keys

The live snapshot is identical to the jar's shipped `config.yml`.

| Key | Default | Meaning |
|---|---|---|
| `title` | `"&6&lShop"` | Default GUI title. Legacy `&` colour codes. Overridden by a custom title stored in `shop.yml`. |
| `currency` | `"points"` | Word used for the currency in prices and messages. |

## `shop.yml`

`shop.yml` lives at `plugins/SShop/shop.yml` and is the real item/price data.

```yaml
version: 2
title: "&6&lShop"          # optional; only present after a custom title is set
decor:
  "0": YELLOW_STAINED_GLASS_PANE
  "8": YELLOW_STAINED_GLASS_PANE
items:
  "0":
    price: 2500            # long, >= 1, for the whole stack shown
    item:                  # Bukkit-serialised ItemStack
      ==: org.bukkit.inventory.ItemStack
      v: <data version>
      type: <MATERIAL>
      amount: <1..max stack>
      meta: ...            # display-name, lore, enchantments, custom-model-data,
                           # item-model, PersistentDataContainer, ...
```

This snippet is illustrative, not literal: `item:` is the full Bukkit
`ItemStack` serialisation, so the `meta` keys depend on the item.

- `items.<slot>` slots are numbered **0–20** (21 products). They map onto the
  5-row chest as rows 2–4, columns 2–8 (`ShopMenu.invSlot`); slot 21+ is skipped
  with a warning.
- `decor.<slot>` paints any non-product frame slot with a material. Unpainted
  slots use yellow stained glass at the four corners and black stained glass
  elsewhere.
- `item:` is a complete serialised `ItemStack`, not a flat list of fields. Any
  `ItemMeta` the stack has — display name, lore, amount, enchantments, custom
  model data, item model, attribute modifiers, PDC — is stored and displayed
  unchanged.
- A `version` below 2 is treated as the old layout: entries are loaded in file
  order and compacted into positions 0–20, then the file is rewritten as v2.
- Entries with a missing/invalid item or a price below 1 are skipped with a
  console warning.

## How the GUI edits and saves

`/shop edit` opens a 45-slot inventory whose holder is a `ShopHolder(edit=true)`.

- **Product grid:** positions 0–20 (as above). Empty product slots show “Empty
  slot”, filled slots show the item with a `Price: <n> points` lore line.
- **Info slot 4:** edit-mode instructions; in browse mode it is a nether star
  “Shop” icon.
- **Slot 40:** in browse mode, the player's balance; in edit mode, a name tag
  “Shop title”. Clicking it starts a chat prompt for the title (60 characters
  max; `default` resets to the config title; `cancel` aborts).
- **Frame/decor slots:** every slot that is not a product, slot 4 or slot 40.
  Left-click paints the slot with the currently picked item's material;
  shift-left paints the whole frame; right-click resets one slot; shift-right
  resets all decor.

Editing a product:

1. Click an item in your own inventory to pick it up as the template (a clone is
   kept). Items with container/bundle contents or an invalid stack size are
   rejected.
2. Click an **empty** product slot → chat prompt: “Type the price … in chat (for
   the whole stack). You can use 500, 2.5k or 1m.” → the entry is added.
3. Click an **occupied** product slot with nothing picked → price prompt to
   change the price.
4. Shift-click an occupied product slot → removes it from the shop.
5. `cancel` aborts a prompt and returns to the editor; prompts expire after 120
   seconds, at which point the edit is cancelled (the editor is not reopened).
   The picked item is cleared when a prompt starts.

Every change calls `saveShop()` immediately and `refreshOpen()` so other viewers
see it. Price parsing (`parsePrice`) accepts `,`/`_` separators, a trailing
`k`/`m`/`b`, requires `1 ≤ price ≤ 10^15`, and rounds to a whole number.

## Buying and the Vault path

1. Left-click or shift-left a product (browse mode only). There is no quantity
   selector: one click buys the whole shown stack for its price.
2. A 400 ms per-player cooldown drops rapid repeat clicks.
3. The item shown in the holder is compared with the current `shop.yml` entry
   (`ShopItem.equals`); if it changed, the purchase is refused with “That item
   just changed. Check the new price.” and the view re-renders.
4. `canFit` checks the player's storage contents for room; if not, “Your
   inventory is full”.
5. `economy.has(player, price)` → `economy.withdrawPlayer(player, price)`.
   Failure messages are action-bar only (“You need N points”, “Couldn't take the
   payment”).
6. The item is added; any leftovers are dropped at the player. If adding throws,
   the price is refunded and the error is logged.
7. Success plays an XP-orb sound and shows “Bought Nx <item> for N points”.

There is no stock, no sell-back and no per-player purchase limit. SShop itself
keeps no transaction log; the only record is the Vault withdrawal in the economy
plugin.

## Notable quirks

- **Price is per shown stack**, not per unit: a 16× item priced 2500 charges 2500
  for all 16.
- **Display items** (the icons rendered in the GUI) carry PDC `sshop:display` and
  are purged from player inventories on close, join and quit; they cannot be
  dropped or picked up. This prevents players keeping GUI icons.
- **Custom title precedence:** a `title` in `shop.yml` wins over `config.yml`;
  `default` in the title prompt removes it.
- **Frames are data:** decor materials live in `shop.yml`, so `/shop reload`
  preserves them.
- `/shop reload` reloads both files. Hand-editing `shop.yml` (then
  `/shop reload`) is the safer route; see the persistence caveat below before
  relying on `/shop edit`.

### Persistence caveat (observed in decompiled code, not runtime-tested)

`saveShop()` writes item keys by concatenation without a dot:

```java
String path = "items." + shopItem.slot();
yaml.set(path + "price", shopItem.price());  // "items.0price"
yaml.set(path + "item",  shopItem.item());   // "items.0item"
```

`loadShop()` iterates `items` keys, requires each key to parse as an integer, and
reads `items.<slot>.price` / `.item` from a subsection. With the bytecode as
written, a file saved by `/shop edit` would contain `items.0price` (key
`0price`), which the loader skips as “not a number” — i.e. in-game edits may not
survive a reload/restart. The `version: 2` written by the same method prevents
the legacy compaction fallback from rescuing them.

Practical consequence: **keep a copy of `shop.yml` before editing**, prefer
hand-edited entries in the `items.<slot>.price` / `items.<slot>.item` shape, and
check the file (and the shop) after using `/shop edit`. This is a third-party
quirk; the jar is not modified by this repo.

## Engagement Ring (`guabmarriage:engagement_ring`)

SShop has **no ring-specific code** — it is just another entry. The ring item is
created by GuabMarriage with:

- PDC key `guabmarriage:engagement_ring` (the plugin detects this on right-click),
- item model `guab:wedding_ring` (the resource-pack 3D ring model).

Because SShop serialises the whole `ItemStack`, both survive as opaque item data;
the editor template is `clicked.clone()`, so it never rebuilds the item from flat
fields and cannot drop the PDC or item model. The live entry is a normal
`items.<slot>.price` + `items.<slot>.item` pair in `plugins/SShop/shop.yml`
(slot 1 by default per the repo README).

Live file and backup:

- live data: `plugins/SShop/shop.yml`;
- mirror/backup of the exact ring entry:
  `plugins/GuabMarriage/engagement-ring-shop.yml`, written by the op-only
  `/marriagering export`;
- GuabMarriage also refreshes `engagement-ring-shop.yml` on startup when it is
  missing or differs from the current ring item definition, so a fresh install
  gets the file automatically;
- if the shop is ever reset, restore that entry into `shop.yml` (or run
  `/marriagering export` again) and run `/shop reload`;
- back up `shop.yml` with a dated copy before editing it.

## Class map

Package `com.spleen.shop`:

| Class | Role |
|---|---|
| `ShopPlugin` | Main: config/economy, `shop.yml` load/save, title/currency, item and decor maps, GUI open/refresh, edit/buy/prompt logic, price parsing, display-item purge, formatting. |
| `ShopMenu` | Slot geometry (21 product slots in a 45-slot chest), rendering of products/frames/info/balance, price and “click to buy” lore. |
| `ShopHolder` | `InventoryHolder` carrying edit mode, the inventory and the last-rendered `ShopItem` per position (used for the stale-price check). |
| `ShopItem` | Record `(slot, price, ItemStack)`. |
| `ShopCommand` | `/shop`, `/shop edit`, `/shop reload`. |
| `ShopListener` | GUI click/drag/creative cancellation, own-inventory pick-up, chat prompts, close/join/quit purge, display-item drop/pickup protection. |
| `ShopPlugin.Prompt` / `PromptType` | Pending chat prompt (`ADD`, `SET_PRICE`, `TITLE`) with a 120 s expiry. |
