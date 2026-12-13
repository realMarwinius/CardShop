package dev.marwinius.cardshop.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The game loop values from config.yml: secret card, shop, grading, levels, quests and set rewards.
 * Immutable after loading, safe to read from any thread.
 */
public record Gameplay(String secretCard, int secretOneIn,
                       int baseShelves, int maxShelves, int levelsPerShelf, int xpPerSale, Map<String, Tier> tiers,
                       double gradeFee, long minGradeFee, Map<Integer, Grade> grades,
                       int coinsPerXp, long xpCurve, long levelUpCoins,
                       List<Quest> quests, Map<String, Long> setRewards) {

    /** A price tier in the card shop. */
    /**
     * A price tier in the card shop. speed multiplies how long customers take: 0.5 = twice as fast.
     */
    public record Tier(String id, String name, double value, double speed) {
    }

    /** One possible grading result. */
    public record Grade(int grade, int weight, double multiplier) {
    }

    /** A daily quest. */
    public record Quest(String id, String name, int goal, long coins, long xp, int keys) {
    }

    public static final String QUEST_OPEN = "open_packs";
    public static final String QUEST_SELL = "sell_cards";
    public static final String QUEST_GRADE = "grade_card";
    public static final String QUEST_BOXES = "open_boxes";
    public static final String QUEST_BATTLE = "play_battle";

    static Gameplay load(FileConfiguration cfg, CardRegistry cards, List<Quest> moreQuests)
            throws ConfigException {
        String secret = cfg.getString("secret.card", "");
        int oneIn = cfg.getInt("secret.one-in-packs", 1000);
        if (!secret.isEmpty() && cards.get(secret) == null) {
            throw new ConfigException("secret.card '" + secret + "' is not in cards.yml");
        }

        Map<String, Tier> tiers = new LinkedHashMap<>();
        ConfigurationSection t = cfg.getConfigurationSection("shop.tiers");
        if (t != null) {
            for (String id : t.getKeys(false)) {
                // Old configs have "seconds" (2 min / 10 min / 30 min); they now map to a speed.
                double speed = t.contains(id + ".speed") ? t.getDouble(id + ".speed")
                        : t.getInt(id + ".seconds", 600) <= 300 ? 0.5 : t.getInt(id + ".seconds", 600) <= 900 ? 1.0 : 2.0;
                tiers.put(id, new Tier(id, t.getString(id + ".name", id), t.getDouble(id + ".value"),
                        Math.max(0.1, Math.min(10, speed))));
            }
        }
        if (tiers.isEmpty()) {
            throw new ConfigException("config.yml has no shop.tiers (delete config.yml to get the new default)");
        }

        Map<Integer, Grade> grades = new TreeMap<>(Collections.reverseOrder());
        ConfigurationSection g = cfg.getConfigurationSection("grading.grades");
        if (g != null) {
            for (String key : g.getKeys(false)) {
                int number;
                try {
                    number = Integer.parseInt(key);
                } catch (NumberFormatException e) {
                    throw new ConfigException("Grade '" + key + "' must be a number");
                }
                int weight = g.getInt(key + ".weight");
                double multiplier = g.getDouble(key + ".multiplier");
                if (number <= 0 || weight < 0 || multiplier <= 0) {
                    throw new ConfigException("Grade " + key + " needs weight >= 0 and multiplier > 0");
                }
                grades.put(number, new Grade(number, weight, multiplier));
            }
        }
        if (grades.values().stream().mapToInt(Grade::weight).sum() <= 0) {
            throw new ConfigException("config.yml has no grading.grades (delete config.yml to get the new default)");
        }

        List<Quest> quests = new ArrayList<>();
        ConfigurationSection q = cfg.getConfigurationSection("quests");
        if (q != null) {
            for (String id : q.getKeys(false)) {
                quests.add(new Quest(id, q.getString(id + ".name", id), Math.max(1, q.getInt(id + ".goal")),
                        Math.max(0, q.getLong(id + ".coins")), Math.max(0, q.getLong(id + ".xp")),
                        Math.max(0, q.getInt(id + ".keys"))));
            }
        }

        moreQuests.stream().filter(more -> quests.stream().noneMatch(had -> had.id().equals(more.id())))
                .forEach(quests::add);

        Map<String, Long> setRewards = new LinkedHashMap<>();
        ConfigurationSection r = cfg.getConfigurationSection("set-rewards");
        if (r != null) {
            for (String set : r.getKeys(false)) {
                setRewards.put(set, Math.max(0, r.getLong(set)));
            }
        }

        int base = Math.max(1, cfg.getInt("shop.base-shelves", 3));
        return new Gameplay(secret, secret.isEmpty() ? 0 : Math.max(0, oneIn),
                base, Math.max(base, Math.min(9, cfg.getInt("shop.max-shelves", 9))),
                Math.max(1, cfg.getInt("shop.levels-per-shelf", 2)), Math.max(0, cfg.getInt("shop.xp-per-sale", 10)),
                Collections.unmodifiableMap(tiers),
                Math.max(0, cfg.getDouble("grading.fee", 0.10)), Math.max(0, cfg.getLong("grading.min-fee", 25)),
                Collections.unmodifiableMap(grades),
                Math.max(1, cfg.getInt("progression.coins-per-xp", 10)),
                Math.max(1, cfg.getLong("progression.xp-curve", 250)),
                Math.max(0, cfg.getLong("progression.level-up-coins", 250)),
                Collections.unmodifiableList(quests), Collections.unmodifiableMap(setRewards));
    }

    /** Total XP needed to reach a level (level 1 = 0). */
    public long xpFor(int level) {
        long steps = Math.max(0, level - 1);
        return xpCurve * steps * steps;
    }

    public int level(long xp) {
        return 1 + (int) Math.sqrt((double) Math.max(0, xp) / xpCurve);
    }

    public int shelves(int level) {
        return Math.min(maxShelves, baseShelves + (level - 1) / levelsPerShelf);
    }

    /** Value multiplier of a grade; 1.0 for ungraded cards. */
    public double gradeMultiplier(int grade) {
        Grade g = grades.get(grade);
        return g == null ? 1.0 : g.multiplier();
    }

    public double averageGradeMultiplier() {
        int total = grades.values().stream().mapToInt(Grade::weight).sum();
        double sum = 0;
        for (Grade g : grades.values()) {
            sum += g.weight() * g.multiplier();
        }
        return sum / total;
    }
}
