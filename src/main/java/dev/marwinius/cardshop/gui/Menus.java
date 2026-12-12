package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Database;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.service.Progress;
import dev.marwinius.cardshop.service.ShopService;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.logging.Level;

/** Opens menus; anything from the database is loaded first. */
public final class Menus {

    /** Coins, XP and today's quest counts of a player. */
    public record Profile(long coins, long xp, Map<String, Integer> quests) {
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
        return c -> {
            Map<String, Integer> quests = new HashMap<>();
            for (String quest : ids) {
                quests.put(quest, Storage.questCount(c, id, Progress.today(), quest));
            }
            return new Profile(Math.max(0, Storage.getCoins(c, id)), Storage.getXp(c, id), quests);
        };
    }

    public void hub(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new HubMenu(plugin, data));
    }

    public void packs(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new PackMenu(plugin, data));
    }

    public void quests(Player player) {
        load(player, profile(player.getUniqueId()), (p, data) -> new QuestMenu(plugin, data));
    }

    public void shop(Player player, String tier) {
        UUID id = player.getUniqueId();
        plugin.shop().settle(List.of(id));
        load(player, c -> new ShopService.View(Storage.listings(c, id),
                        plugin.settings().gameplay().level(Storage.getXp(c, id))),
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
