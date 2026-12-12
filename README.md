# CardShop – test version

Core of **Card Shop Tycoon**, a Minecraft server where you open card packs and run a card business.
This is a **test version**: one pack, 24 cards, card condition and a buylist. Shops, trading and
everything else from the design doc comes later.

- **Server:** Paper 26.3 (Java 25)
- **Storage:** SQLite file `plugins/CardShop/cardshop.db` (built into Paper, nothing to install)

## What's in it

- **1 pack:** *Overworld Starter Pack*, 1,000 coins, 5 cards: 3 Common, 1 Uncommon, 1 Rare-or-better
  (Rare 75%, Epic 20%, Legendary 5%).
- **24 cards:** 12 Common, 6 Uncommon, 3 Rare, 2 Epic, 1 Legendary (`cards.yml`).
- **Condition** ("how good in shape it is"), rolled on every card:
  Mint 5% (×1.5), Near Mint 20% (×1.2), Excellent 35% (×1.0), Good 25% (×0.8), Played 12% (×0.6), Damaged 3% (×0.3).
- **Pack opening ("pack burst"):** right-click a pack and it floats in front of you. Every click does one step:
  1. the pack shakes and bursts into a face-down stack,
  2. the top card flips from back to front (worst card first, best card last),
  3. the card slides down into a row and the next one is on top.
  - **Rarity climb:** a Rare or better card doesn't flip right away. Each click lights its back up one rarity
    higher (Rare → Epic → Legendary → …) with rising sounds, until it reaches the card's real rarity. The next
    click flips it.
  - Sneak + click skips to the end. You can look around but not walk away while opening.
  - Only you see the floating cards. Legendary pulls are announced to the server.
- **Textures:** every card has its own pixel-art texture (frame colour = rarity, dots = rarity level).
  Worse condition shows on the card: worn corners, a crease, a torn corner.
- **Buylist:** the shop always buys cards back for `base value × condition × 35%`.
  In the `/buylist` menu, left-click a card in your inventory to sell it (Epic or better: shift-click).
- **Collection book:** every card you've ever pulled.
- **Anti-dupe:** every card and pack has its own ID in the database. A copied card can't be sold twice,
  a copied pack can't be opened twice. Every coin and card movement is written to an audit log.
- **Nothing gets lost:** if you're offline, dead or your inventory is full when you should get cards or packs,
  they wait in the database and are handed out on join, respawn or with `/claim`. Nothing is dropped on the ground.
- **Protection:** cards and packs can't be crafted (also not via hoppers into a crafter), enchanted, smelted
  or traded to villagers.

## Commands

| Command | What it does |
| --- | --- |
| `/cardshop` | List of commands |
| `/coins` | Your balance (new players start with 10,000 for testing) |
| `/pack buy [amount]` | Buy packs |
| `/pack odds` | Pack odds and condition chances |
| *right-click a pack* | Open it |
| `/buylist` | Price list; click a card in your inventory to sell it |
| `/sell hand` / `/sell all` | Sell cards |
| `/collection` | Cards you've collected |
| `/claim` | Get cards/packs that are waiting for you |

### Admin / test commands (`cardshop.admin`, op by default)

| Command | What it does |
| --- | --- |
| `/cardadmin givecoins <player> <amount>` | Give coins |
| `/cardadmin setcoins <player> <amount>` | Set coins |
| `/cardadmin givepack <player> [amount] [pack]` | Free packs |
| `/cardadmin givecard <player> <card> [condition]` | Create a specific card |
| `/cardadmin info` | Check the card/pack in your hand against the database |
| `/cardadmin simulate [packs]` | Open up to 100,000 packs virtually and show the odds and average value |
| `/cardadmin preview [rarity]` | Play the opening animation with e.g. a Legendary as best card (gives nothing) |
| `/cardadmin reset <player>` | Test reset: voids their cards and packs, clears collection, resets coins |
| `/cardadmin reload` | Reload `config.yml` and `cards.yml` |

On startup and reload the console shows the expected buylist payout per pack, and warns if a pack pays
out more than it costs.

## Resource pack (card textures)

The textures are in `resourcepack/` (made by `tools/generate_resourcepack.py`). Every push to `main` updates the
**latest** release on GitHub with `CardShop.jar` and `CardShop-ResourcePack.zip`.

**CardShop sends the pack to players itself** (`resource-pack.url` in `config.yml`, set to the latest release by
default). On startup it downloads the pack once and works out the sha1, so you never copy a hash.
Leave `resource-pack=` and `resource-pack-sha1=` in `server.properties` **empty**, otherwise players get two prompts.
After a new release, `/cardadmin reload` (or a restart) picks it up. The console logs for each player whether the
pack loaded, was declined or failed.

Testing without the pack? Set `resource-pack.item-models: false`, then cards show as plain paper.

To change or add card art: edit `tools/art.py` (16×16 pixel art per card id), then run
`pip install pillow pyyaml` and `python tools/generate_resourcepack.py`. Cards without art get a "?" placeholder.

If the floating cards show mirrored or from the back, set `opening.display-yaw-offset: 180` in `config.yml`.

## Building

Every push is built by GitHub Actions. The newest jar and resource pack are on the **Releases** page ("latest").

Locally (needs JDK 25):

```
./gradlew build
```

The jar ends up in `build/libs/`. Put it in your server's `plugins/` folder.

## Test checklist

1. Join, `/coins` → 10,000.
2. `/pack buy 3` → 3 packs, 7,000 coins left.
3. Right-click a pack, then keep clicking: burst, flip, slide, ... → 5 cards in your inventory.
4. Hover a card → rarity, condition, buylist price.
5. `/buylist` → click a card in your inventory → coins go up.
6. Copy a card in creative (middle-click) and try to sell both → only one pays, the copy is removed.
7. `/cardadmin simulate 10000` → check the odds look right.
8. Leave the server in the middle of opening a pack → you still have the cards when you rejoin.
9. Fill your inventory, then buy packs → "items are waiting" message; make space and `/claim`.
10. `/cardadmin preview legendary` → rarity climb: Rare → Epic → Legendary, then the flip.
11. `/cardadmin reset <you>` → back to a clean start.

## Known limits of the test version

- Admin commands only work on online players.
- Players in creative mode can read and copy item data, so keep creative for admins.
- Right-click on air with an empty hand sends nothing to the server, so use left-click (or hold an item).
