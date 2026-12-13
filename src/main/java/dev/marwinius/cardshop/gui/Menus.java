package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.db.Database;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.service.Progress;
import dev.marwinius.cardshop.service.ShopService;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.logging.Level;

/** Opens menus; anything from the database is loaded first. */
public final class Menus {

    /** Coins, XP, today's quest counts and saved stats (keys, prestige, upgrades) of a player. */
    public record Profile(long coins, long xp, Map<String, Integer> quests, Map<String, Long> stats) {

        public long stat(String name) {
            return stats.getOrDefault(name, 0L);
        }
    }

    private final CardShopPlugin plugin;

    public Menus(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    private <T> void load(Player player, Database.SqlWork<T> work, BiFunction<Player, T, Menu> menu) {
        UUID id = player.getUniqueId();
        plugin.database().submit(work).whenComplete((data, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online == null || plugin.openings().isOpening(id)) {
                return;
            }
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not load a menu for " + id, error);
                Msg.error(online, "Could not load that menu.");
                return;
            }
            online.openInventory(menu.apply(online, data).getInventory());
        }));
    }

    private Database.SqlWork<Profile> profile(UUID id) {
        List<String> ids = plugin.settings().gameplay().quests().stream().map(q -> q.id()).toList();
        List<String> stat = new ArrayList<>(List.of("keys", "prestige", "free_next", "to_inv"));
        plugin.boxes().upgrades().keySet().forEach(upgrade -> stat.add("up_" + upgrade));
        return c -> {
            Map<String, Integer> quests = new HashMap<>();
            for (String quest : ids) {
                quests.put(quest, Storage.questCount(c, id, Progress.today(), quest));
            }
            Map<String, Long> stats = new HashMap<>();
            for (String name : stat) {
                stats.put(name, Storage.getStat(c, id, name));
            }
            stats.put("island_level", (long) Storage.islandLevel(c, id));
            stats.put("rating", (long) ShopService.rating(c, id));
            return new Profile(Math.max(0, Storage.getCoins(c, id)), Storage.getXp(c, id), quests, stats);
        };
    }

    public void hub(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new HubMenu(plugin, data));
    }

    public void packs(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new PackMenu(plugin, data));
    }

    public void boxes(Player player) {
        boxes(player, 1);
    }

    public void boxes(Player player, int amount) {
        load(player, profile(player.getUniqueId()), (p, data) -> new BoxesMenu(plugin, data, amount));
    }

    public void battles(Player player) {
        player.openInventory(new BattleMenu(plugin, player, null, 1).getInventory());
    }

    public void upgrades(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new UpgradesMenu(plugin, data));
    }

    public void upgrader(Player player, int page) {
        UUID id = player.getUniqueId();
        load(player, c -> Storage.storedCards(c, id), (p, stored) -> new UpgraderMenu(plugin, stored, page));
    }

    public void storage(Player player, int page) {
        UUID id = player.getUniqueId();
        load(player, c -> Map.entry(Storage.storedCards(c, id), Storage.getStat(c, id, "to_inv") == 1),
                (p, data) -> new StorageMenu(plugin, data.getKey(), data.getValue(), page));
    }

    /** One card rack: its 4 spots and the stored cards to put on it. */
    public void rack(Player player, int rack, String tier, boolean fromWorld, int page) {
        UUID id = player.getUniqueId();
        var game = plugin.settings().gameplay();
        load(player, c -> new RackMenu.Data(Storage.storedCards(c, id), ShopService.slots(Storage.listings(c, id)),
                        ShopService.openShelves(c, id, game)),
                (p, data) -> new RackMenu(plugin, data, rack, plugin.customers().displayName(id, rack), tier,
                        fromWorld, page));
    }

    /** The shops of all players, best first. */
    public void islands(Player player) {
        load(player, c -> Storage.islands(c, 36), (p, rows) -> new IslandsMenu(plugin, p, rows));
    }

    public void quests(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new QuestMenu(plugin, data));
    }

    public void shop(Player player, String tier) {
        UUID id = player.getUniqueId();
        plugin.shop().settle(List.of(id));
        var boxes = plugin.boxes();
        load(player, c -> new ShopService.View(id, Storage.listings(c, id),
                        plugin.settings().gameplay().level(Storage.getXp(c, id)),
                        (int) Storage.getStat(c, id, "up_" + Boxes.SHELVES),
                        boxes.amount(Boxes.PRICE, (int) Storage.getStat(c, id, "up_" + Boxes.PRICE))),
                (p, view) -> new ShopMenu(plugin, view, tier));
    }

    public void buylist(Player player, String set) {
        player.openInventory(new BuylistMenu(plugin, set).getInventory());
    }

    public void collection(Player player, String set) {
        load(player, c -> Storage.getCollection(c, player.getUniqueId()),
                (p, owned) -> new CollectionMenu(plugin, owned, set));
    }
}
