# CardShop – test version

**Card Shop Tycoon**, a Minecraft server where you open card packs and run a card business.
This is a **test version**.

- **Server:** Paper 26.3 (Java 25)
- **Storage:** SQLite file `plugins/CardShop/cardshop.db` (built into Paper, nothing to install)

> **Updating from 0.2:** delete `plugins/CardShop/config.yml` and `cards.yml` once, so the new defaults are written.

## The game loop

Buy packs → open them → put the good cards on your shelves (or sell instantly) → earn coins and XP →
unlock more shelves and better packs → complete sets.

| Pack | Price | Level | Cards |
| --- | --- | --- | --- |
| Ocean | 500 | 1 | 4 |
| Overworld Starter | 1,000 | 1 | 5 |
| Nether | 2,500 | 5 | 5 |
| End | 6,000 | 10 | 5 (only pack with a Mythic) |

- **Secret card:** every pack has a 1 in 1,000 chance to turn its best card into **The Glitch**.
- **Your shop** (`/shop`): pick Quick (50%, ~2 min), Fair (70%, ~10 min) or Premium (90%, ~30 min).
  No NPCs or entities: a sale is a stored timestamp, checked every 10 seconds for online players.
- **Grading** (`/grade`): once per card, 10% fee, grade 5-10 changes the value.
- **Quests** (`/quests`): three per day. **Set rewards:** paid once per completed set.
- **Menus:** `/cardshop` opens everything.
- **Animations:** bigger for every rarity. Sneak + click skips.

## Also in it

- **Condition** rolled on every card: Mint ×1.5 down to Damaged ×0.3, visible on the texture.
- **Buylist:** always buys cards back for `value × 35%`.
- **Anti-dupe:** every card and pack has its own ID in the database; every coin and card movement is logged.
- **Nothing gets lost:** items wait in the database if you're offline, dead or full (`/claim`).
- **Protection:** cards and packs can't be crafted, enchanted, smelted or traded to villagers.

## Commands

| Command | What it does |
| --- | --- |
| `/cardshop` | Main menu |
| `/shop` | Your card shop |
| `/grade` | Grade the card in your hand |
| `/quests` | Daily quests |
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
| `/cardadmin preview all` | Plays every animation in a row, clicking by itself (gives nothing) |
| `/cardadmin preview <rarity\|grade\|levelup>` | One animation, e.g. `preview secret` |
| `/cardadmin givexp <player> <amount>` | Test levels and unlocks |
| `/cardadmin finishsales <player>` | Customers buy everything on the shelves now |
| `/cardadmin reset <player>` | Test reset: voids their cards and packs, clears collection, resets coins |
| `/cardadmin reload` | Reload `config.yml` and `cards.yml` |

On startup and reload the console shows the expected buylist payout per pack, and warns if a pack pays
out more than it costs.

## Boxes, battles and upgrades (`boxes.yml`)

- `/boxes`: a free box every 15 minutes, paid boxes, key boxes and one weekly box, opened on a spinning reel (up to 10 at once)
- `/storage`: stored cards (take out, sell); choose whether new cards go to storage or inventory
- `/battle`: both open the same boxes, the higher total value takes all cards; against players or a bot
- `/upgrader`: bet a stored card for a better one, odds shown on a wheel
- `/upgrades`: luck, shelves, faster and richer customers, free box timer, and prestige
- Admin: `/cardadmin givekeys <player> <amount>`, `/cardadmin freebox <player>`

## Shop in the world (`/shop help`)

Players mark a counter, a door, optional path corners and up to 3 card racks (4 cards each, a 3D model from the
resource pack). Right-click a rack to fill it from storage or the inventory, or "Fill the rack" with your cheapest cards. Villager customers walk in, look at the
cards, buy the card that is due, hold it and walk out. Rare and better pulls get a bigger reaction.

Performance: a shop is only active while a player is within `shop-world.view-distance` of its counter. Customers
have no AI, are moved along the path once per tick, are never saved to the world and are capped
(`customers-per-shop`, `max-customers`). Without anyone nearby, sales happen in the background as before.

## Resource pack (card textures)

The textures are in `resourcepack/` (made by `tools/generate_resourcepack.py`). Every push to `main` updates the
**latest** release on GitHub with `CardShop.jar` and `CardShop-ResourcePack.zip`.

**CardShop sends the pack to players itself** from `resource-pack.url`. Pushes to `new-gamemode` update the
**gamemode** release, which is the default link on this branch. Leave `resource-pack=` in `server.properties`
empty, otherwise players get two prompts.

The pack is also inside the jar: set `resource-pack.host.enabled: true` to serve it from the plugin instead
(open `resource-pack.host.port`, default 8163).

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
10. `/cardadmin preview all` → every animation plays; sneak + click stops it.
11. `/shop` → click a card in your inventory → `/cardadmin finishsales <you>` → coins arrive.
12. Hold a card, `/grade` → spin, grade, new value on the card. A second `/grade` is refused.
13. `/cardadmin givexp <you> 6000` → level 5, Nether pack unlocked, more shelves.
14. `/cardadmin reset <you>` → back to a clean start.

## Known limits of the test version

- Admin commands only work on online players.
- Players in creative mode can read and copy item data, so keep creative for admins.
- Right-click on air with an empty hand sends nothing to the server, so use left-click (or hold an item).
