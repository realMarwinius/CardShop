package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.gui.WheelMenu;
import dev.marwinius.cardshop.item.ItemFactory;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.PackService.Pull;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Shop upgrades, prestige and the upgrader. */
public final class UpgradeService {

    /** What a card can be turned into with one multiplier. */
    public record Offer(CardDefinition target, Condition condition, long value, double chance) {
    }

    private final CardShopPlugin plugin;

    public UpgradeService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public void buy(Player player, Boxes.Upgrade upgrade) {
        UUID id = player.getUniqueId();
        plugin.actions().run(player, c -> {
            int level = (int) Storage.getStat(c, id, "up_" + upgrade.id());
            if (level >= upgrade.max()) {
                throw new Refused("That upgrade is already maxed.");
            }
            long cost = upgrade.costOf(level + 1);
            if (!Storage.trySpend(c, id, cost)) {
                throw new Refused("You need " + Msg.coins(cost) + " coins for that.");
            }
            Storage.setStat(c, id, "up_" + upgrade.id(), level + 1);
            Storage.audit(c, id, "UPGRADE", upgrade.id() + " " + (level + 1) + " for " + cost);
            return level + 1;
        }, (online, level) -> {
            if (online != null) {
                Msg.ok(online, upgrade.name() + " is now level " + level + ".");
                online.playSound(online.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.6f);
                plugin.menus().upgrades(online);
            }
        });
    }

    /** Back to level 1 for permanent luck and keys. */
    public void prestige(Player player) {
        UUID id = player.getUniqueId();
        Boxes boxes = plugin.boxes();
        var game = plugin.settings().gameplay();
        plugin.actions().run(player, c -> {
            int prestige = (int) Storage.getStat(c, id, "prestige");
            if (prestige >= boxes.prestigeMax()) {
                throw new Refused("You are at the highest prestige.");
            }
            if (game.level(Storage.getXp(c, id)) < boxes.prestigeLevel()) {
                throw new Refused("You need level " + boxes.prestigeLevel() + " to prestige.");
            }
            Storage.setXp(c, id, 0);
            Storage.setStat(c, id, "prestige", prestige + 1);
            Storage.setStat(c, id, "keys", Storage.getStat(c, id, "keys") + boxes.prestigeKeys());
            Storage.audit(c, id, "PRESTIGE", String.valueOf(prestige + 1));
            return prestige + 1;
        }, (online, prestige) -> {
            if (online != null) {
                Msg.ok(online, "Prestige " + prestige + "! More luck and +" + boxes.prestigeKeys() + " keys.");
                online.playSound(online.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                plugin.menus().upgrades(online);
            }
        });
    }

    /** The cheapest card worth at least value x multiplier, or null if there is none. */
    public Offer offer(long value, double multiplier) {
        Settings settings = plugin.settings();
        Condition condition = settings.conditions().values().stream()
                .filter(c -> c.multiplier() == 1.0).findFirst()
                .orElse(settings.conditions().values().iterator().next());
        long wanted = (long) Math.ceil(value * multiplier);
        long best = Long.MAX_VALUE;
        List<CardDefinition> targets = new ArrayList<>();
        for (CardDefinition def : plugin.cards().all()) {
            long worth = ItemFactory.cardValue(def, condition);
            if (def.rarity() == Rarity.SECRET || worth < wanted || worth > best) {
                continue;
            }
            if (worth < best) {
                best = worth;
                targets.clear();
            }
            targets.add(def);
        }
        if (targets.isEmpty()) {
            return null;
        }
        CardDefinition target = targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
        double chance = (double) value / best * (1 - plugin.boxes().houseEdge());
        return new Offer(target, condition, best, Math.min(0.85, chance));
    }

    /** Bets a stored card. It is gone either way; a win puts the target card into storage. */
    public void gamble(Player player, UUID card, Offer offer) {
        UUID id = player.getUniqueId();
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        boolean win = ThreadLocalRandom.current().nextDouble() < offer.chance();
        plugin.actions().run(player, c -> {
            if (!Storage.changeStatus(c, card, id, CardRecord.STORED, CardRecord.UPGRADED)) {
                throw new Refused("That card is no longer in your storage.");
            }
            Progress.Result progress = new Progress.Result();
            if (win) {
                BoxService.save(c, id, new Pull(offer.target(), offer.condition()), true, "upgrader",
                        settings.buylistRate());
                Progress.setRewards(c, id, cards, settings.gameplay(), progress);
            }
            Storage.audit(c, id, "UPGRADER", card + (win ? " won " : " lost ") + offer.target().id()
                    + " chance " + Math.round(offer.chance() * 1000) / 10.0 + "%");
            return progress;
        }, (online, progress) -> {
            if (online != null) {
                new WheelMenu(plugin, offer, win, () -> {
                    Player now = plugin.getServer().getPlayer(id);
                    if (now != null) {
                        Progress.announce(plugin, now, progress);
                    }
                }).start(online);
            }
        });
    }
}
