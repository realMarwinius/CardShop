package dev.marwinius.cardshop.model;

import org.bukkit.Material;

/**
 * A card type from cards.yml (e.g. "Creeper"). Individual pulled cards are {@link CardRecord}s.
 *
 * @param id        config key, stored in the database
 * @param number    number inside its set (shown as #13)
 * @param name      display name
 * @param rarity    rarity
 * @param baseValue base value in coins before condition
 * @param set       set id (e.g. "overworld")
 * @param icon      material shown in menus
 */
public record CardDefinition(String id, int number, String name, Rarity rarity, long baseValue, String set,
                             Material icon) {
}
