package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.ConfigException;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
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

/** /cardadmin - admin and test tools. */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBS = List.of(
            "givecoins", "setcoins", "givepack", "givecard", "info", "simulate", "preview", "reset", "reload");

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
        line(sender, "preview [rarity]", "play the opening animation with a forced best card (gives nothing)");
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
            Msg.info(sender, "  Buylist price: " + Msg.coins(plugin.buylist().price(def, condition)));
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

    /** Plays the opening with a chosen rarity as the best card, to test the rarity climb. Gives nothing. */
    private void preview(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can use this.");
            return;
        }
        if (plugin.openings().isOpening(player.getUniqueId()) || plugin.packs().isBusy(player.getUniqueId())) {
            Msg.error(sender, "You're already opening a pack.");
            return;
        }
        PackDefinition pack = plugin.settings().defaultPack();
        Rarity forced = args.length >= 2 ? Rarity.parse(args[1]) : Rarity.LEGENDARY;
        if (forced == null) {
            Msg.error(sender, "Unknown rarity: " + args[1]);
            return;
        }
        List<CardDefinition> pool = plugin.cards().inSet(pack.set(), forced);
        if (pool.isEmpty()) {
            Msg.error(sender, "This pack's set has no " + forced.displayName() + " cards.");
            return;
        }
        List<PackService.Revealed> cards = new ArrayList<>();
        long now = System.currentTimeMillis();
        List<PackService.Pull> pulls = PackService.roll(pack, plugin.cards(), plugin.settings(),
                ThreadLocalRandom.current());
        // Replace the best pull with the forced rarity, so the climb ends exactly there.
        int best = 0;
        for (int i = 1; i < pulls.size(); i++) {
            if (pulls.get(i).def().rarity().ordinal() >= pulls.get(best).def().rarity().ordinal()) {
                best = i;
            }
        }
        pulls.set(best, new PackService.Pull(pool.get(ThreadLocalRandom.current().nextInt(pool.size())),
                pulls.get(best).condition()));
        for (PackService.Pull pull : pulls) {
            CardRecord fake = new CardRecord(UUID.randomUUID(), pull.def().id(), pull.condition().id(),
                    player.getUniqueId(), CardRecord.ACTIVE, now);
            cards.add(new PackService.Revealed(fake, pull.def(), pull.condition(),
                    plugin.buylist().price(pull.def(), pull.condition())));
        }
        Msg.info(sender, "Preview with a " + forced.displayName() + " card. Nothing will be given.");
        plugin.openings().start(player, player.getUniqueId(), pack, cards, true);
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

    private void reload(CommandSender sender) {
        try {
            plugin.loadConfigs();
            plugin.logExpectedValues();
            plugin.resourcePack().load();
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
                || sub.equals("givepack") || sub.equals("givecard") || sub.equals("reset");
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
        if (args.length == 2 && sub.equals("preview")) {
            List<String> names = new ArrayList<>();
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
