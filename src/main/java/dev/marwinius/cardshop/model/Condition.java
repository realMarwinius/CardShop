package dev.marwinius.cardshop.model;

import net.kyori.adventure.text.format.NamedTextColor;

/**
 * How good a card is in shape. Loaded from config.yml.
 *
 * @param id         config key, stored in the database (e.g. "near_mint")
 * @param name       display name (e.g. "Near Mint")
 * @param multiplier value multiplier (1.0 = base value)
 * @param weight     relative chance to roll this condition
 * @param color      text color used in lore
 * @param texture    which card texture to use: mint, clean, worn, played or damaged
 */
public record Condition(String id, String name, double multiplier, int weight, NamedTextColor color,
                        String texture) {

    public static final java.util.Set<String> TEXTURES = java.util.Set.of("mint", "clean", "worn", "played", "damaged");
}
