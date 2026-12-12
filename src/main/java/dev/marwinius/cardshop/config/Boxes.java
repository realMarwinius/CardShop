package dev.marwinius.cardshop.config;

import dev.marwinius.cardshop.model.Rarity;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** boxes.yml: boxes, weekly rotation, prestige, shop upgrades and the upgrader. */
public record Boxes(Map<String, Box> boxes, List<String> weeklyRotation, List<Gameplay.Quest> quests,
                    int prestigeLevel, int prestigeMax, double prestigeLuck, int prestigeKeys,
                    Map<String, Upgrade> upgrades, double houseEdge, List<Double> multipliers) {

    public static final String LUCK = "luck";
    public static final String SHELVES = "shelves";
    public static final String SPEED = "speed";
    public static final String PRICE = "price";
    public static final String TIMER = "timer";

    /**
     * One box. A box with a cooldown is free, a key box costs one key, everything else costs coins.
     * One open gives {@code cards} cards.
     */
    public record Box(String id, String name, Material icon, long price, boolean key, int cooldownMinutes,
                      int cards, int level, List<String> sets, Map<Rarity, Integer> weights) {

        public boolean free() {
            return cooldownMinutes > 0;
        }

        public boolean paid() {
            return !free() && !key;
        }
    }

    /** A shop upgrade. Level n costs n x cost. */
    public record Upgrade(String id, String name, Material icon, int max, long cost, double amount) {

        public long costOf(int level) {
            return cost * level;
        }
    }

    public static Boxes load(FileConfiguration cfg, CardRegistry cards) throws ConfigException {
        Map<String, Box> boxes = new LinkedHashMap<>();
        ConfigurationSection section = cfg.getConfigurationSection("boxes");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection b = section.getConfigurationSection(id);
                if (b == null) {
                    continue;
                }
                List<String> sets = b.getStringList("sets");
                Map<Rarity, Integer> weights = new EnumMap<>(Rarity.class);
                ConfigurationSection w = b.getConfigurationSection("weights");
                if (w != null) {
                    for (String key : w.getKeys(false)) {
                        Rarity rarity = Rarity.parse(key);
                        if (rarity == null) {
                            throw new ConfigException("Box '" + id + "' has an unknown rarity: " + key);
                        }
                        if (w.getInt(key) <= 0) {
                            continue;
                        }
                        if (sets.stream().allMatch(set -> cards.inSet(set, rarity).isEmpty())) {
                            throw new ConfigException("Box '" + id + "' can drop " + rarity
                                    + " but its sets have no such card");
                        }
                        weights.put(rarity, w.getInt(key));
                    }
                }
                if (weights.isEmpty()) {
                    throw new ConfigException("Box '" + id + "' has no weights");
                }
                Box box = new Box(id, b.getString("name", id), material(b.getString("icon"), Material.CHEST),
                        b.getLong("price"), b.getBoolean("key"), Math.max(0, b.getInt("cooldown-minutes")),
                        Math.max(1, Math.min(5, b.getInt("cards", 1))), Math.max(1, b.getInt("level", 1)),
                        List.copyOf(sets), Collections.unmodifiableMap(weights));
                if (box.paid() && box.price() <= 0) {
                    throw new ConfigException("Box '" + id + "' needs a price, a key or a cooldown");
                }
                boxes.put(id, box);
            }
        }
        if (boxes.isEmpty()) {
            throw new ConfigException("boxes.yml defines no boxes");
        }
        List<String> rotation = cfg.getStringList("weekly-rotation");
        for (String id : rotation) {
            if (!boxes.containsKey(id)) {
                throw new ConfigException("weekly-rotation names an unknown box: " + id);
            }
        }

        List<Gameplay.Quest> quests = new ArrayList<>();
        ConfigurationSection q = cfg.getConfigurationSection("quests");
        if (q != null) {
            for (String id : q.getKeys(false)) {
                quests.add(new Gameplay.Quest(id, q.getString(id + ".name", id),
                        Math.max(1, q.getInt(id + ".goal")), Math.max(0, q.getLong(id + ".coins")),
                        Math.max(0, q.getLong(id + ".xp")), Math.max(0, q.getInt(id + ".keys"))));
            }
        }

        Map<String, Upgrade> upgrades = new LinkedHashMap<>();
        ConfigurationSection u = cfg.getConfigurationSection("upgrades");
        if (u != null) {
            for (String id : u.getKeys(false)) {
                upgrades.put(id, new Upgrade(id, u.getString(id + ".name", id),
                        material(u.getString(id + ".icon"), Material.EMERALD), Math.max(0, u.getInt(id + ".max")),
                        Math.max(0, u.getLong(id + ".cost")), Math.max(0, u.getDouble(id + ".amount"))));
            }
        }

        List<Double> multipliers = cfg.getDoubleList("upgrader.multipliers").stream().filter(m -> m > 1).toList();
        return new Boxes(Collections.unmodifiableMap(boxes), List.copyOf(rotation), List.copyOf(quests),
                Math.max(2, cfg.getInt("prestige.level", 10)), Math.max(0, cfg.getInt("prestige.max", 5)),
                Math.max(0, cfg.getDouble("prestige.luck", 0.04)), Math.max(0, cfg.getInt("prestige.keys", 3)),
                Collections.unmodifiableMap(upgrades),
                Math.max(0, Math.min(0.9, cfg.getDouble("upgrader.house-edge", 0.10))), multipliers);
    }

    private static Material material(String name, Material fallback) {
        Material material = name == null ? null : Material.matchMaterial(name);
        return material == null || !material.isItem() ? fallback : material;
    }

    /** This week's limited box, or null if there is no rotation. Changes every Monday. */
    public Box weekly() {
        if (weeklyRotation.isEmpty()) {
            return null;
        }
        // 1970-01-05 was a Monday
        long week = ChronoUnit.WEEKS.between(LocalDate.of(1970, 1, 5), LocalDate.now());
        return boxes.get(weeklyRotation.get((int) Math.floorMod(week, (long) weeklyRotation.size())));
    }

    /** True if the box can be opened right now (weekly boxes only in their week). */
    public boolean available(Box box) {
        return !weeklyRotation.contains(box.id()) || box.equals(weekly());
    }

    public double amount(String upgrade, int level) {
        Upgrade u = upgrades.get(upgrade);
        return u == null ? 0 : u.amount() * Math.min(level, u.max());
    }

    /** How much more likely RARE and better are, e.g. 0.2 = +20%. */
    public double luck(int prestige, int luckUpgrade) {
        return prestigeLuck * Math.min(prestige, prestigeMax) + amount(LUCK, luckUpgrade);
    }
}
