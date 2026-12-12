package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.service.BattleService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pick a box and rounds, play the bot or wait for a player. Waiting battles are listed below. */
public final class BattleMenu extends Menu {

    private static final int BOX_SLOT = 11;
    private static final int ROUNDS_SLOT = 13;
    private static final int BOT_SLOT = 15;
    private static final int PLAYER_SLOT = 16;
    private static final int REFRESH_SLOT = 4;

    private final Boxes.Box box;
    private final int rounds;
    private final List<Boxes.Box> choices;
    private final Map<Integer, UUID> waiting = new HashMap<>();

    public BattleMenu(CardShopPlugin plugin, Player viewer, String boxId, int rounds) {
        super(plugin, "Box Battles");
        Boxes boxes = plugin.boxes();
        this.choices = boxes.boxes().values().stream().filter(b -> b.paid() && boxes.available(b)).toList();
        this.box = choices.stream().filter(b -> b.id().equals(boxId)).findFirst().orElse(choices.getFirst());
        this.rounds = rounds;
        long cost = box.price() * rounds;

        set(REFRESH_SLOT, icon(Material.CLOCK, "Refresh", NamedTextColor.AQUA, lore(
                List.of("Higher total value", "takes all the cards."), null, "refresh")));
        set(BOX_SLOT, icon(box.icon(), "Box: " + box.name(), NamedTextColor.GOLD,
                lore(null, List.of(Msg.coins(box.price()) + " coins per round"), "change box")));
        set(ROUNDS_SLOT, icon(Material.HOPPER, "Rounds: " + rounds, NamedTextColor.YELLOW,
                lore(null, List.of("Each side pays " + Msg.coins(cost) + " coins"), "change")));
        set(BOT_SLOT, icon(Material.SKELETON_SKULL, "Play the Card Bot", NamedTextColor.GREEN,
                lore(List.of("Starts right away."), List.of("You pay " + Msg.coins(cost) + " coins"), "play")));
        set(PLAYER_SLOT, icon(Material.PLAYER_HEAD, "Wait for a player", NamedTextColor.GREEN,
                lore(List.of("Everyone is invited.", "You pay when someone joins."), null, "open a battle")));

        int slot = 27;
        for (BattleService.Challenge c : plugin.battles().waiting()) {
            if (slot >= 45) {
                break;
            }
            boolean own = c.host().equals(viewer.getUniqueId());
            set(slot, icon(c.box().icon(), c.hostName() + ": " + c.rounds() + "x " + c.box().name(),
                    own ? NamedTextColor.YELLOW : NamedTextColor.WHITE,
                    lore(null, List.of("Costs " + Msg.coins(c.box().price() * c.rounds()) + " coins"),
                            own ? "cancel" : "join")));
            waiting.put(slot++, c.host());
        }
        backButton();
    }

    private void reopen(Player player, String boxId, int newRounds) {
        player.openInventory(new BattleMenu(plugin, player, boxId, newRounds).getInventory());
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == REFRESH_SLOT) {
            reopen(player, box.id(), rounds);
        } else if (slot == BOX_SLOT) {
            reopen(player, choices.get((choices.indexOf(box) + 1) % choices.size()).id(), rounds);
        } else if (slot == ROUNDS_SLOT) {
            reopen(player, box.id(), rounds % BattleService.MAX_ROUNDS + 1);
        } else if (slot == BOT_SLOT) {
            plugin.battles().bot(player, box, rounds);
        } else if (slot == PLAYER_SLOT) {
            plugin.battles().create(player, box, rounds);
            reopen(player, box.id(), rounds);
        } else if (waiting.containsKey(slot)) {
            plugin.battles().join(player, waiting.get(slot));
        }
    }
}
