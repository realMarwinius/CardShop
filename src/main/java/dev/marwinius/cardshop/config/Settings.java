package dev.marwinius.cardshop.config;

import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Values from config.yml. Immutable after loading, safe to read from any thread. */
public final class Settings {

    private final long startingCoins;
    private final double buylistRate;
    private final int ticksBetweenCards;
    private final boolean broadcastLegendary;
    private final boolean itemModels;
    private final float displayYawOffset;
    private final int idleTimeoutSeconds;
    private final Map<String, Condition> conditions;
    private final Map<String, PackDefinition> packs;
    private final Gameplay gameplay;
    private double foilChance;
    private double foilMultiplier;

    private Settings(long startingCoins, double buylistRate, int ticksBetweenCards, boolean broadcastLegendary,
                     boolean itemModels, float displayYawOffset, int idleTimeoutSeconds,
                     Map<String, Condition> conditions, Map<String, PackDefinition> packs, Gameplay gameplay) {
        this.gameplay = gameplay;
        this.itemModels = itemModels;
        this.displayYawOffset = displayYawOffset;
        this.idleTimeoutSeconds = idleTimeoutSeconds;
        this.startingCoins = startingCoins;
        this.buylistRate = buylistRate;
        this.ticksBetweenCards = ticksBetweenCards;
        this.broadcastLegendary = broadcastLegendary;
        this.conditions = Collections.unmodifiableMap(conditions);
        this.packs = Collections.unmodifiableMap(packs);
    }

    public static Settings load(FileConfiguration cfg, CardRegistry cards, List<Gameplay.Quest> moreQuests)
            throws ConfigException {
        long startingCoins = Math.max(0, cfg.getLong("starting-coins", 10000));
        double buylistRate = cfg.getDouble("buylist-rate", 0.35);
        if (buylistRate <= 0 || buylistRate > 1) {
            throw new ConfigException("buylist-rate must be above 0 and at most 1");
        }
        int ticks = Math.max(1, cfg.getInt("opening.ticks-between-cards", 14));
        boolean broadcast = cfg.getBoolean("opening.broadcast-legendary", true);

        // Conditions
        ConfigurationSection condSection = cfg.getConfigurationSection("conditions");
        if (condSection == null) {
            throw new ConfigException("config.yml has no 'conditions:' section");
        }
        Map<String, Condition> conditions = new LinkedHashMap<>();
        for (String id : condSection.getKeys(false)) {
            ConfigurationSection c = condSection.getConfigurationSection(id);
            if (c == null) {
                continue;
            }
            double multiplier = c.getDouble("multiplier", 1.0);
            int weight = c.getInt("weight", 0);
            if (multiplier < 0 || weight < 0) {
                throw new ConfigException("Condition '" + id + "' needs multiplier >= 0 and weight >= 0");
            }
            NamedTextColor color = NamedTextColor.NAMES.value(c.getString("color", "white").toLowerCase(Locale.ROOT));
            String texture = c.getString("texture", "clean").toLowerCase(Locale.ROOT);
            if (!Condition.TEXTURES.contains(texture)) {
                throw new ConfigException("Condition '" + id + "' has an unknown texture '" + texture
                        + "' (use one of " + Condition.TEXTURES + ")");
            }
            conditions.put(id, new Condition(id, c.getString("name", id), multiplier, weight,
                    color == null ? NamedTextColor.WHITE : color, texture));
        }
        if (conditions.values().stream().mapToInt(Condition::weight).sum() <= 0) {
            throw new ConfigException("At least one condition needs a weight above 0");
        }

        // Packs
        ConfigurationSection packSection = cfg.getConfigurationSection("packs");
        if (packSection == null) {
            throw new ConfigException("config.yml has no 'packs:' section");
        }
        Map<String, PackDefinition> packs = new LinkedHashMap<>();
        for (String id : packSection.getKeys(false)) {
            ConfigurationSection p = packSection.getConfigurationSection(id);
            if (!id.matches("[a-z0-9_.-]+")) {
                throw new ConfigException("Pack id '" + id + "' may only use lowercase letters, numbers, _ . and -");
            }
            if (p == null) {
                continue;
            }
            String set = p.getString("set", "default");
            long price = p.getLong("price", 0);
            if (price <= 0) {
                throw new ConfigException("Pack '" + id + "' needs a price above 0");
            }
            List<Map<Rarity, Integer>> slots = new ArrayList<>();
            for (Map<?, ?> raw : p.getMapList("slots")) {
                Map<Rarity, Integer> weights = new EnumMap<>(Rarity.class);
                for (Map.Entry<?, ?> entry : raw.entrySet()) {
                    Rarity rarity = Rarity.parse(String.valueOf(entry.getKey()));
                    if (rarity == null) {
                        throw new ConfigException("Pack '" + id + "' has an unknown rarity: " + entry.getKey());
                    }
                    int weight;
                    try {
                        weight = Integer.parseInt(String.valueOf(entry.getValue()).trim());
                    } catch (NumberFormatException e) {
                        throw new ConfigException("Pack '" + id + "' has a non-number weight: " + entry.getValue());
                    }
                    if (weight < 0) {
                        throw new ConfigException("Pack '" + id + "' has a negative weight");
                    }
                    if (weight > 0) {
                        if (cards.inSet(set, rarity).isEmpty()) {
                            throw new ConfigException("Pack '" + id + "' can roll " + rarity
                                    + " but set '" + set + "' has no " + rarity + " cards");
                        }
                        weights.put(rarity, weight);
                    }
                }
                if (weights.isEmpty()) {
                    throw new ConfigException("Pack '" + id + "' has a slot without any weights");
                }
                slots.add(Collections.unmodifiableMap(weights));
            }
            if (slots.isEmpty()) {
                throw new ConfigException("Pack '" + id + "' has no slots");
            }
            packs.put(id, new PackDefinition(id, p.getString("name", id), set, price,
                    Collections.unmodifiableList(slots), Math.max(1, p.getInt("level", 1))));
        }
        if (packs.isEmpty()) {
            throw new ConfigException("config.yml defines no packs");
        }
        boolean itemModels = cfg.getBoolean("resource-pack.item-models", true);
        float yawOffset = (float) cfg.getDouble("opening.display-yaw-offset", 0);
        int idle = Math.max(10, cfg.getInt("opening.idle-timeout-seconds", 60));
        Settings settings = new Settings(startingCoins, buylistRate, ticks, broadcast, itemModels, yawOffset, idle,
                conditions, packs, Gameplay.load(cfg, cards, moreQuests));
        settings.foilChance = Math.max(0, Math.min(1, cfg.getDouble("foil.chance", 0.03)));
        settings.foilMultiplier = Math.max(1, cfg.getDouble("foil.multiplier", 2.0));
        return settings;
    }

