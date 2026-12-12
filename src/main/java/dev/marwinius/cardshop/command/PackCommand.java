package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.PackService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** /pack buy [amount] [pack] | /pack odds [pack] | /pack list */
public final class PackCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public PackCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 && sender instanceof Player player) {
            plugin.menus().packs(player);
            return true;
        }
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "buy" -> {
                if (!(sender instanceof Player player)) {
                    Msg.error(sender, "Only players can buy packs.");
                    return true;
                }
                int amount = 1;
                if (args.length >= 2) {
                    try {
                        amount = Integer.parseInt(args[1]);
                    } catch (NumberFormatException e) {
                        Msg.error(sender, "Not a number: " + args[1]);
                        return true;
                    }
                }
                PackDefinition pack = findPack(sender, args.length >= 3 ? args[2] : null);
                if (pack != null) {
                    plugin.packs().buy(player, pack, amount);
                }
            }
            case "odds" -> {
                PackDefinition pack = findPack(sender, args.length >= 2 ? args[1] : null);
                if (pack != null) {
                    showOdds(sender, pack);
                }
            }
            case "list" -> {
                Msg.info(sender, "Packs for sale:");
                for (PackDefinition pack : plugin.settings().packs().values()) {
                    sender.sendMessage(Component.text("  " + pack.name(), NamedTextColor.GOLD)
                            .append(Component.text(" (" + pack.id() + ") - " + Msg.coins(pack.price())
                                    + " coins, " + pack.size() + " cards", NamedTextColor.GRAY)));
                }
                Msg.info(sender, "Buy with /pack buy [amount]");
            }
            default -> Msg.error(sender, "Usage: /pack <buy|odds|list>");
        }
        return true;
    }

    private PackDefinition findPack(CommandSender sender, String id) {
        if (id == null) {
            return plugin.settings().defaultPack();
        }
        PackDefinition pack = plugin.settings().pack(id);
        if (pack == null) {
            Msg.error(sender, "Unknown pack: " + id);
        }
        return pack;
    }

    private void showOdds(CommandSender sender, PackDefinition pack) {
        Msg.info(sender, pack.name() + " - " + Msg.coins(pack.price()) + " coins");
        int index = 1;
        for (Map<Rarity, Integer> slot : pack.slots()) {
            int total = slot.values().stream().mapToInt(Integer::intValue).sum();
            Component line = Component.text("  Card " + index++ + ": ", NamedTextColor.GRAY);
            boolean first = true;
            for (Map.Entry<Rarity, Integer> entry : slot.entrySet()) {
                if (!first) {
                    line = line.append(Component.text(", ", NamedTextColor.DARK_GRAY));
                }
                first = false;
                line = line.append(Component.text(entry.getKey().displayName() + " "
                        + percent(entry.getValue(), total), entry.getKey().color()));
            }
            sender.sendMessage(line);
        }
        int condTotal = plugin.settings().conditions().values().stream().mapToInt(Condition::weight).sum();
        Component conditions = Component.text("  Condition: ", NamedTextColor.GRAY);
        boolean first = true;
        for (Condition condition : plugin.settings().conditions().values()) {
            if (!first) {
                conditions = conditions.append(Component.text(", ", NamedTextColor.DARK_GRAY));
            }
            first = false;
            conditions = conditions.append(Component.text(condition.name() + " "
                    + percent(condition.weight(), condTotal), condition.color()));
        }
        sender.sendMessage(conditions);
        int oneIn = plugin.settings().gameplay().secretOneIn();
        if (oneIn > 0) {
            sender.sendMessage(Component.text("  Secret card: 1 in " + Msg.coins(oneIn) + " packs",
                    NamedTextColor.AQUA));
        }
    }

    private static String percent(int part, int total) {
        if (total <= 0) {
            return "0%";
        }
        double value = part * 100.0 / total;
        return (value == Math.rint(value) ? String.valueOf((int) value) : String.format(Locale.US, "%.1f", value)) + "%";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Completion.matching(args[0], List.of("buy", "odds", "list"));
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("buy")) {
            return Completion.matching(args[1], List.of("1", "5", "10", String.valueOf(PackService.MAX_BUY)));
        }
        if ((args.length == 2 && args[0].equalsIgnoreCase("odds"))
                || (args.length == 3 && args[0].equalsIgnoreCase("buy"))) {
            return Completion.matching(args[args.length - 1], plugin.settings().packs().keySet());
        }
        return List.of();
    }
}
