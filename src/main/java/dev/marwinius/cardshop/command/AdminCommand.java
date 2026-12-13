package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.ConfigException;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.BuylistService;
import dev.marwinius.cardshop.service.Effects;
import dev.marwinius.cardshop.service.Progress;
import dev.marwinius.cardshop.service.PackService;
import dev.marwinius.cardshop.util.Msg;
import dev.marwinius.cardshop.util.Weighted;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/** /cardadmin - admin and test tools. */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBS = List.of(
            "givecoins", "setcoins", "givepack", "givecard", "givexp", "finishsales", "givekeys", "freebox", "buildshop", "info", "simulate",
            "preview", "reset", "reload");

    private final CardShopPlugin plugin;

    public AdminCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "givecoins" -> coins(sender, args, false);
            case "setcoins" -> coins(sender, args, true);
            case "givepack" -> givePack(sender, args);
            case "givecard" -> giveCard(sender, args);
            case "info" -> info(sender);
            case "simulate" -> simulate(sender, args);
            case "reset" -> reset(sender, args);
            case "preview" -> preview(sender, args);
            case "givexp" -> giveXp(sender, args);
            case "finishsales" -> finishSales(sender, args);
            case "givekeys" -> giveKeys(sender, args);
            case "freebox" -> freeBox(sender, args);
            case "buildshop" -> buildShop(sender, args);
            case "reload" -> reload(sender);
            default -> help(sender);
        }
        return true;
    }

    private void help(CommandSender sender) {
        Msg.info(sender, "Admin commands:");
        line(sender, "givecoins <player> <amount>");
        line(sender, "setcoins <player> <amount>");
        line(sender, "givepack <player> [amount] [pack]");
        line(sender, "givecard <player> <card> [condition]");
        line(sender, "info", "details of the card/pack in your hand");
        line(sender, "simulate [packs] [pack]", "open packs virtually to test the odds");
        line(sender, "preview <all|rarity|grade|levelup>", "watch animations (gives nothing)");
        line(sender, "givexp <player> <amount>", "test levels and unlocks");
        line(sender, "finishsales <player>", "customers buy everything on the shelves now");
        line(sender, "givekeys <player> <amount>", "test key boxes");
        line(sender, "freebox <player>", "make the free box ready again");
        line(sender, "buildshop [1-3] [player] confirm", "build an island shop (level 1-3) here");
        line(sender, "reset <player>", "wipe a player's cards, packs and collection, reset coins");
        line(sender, "reload", "reload config.yml and cards.yml");
    }

    private static void line(CommandSender sender, String usage) {
        line(sender, usage, null);
    }

    private static void line(CommandSender sender, String usage, String what) {
        Component c = Component.text("  /cardadmin " + usage, NamedTextColor.YELLOW);
        if (what != null) {
            c = c.append(Component.text(" - " + what, NamedTextColor.GRAY));
        }
        sender.sendMessage(c);
    }

    // ---- Coins ----

    private void coins(CommandSender sender, String[] args, boolean set) {
        if (args.length < 3) {
            Msg.error(sender, "Usage: /cardadmin " + (set ? "setcoins" : "givecoins") + " <player> <amount>");
            return;
        }
        Player target = online(sender, args[1]);
        Long amount = parseLong(sender, args[2]);
        if (target == null || amount == null) {
            return;
        }
        if (amount < 0 || amount > Storage.MAX_COINS) {
            Msg.error(sender, "Amount must be between 0 and " + Msg.coins(Storage.MAX_COINS) + ".");
            return;
        }
        UUID id = target.getUniqueId();
        String name = target.getName();
        String reason = "admin " + sender.getName();
        if (set) {
            plugin.economy().set(id, amount, reason).whenComplete((ok, error) -> plugin.sync(() -> {
                if (error != null || !Boolean.TRUE.equals(ok)) {
                    Msg.error(sender, "Could not set coins.");
                } else {
                    Msg.ok(sender, name + " now has " + Msg.coins(amount) + " coins.");
                }
            }));
        } else {
            plugin.economy().add(id, amount, reason).whenComplete((balance, error) -> plugin.sync(() -> {
                if (error != null || balance == null || balance < 0) {
                    Msg.error(sender, "Could not give coins.");
                } else {
                    Msg.ok(sender, "Gave " + Msg.coins(amount) + " coins to " + name
                            + " (now " + Msg.coins(balance) + ").");
                }
            }));
        }
    }

    // ---- Packs and cards ----

    private void givePack(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Msg.error(sender, "Usage: /cardadmin givepack <player> [amount] [pack]");
            return;
        }
        Player target = online(sender, args[1]);
        if (target == null) {
            return;
        }
        int amount = 1;
        if (args.length >= 3) {
            Long parsed = parseLong(sender, args[2]);
            if (parsed == null) {
                return;
            }
            amount = (int) Math.max(1, Math.min(PackService.MAX_BUY, parsed));
        }
        PackDefinition pack = args.length >= 4 ? plugin.settings().pack(args[3]) : plugin.settings().defaultPack();
        if (pack == null) {
            Msg.error(sender, "Unknown pack: " + args[3]);
            return;
        }
        int count = amount;
        String name = target.getName();
        plugin.packs().givePacks(target, pack, count,
                () -> Msg.ok(sender, "Gave " + count + "x " + pack.name() + " to " + name + "."),
                () -> Msg.error(sender, "Could not give packs (database error, see console)."));
    }

    private void giveCard(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Msg.error(sender, "Usage: /cardadmin givecard <player> <card> [condition]");
            return;
        }
        Player target = online(sender, args[1]);
        if (target == null) {
            return;
        }
        CardDefinition def = plugin.cards().get(args[2]);
        if (def == null) {
            Msg.error(sender, "Unknown card: " + args[2]);
            return;
        }
        Condition condition;
        if (args.length >= 4) {
            condition = plugin.settings().condition(args[3].toLowerCase(Locale.ROOT));
            if (condition == null) {
                Msg.error(sender, "Unknown condition: " + args[3]);
                return;
            }
        } else {
            Map<Condition, Integer> weights = new LinkedHashMap<>();
            for (Condition c : plugin.settings().conditions().values()) {
                weights.put(c, c.weight());
            }
            condition = Weighted.pick(weights, ThreadLocalRandom.current());
        }
        String name = target.getName();
        plugin.packs().giveCard(target, def, condition,
                () -> Msg.ok(sender, "Gave " + def.name() + " (" + condition.name() + ") to " + name + "."),
                () -> Msg.error(sender, "Could not give the card (database error, see console)."));
    }

    private void info(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can use this.");
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        UUID cardId = plugin.items().cardUuid(hand);
        UUID packId = plugin.items().packUuid(hand);
        if (cardId != null) {
            plugin.database().submit(c -> Storage.getCard(c, cardId)).whenComplete((record, error) -> plugin.sync(() -> {
                if (error != null) {
                    Msg.error(sender, "Database error.");
                } else if (record == null) {
                    Msg.error(sender, "Card " + cardId + " is NOT in the database (fake item).");
                } else {
                    showCard(sender, record);
                }
            }));
        } else if (packId != null) {
            String packType = plugin.items().packId(hand);
            plugin.database().submit(c -> Storage.packStatus(c, packId)).whenComplete((status, error) -> plugin.sync(() -> {
                if (error != null) {
                    Msg.error(sender, "Database error.");
                } else {
                    Msg.info(sender, "Pack " + packId + " (" + packType + "): "
                            + (status == null ? "NOT in database (fake item)" : status));
                }
            }));
        } else {
            Msg.error(sender, "Hold a card or pack in your main hand.");
        }
    }

    private void showCard(CommandSender sender, CardRecord record) {
        CardDefinition def = plugin.cards().get(record.cardId());
        Condition condition = plugin.settings().condition(record.conditionId());
        Msg.info(sender, "Card " + record.uuid());
        Msg.info(sender, "  Type: " + (def == null ? record.cardId() + " (missing from config)" : def.name())
                + ", condition: " + (condition == null ? record.conditionId() : condition.name()));
        String ownerName = plugin.getServer().getOfflinePlayer(record.owner()).getName();
        Msg.info(sender, "  Status: " + record.status() + ", owner: "
                + (ownerName == null ? record.owner().toString() : ownerName));
        if (def != null && condition != null) {
            Msg.info(sender, "  Buylist price: " + Msg.coins(BuylistService.price(def, condition, record.grade(), plugin.settings())));
        }
    }

    // ---- Simulation ----

    private void simulate(CommandSender sender, String[] args) {
        int packs = 1000;
        if (args.length >= 2) {
            Long parsed = parseLong(sender, args[1]);
            if (parsed == null) {
                return;
            }
            packs = (int) Math.max(1, Math.min(PackService.MAX_SIMULATE, parsed));
        }
        PackDefinition pack = args.length >= 3 ? plugin.settings().pack(args[2]) : plugin.settings().defaultPack();
        if (pack == null) {
            Msg.error(sender, "Unknown pack: " + args[2]);
            return;
        }
        Msg.info(sender, "Opening " + Msg.coins(packs) + "x " + pack.name() + " virtually...");
        plugin.packs().simulate(pack, packs).whenComplete((sim, error) -> plugin.sync(() -> {
            if (error != null) {
                Msg.error(sender, "Simulation failed: " + error.getMessage());
                return;
            }
            long cards = (long) sim.packs() * sim.pack().size();
            Msg.ok(sender, "Simulated " + Msg.coins(sim.packs()) + " packs (" + Msg.coins(cards) + " cards)");
            double avgValue = (double) sim.totalValue() / sim.packs();
            double avgBuylist = (double) sim.totalBuylist() / sim.packs();
            Msg.info(sender, String.format(Locale.US, "  Pack price: %,d | avg card value per pack: %,.0f (%.0f%%)",
                    sim.pack().price(), avgValue, avgValue * 100 / sim.pack().price()));
            Msg.info(sender, String.format(Locale.US, "  Avg buylist payout per pack: %,.0f (%.0f%% of price)",
                    avgBuylist, avgBuylist * 100 / sim.pack().price()));
            for (Rarity rarity : Rarity.values()) {
                long n = sim.rarities().getOrDefault(rarity, 0L);
                if (n > 0) {
                    sender.sendMessage(Component.text(String.format(Locale.US, "  %s: %,d (%.2f%% of cards, 1 in %.1f packs)",
                            rarity.displayName(), n, n * 100.0 / cards, (double) sim.packs() / n), rarity.color()));
                }
            }
            List<String> parts = new ArrayList<>();
            for (Map.Entry<String, Long> entry : sim.conditions().entrySet()) {
                Condition condition = plugin.settings().condition(entry.getKey());
                String name = condition == null ? entry.getKey() : condition.name();
                parts.add(String.format(Locale.US, "%s %.1f%%", name, entry.getValue() * 100.0 / cards));
            }
            Msg.info(sender, "  Conditions: " + String.join(", ", parts));
            // Each card of the same rarity should come up about equally often.
            for (Rarity rarity : Rarity.values()) {
                long min = Long.MAX_VALUE;
                long max = 0;
                int kinds = 0;
                for (CardDefinition def : plugin.cards().inSet(sim.pack().set(), rarity)) {
                    long n = sim.cardCounts().getOrDefault(def.id(), 0L);
                    min = Math.min(min, n);
                    max = Math.max(max, n);
                    kinds++;
                }
                if (kinds > 1 && max > 0) {
                    sender.sendMessage(Component.text(String.format(Locale.US,
                            "  %s cards: each pulled %,d to %,d times", rarity.displayName(), min, max),
                            NamedTextColor.DARK_GRAY));
                }
            }
        }));
    }

    /** Plays animations one after the other, clicking by itself. Sneak + click stops. Gives nothing. */
    private void preview(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can use this.");
            return;
        }
        if (plugin.openings().isOpening(player.getUniqueId()) || plugin.packs().isBusy(player.getUniqueId())) {
            Msg.error(sender, "You're already opening a pack.");
            return;
        }
        String what = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "all";
        boolean all = what.equals("all");
        Rarity wanted = Rarity.parse(what);
        if (!all && wanted == null && !what.equals("grade") && !what.equals("levelup")) {
            Msg.error(sender, "Usage: /cardadmin preview <all|rarity|grade|levelup>");
            return;
        }
        Condition condition = plugin.settings().conditions().values().iterator().next();
        List<PackService.Revealed> cards = new ArrayList<>();
        for (Rarity rarity : Rarity.values()) {
            if (!all && rarity != wanted) {
                continue;
            }
            List<CardDefinition> pool = plugin.cards().all().stream().filter(d -> d.rarity() == rarity).toList();
            if (!pool.isEmpty()) {
                CardDefinition def = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
                cards.add(preview(player, def, condition));
            }
        }
        if (wanted != null && cards.isEmpty()) {
            Msg.error(sender, "There are no " + wanted.displayName() + " cards.");
            return;
        }
        List<Consumer<Runnable>> extras = new ArrayList<>();
        if (all || what.equals("grade")) {
            CardDefinition def = plugin.cards().all().iterator().next();
            PackService.Revealed card = preview(player, def, condition);
            extras.add(done -> {
                Player now = plugin.getServer().getPlayer(player.getUniqueId());
                if (now != null) {
                    Msg.info(now, "Preview: grading");
                    Effects.grading(plugin, now, plugin.items().createCardPreview(card.def(), condition, 10), 10, done);
                }
            });
        }
        if (all || what.equals("levelup")) {
            extras.add(done -> {
                Player now = plugin.getServer().getPlayer(player.getUniqueId());
                if (now != null) {
                    Msg.info(now, "Preview: level up");
                    Progress.levelUpEffect(plugin, now, 5);
                    plugin.getServer().getScheduler().runTaskLater(plugin, done, 50L);
                }
            });
        }
        Msg.info(sender, "Preview started, nothing will be given. Sneak + click stops it.");
        plugin.openings().preview(player, plugin.settings().defaultPack(), cards, extras);
    }

    private PackService.Revealed preview(Player player, CardDefinition def, Condition condition) {
        CardRecord fake = new CardRecord(UUID.randomUUID(), def.id(), condition.id(), player.getUniqueId(),
                CardRecord.ACTIVE, System.currentTimeMillis(), 0);
        return new PackService.Revealed(fake, def, condition, plugin.buylist().price(def, condition));
    }

    private void giveXp(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Msg.error(sender, "Usage: /cardadmin givexp <player> <amount>");
            return;
        }
        Player target = online(sender, args[1]);
        Long amount = parseLong(sender, args[2]);
        if (target == null || amount == null) {
            return;
        }
        UUID id = target.getUniqueId();
        var game = plugin.settings().gameplay();
        Progress.Result result = new Progress.Result();
        plugin.database().transaction(c -> {
            Progress.addXp(c, id, Math.max(0, Math.min(amount, 1_000_000L)), game, result);
            return null;
        }).whenComplete((ignored, error) -> plugin.sync(() -> {
            if (error != null) {
                Msg.error(sender, "Could not give XP.");
                return;
            }
            Msg.ok(sender, "Gave XP to " + target.getName() + ".");
            Progress.announce(plugin, plugin.getServer().getPlayer(id), result);
        }));
    }

    private void finishSales(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Msg.error(sender, "Usage: /cardadmin finishsales <player>");
            return;
        }
        Player target = online(sender, args[1]);
        if (target == null) {
            return;
        }
        UUID id = target.getUniqueId();
        plugin.database().submit(c -> {
            Storage.finishListings(c, id, System.currentTimeMillis());
            return null;
        });
        plugin.shop().settle(List.of(id));
        Msg.ok(sender, "Sold everything on " + target.getName() + "'s shelves.");
    }

    private void reset(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Msg.error(sender, "Usage: /cardadmin reset <player>");
            return;
        }
        Player target = online(sender, args[1]);
        if (target == null) {
            return;
        }
        // Remove their card and pack items right away; the database rows are voided below.
        var inv = target.getInventory();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            if (plugin.items().isShopItem(inv.getItem(slot))) {
                inv.setItem(slot, null);
            }
        }
        UUID id = target.getUniqueId();
        String name = target.getName();
        long coins = plugin.settings().startingCoins();
        plugin.database().transaction(c -> {
            Storage.resetPlayer(c, id, coins);
            Storage.audit(c, id, "ADMIN_RESET", "by " + sender.getName());
            return null;
        }).whenComplete((ignored, error) -> plugin.sync(() -> {
            if (error != null) {
                Msg.error(sender, "Reset failed (database error, see console).");
            } else {
                Msg.ok(sender, "Reset " + name + ": cards and packs voided, collection cleared, "
                        + Msg.coins(coins) + " coins.");
            }
        }));
    }

    private void giveKeys(CommandSender sender, String[] args) {
        Player target = args.length >= 3 ? plugin.getServer().getPlayerExact(args[1]) : null;
        int amount = 0;
        try {
            amount = args.length >= 3 ? Integer.parseInt(args[2]) : 0;
        } catch (NumberFormatException ignored) {
            // shows the usage below
        }
        if (target == null || amount < 1 || amount > 1000) {
            Msg.error(sender, "Usage: /cardadmin givekeys <online player> <1-1000>");
            return;
        }
        var id = target.getUniqueId();
        int keys = amount;
        plugin.database().transaction(c -> {
            Storage.setStat(c, id, "keys", Storage.getStat(c, id, "keys") + keys);
            Storage.audit(c, id, "KEYS_ADMIN_GIVE", String.valueOf(keys));
            return null;
        }).whenComplete((ignored, error) -> plugin.sync(() -> {
            if (error != null) {
                Msg.error(sender, "That didn't work, see the console.");
                plugin.getLogger().severe("Giving keys failed: " + error);
            } else {
                Msg.ok(sender, "Gave " + keys + " key(s) to " + target.getName() + ".");
            }
        }));
    }

    private void freeBox(CommandSender sender, String[] args) {
        Player target = args.length >= 2 ? plugin.getServer().getPlayerExact(args[1]) : null;
        if (target == null) {
            Msg.error(sender, "Usage: /cardadmin freebox <online player>");
            return;
        }
        var id = target.getUniqueId();
        plugin.database().transaction(c -> {
            Storage.setStat(c, id, "free_next", 0);
            return null;
        }).whenComplete((ignored, error) -> plugin.sync(() -> {
            if (error != null) {
                Msg.error(sender, "That didn't work, see the console.");
                plugin.getLogger().severe("Resetting the free box failed: " + error);
            } else {
                Msg.ok(sender, target.getName() + "'s free box is ready.");
            }
        }));
    }

    /** /cardadmin buildshop [player] [confirm] */
    private void buildShop(CommandSender sender, String[] args) {
        if (!(sender instanceof Player admin)) {
            Msg.error(sender, "Only players can build a shop (it is built where you stand).");
            return;
        }
        boolean confirm = false;
        Player owner = admin;
        int level = 1;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("confirm")) {
                confirm = true;
            } else if (args[i].matches("[1-9]")) {
                level = Math.min(dev.marwinius.cardshop.service.ShopBuilder.MAX_LEVEL, Integer.parseInt(args[i]));
            } else {
                owner = plugin.getServer().getPlayerExact(args[i]);
                if (owner == null) {
                    Msg.error(sender, "Player " + args[i] + " is not online.");
                    return;
                }
            }
        }
        if (!confirm) {
            plugin.shopBuilder().describe(admin, level);
            return;
        }
        plugin.shopBuilder().buildHere(admin, owner, level);
    }

    private void reload(CommandSender sender) {
        try {
            plugin.loadConfigs();
            plugin.logExpectedValues();
            plugin.resourcePack().load();
            plugin.customers().loadConfig();
            Msg.ok(sender, "Reloaded: " + plugin.cards().size() + " cards, "
                    + plugin.settings().packs().size() + " pack(s).");
        } catch (ConfigException e) {
            Msg.error(sender, "Config error, kept the old config: " + e.getMessage());
        }
    }

    // ---- Helpers ----

    private Player online(CommandSender sender, String name) {
        Player player = plugin.getServer().getPlayerExact(name);
        if (player == null) {
            Msg.error(sender, "Player not online: " + name);
        }
        return player;
    }

    private static Long parseLong(CommandSender sender, String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            Msg.error(sender, "Not a number: " + raw);
            return null;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Completion.matching(args[0], SUBS);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        boolean takesPlayer = sub.equals("givecoins") || sub.equals("setcoins")
                || sub.equals("givepack") || sub.equals("givecard") || sub.equals("reset")
                || sub.equals("givexp") || sub.equals("finishsales")
                || sub.equals("givekeys") || sub.equals("freebox");
        if (args.length == 2 && takesPlayer) {
            return Completion.players(plugin, args[1]);
        }
        if (args.length == 3 && sub.equals("givecard")) {
            List<String> ids = new ArrayList<>();
            for (CardDefinition def : plugin.cards().all()) {
                ids.add(def.id());
            }
            return Completion.matching(args[2], ids);
        }
        if (args.length == 4 && sub.equals("givecard")) {
            return Completion.matching(args[3], plugin.settings().conditions().keySet());
        }
        if ((args.length == 4 && sub.equals("givepack")) || (args.length == 3 && sub.equals("simulate"))) {
            return Completion.matching(args[args.length - 1], plugin.settings().packs().keySet());
        }
        if (sub.equals("buildshop") && args.length >= 2) {
            List<String> options = new ArrayList<>(List.of("confirm", "1", "2", "3"));
            if (args.length == 2) {
                options.addAll(Completion.players(plugin, ""));
            }
            return Completion.matching(args[args.length - 1], options);
        }
        if (args.length == 2 && sub.equals("preview")) {
            List<String> names = new ArrayList<>(List.of("all", "grade", "levelup"));
            for (Rarity rarity : Rarity.values()) {
                names.add(rarity.name().toLowerCase(Locale.ROOT));
            }
            return Completion.matching(args[1], names);
        }
        if (args.length == 2 && sub.equals("simulate")) {
            return Completion.matching(args[1], List.of("100", "1000", "10000"));
        }
        return List.of();
    }
}