    /** Chance that a pulled card is a shiny foil version. */
    public double foilChance() {
        return foilChance;
    }

    /** Value multiplier of foil cards. */
    public double foilMultiplier() {
        return foilMultiplier;
    }

    /** Multiplier for a card's value: foil or not. */
    public double finish(boolean foil) {
        return foil ? foilMultiplier : 1.0;
    }

    public Gameplay gameplay() {
        return gameplay;
    }

    public long startingCoins() {
        return startingCoins;
    }

    public double buylistRate() {
        return buylistRate;
    }

    public int ticksBetweenCards() {
        return ticksBetweenCards;
    }

    public boolean broadcastLegendary() {
        return broadcastLegendary;
    }

    /** Use the CardShop resource pack textures (item_model) on cards and packs. */
    public boolean itemModels() {
        return itemModels;
    }

    /** Extra yaw for the floating cards, in case they show mirrored. */
    public float displayYawOffset() {
        return displayYawOffset;
    }

    public int idleTimeoutSeconds() {
        return idleTimeoutSeconds;
    }

    /** Ordered best to worst, as in config.yml. */
    public Map<String, Condition> conditions() {
        return conditions;
    }

    public Condition condition(String id) {
        return id == null ? null : conditions.get(id);
    }

    public Map<String, PackDefinition> packs() {
        return packs;
    }

    public PackDefinition pack(String id) {
        return id == null ? null : packs.get(id);
    }

    /** Average buylist payout of one pack, worked out exactly from the odds (no randomness). */
    public double expectedBuylistPerPack(PackDefinition pack, CardRegistry cards) {
        int conditionTotal = conditions.values().stream().mapToInt(Condition::weight).sum();
        double expected = 0;
        for (Map<Rarity, Integer> slot : pack.slots()) {
            int slotTotal = slot.values().stream().mapToInt(Integer::intValue).sum();
            for (Map.Entry<Rarity, Integer> entry : slot.entrySet()) {
                double rarityChance = (double) entry.getValue() / slotTotal;
                var candidates = cards.inSet(pack.set(), entry.getKey());
                for (var def : candidates) {
                    for (Condition condition : conditions.values()) {
                        double chance = rarityChance / candidates.size() * condition.weight() / conditionTotal;
                        expected += chance * Math.max(1, Math.round(def.baseValue() * condition.multiplier() * buylistRate));
                    }
                }
            }
        }
        expected *= 1 + foilChance * (foilMultiplier - 1);
        CardDefinition secret = cards.get(gameplay.secretCard());
        if (secret != null && gameplay.secretOneIn() > 0) {
            for (Condition condition : conditions.values()) {
                expected += (double) condition.weight() / conditionTotal / gameplay.secretOneIn()
                        * secret.baseValue() * condition.multiplier() * buylistRate;
            }
        }
        return expected;
    }

    /** The first pack in the config, used when a command doesn't name one. */
    public PackDefinition defaultPack() {
        return packs.values().iterator().next();
    }
}
