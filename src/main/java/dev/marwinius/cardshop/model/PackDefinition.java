package dev.marwinius.cardshop.model;

import java.util.List;
import java.util.Map;

/**
 * A pack type from config.yml.
 *
 * @param id    config key
 * @param name  display name
 * @param set   which card set the pack pulls from
 * @param price price in coins
 * @param slots one entry per card in the pack: rarity -> weight
 * @param level player level needed to buy it
 */
public record PackDefinition(String id, String name, String set, long price, List<Map<Rarity, Integer>> slots,
                             int level) {

    public int size() {
        return slots.size();
    }
}
