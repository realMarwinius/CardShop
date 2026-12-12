package dev.marwinius.cardshop.model;

import net.kyori.adventure.text.format.NamedTextColor;

/** Card rarities, from most to least common. */
public enum Rarity {
    COMMON("Common", NamedTextColor.WHITE, false),
    UNCOMMON("Uncommon", NamedTextColor.GREEN, false),
    RARE("Rare", NamedTextColor.BLUE, false),
    EPIC("Epic", NamedTextColor.LIGHT_PURPLE, true),
    LEGENDARY("Legendary", NamedTextColor.GOLD, true),
    MYTHIC("Mythic", NamedTextColor.RED, true),
    SECRET("Secret", NamedTextColor.AQUA, true);

    private final String displayName;
    private final NamedTextColor color;
    private final boolean glint;

    Rarity(String displayName, NamedTextColor color, boolean glint) {
        this.displayName = displayName;
        this.color = color;
        this.glint = glint;
    }

    public String displayName() {
        return displayName;
    }

    public NamedTextColor color() {
        return color;
    }

    /** Epic and better cards get the enchantment shimmer. */
    public boolean glint() {
        return glint;
    }

    public boolean atLeast(Rarity other) {
        return ordinal() >= other.ordinal();
    }

    /** Case-insensitive lookup, returns null if unknown. */
    public static Rarity parse(String value) {
        if (value == null) {
            return null;
        }
        for (Rarity rarity : values()) {
            if (rarity.name().equalsIgnoreCase(value.trim())) {
                return rarity;
            }
        }
        return null;
    }
}
