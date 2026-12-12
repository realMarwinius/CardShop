package dev.marwinius.cardshop.config;

import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.Rarity;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** All card definitions from cards.yml. Immutable after loading, safe to read from any thread. */
public final class CardRegistry {

    private final Map<String, CardDefinition> byId;

    private CardRegistry(Map<String, CardDefinition> byId) {
        this.byId = Collections.unmodifiableMap(byId);
    }

    public static CardRegistry load(YamlConfiguration yml) throws ConfigException {
        ConfigurationSection section = yml.getConfigurationSection("cards");
        if (section == null) {
            throw new ConfigException("cards.yml has no 'cards:' section");
        }
        List<CardDefinition> list = new ArrayList<>();
        Set<String> numbers = new HashSet<>();
        for (String key : section.getKeys(false)) {
            ConfigurationSection c = section.getConfigurationSection(key);
            String id = key.toLowerCase(Locale.ROOT);
            if (!id.matches("[a-z0-9_.-]+")) {
                throw new ConfigException("Card id '" + key + "' may only use letters, numbers, _ . and -");
            }
            if (c == null) {
                throw new ConfigException("Card '" + id + "' is not a section");
            }
            Rarity rarity = Rarity.parse(c.getString("rarity"));
            if (rarity == null) {
                throw new ConfigException("Card '" + id + "' has an unknown rarity: " + c.getString("rarity"));
            }
            String name = c.getString("name", id);
            String set = c.getString("set", "default");
            int number = c.getInt("number", 0);
            long value = c.getLong("value", 0);
            if (value <= 0) {
                throw new ConfigException("Card '" + id + "' needs a value above 0");
            }
            if (!numbers.add(set + "#" + number)) {
                throw new ConfigException("Card '" + id + "' reuses number " + number + " in set " + set);
            }
            Material icon = Material.matchMaterial(c.getString("icon", "PAPER"));
            if (icon == null || !icon.isItem() || icon.isAir()) {
                icon = Material.PAPER;
            }
            list.add(new CardDefinition(id, number, name, rarity, value, set, icon));
        }
        if (list.isEmpty()) {
            throw new ConfigException("cards.yml contains no cards");
        }
        list.sort(Comparator.comparing(CardDefinition::set).thenComparingInt(CardDefinition::number));
        Map<String, CardDefinition> map = new LinkedHashMap<>();
        for (CardDefinition def : list) {
            map.put(def.id(), def);
        }
        return new CardRegistry(map);
    }

    public CardDefinition get(String id) {
        return id == null ? null : byId.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<CardDefinition> all() {
        return byId.values();
    }

    public List<CardDefinition> inSet(String set) {
        List<CardDefinition> result = new ArrayList<>();
        for (CardDefinition def : byId.values()) {
            if (def.set().equals(set)) {
                result.add(def);
            }
        }
        return result;
    }

    public List<CardDefinition> inSet(String set, Rarity rarity) {
        List<CardDefinition> result = new ArrayList<>();
        for (CardDefinition def : byId.values()) {
            if (def.set().equals(set) && def.rarity() == rarity) {
                result.add(def);
            }
        }
        return result;
    }

    public int size() {
        return byId.size();
    }
}
