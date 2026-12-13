package dev.marwinius.cardshop.item;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * Creates card and pack items and reads their hidden data.
 * Each item only carries its UUID as the source of truth; the database decides if it is real.
 */
public final class ItemFactory {

    public static final Material CARD_MATERIAL = Material.PAPER;
    public static final Material PACK_MATERIAL = Material.BOOK;

    /** Namespace of the resource pack (assets/cardshop/...). */
    public static final String MODEL_NAMESPACE = "cardshop";

    private final CardShopPlugin plugin;
    private final NamespacedKey cardUuidKey;
    private final NamespacedKey cardIdKey;
    private final NamespacedKey conditionKey;
    private final NamespacedKey packUuidKey;
    private final NamespacedKey packIdKey;

    public ItemFactory(CardShopPlugin plugin) {
        this.plugin = plugin;
        this.cardUuidKey = new NamespacedKey(plugin, "card_uuid");
        this.cardIdKey = new NamespacedKey(plugin, "card_id");
        this.conditionKey = new NamespacedKey(plugin, "condition");
        this.packUuidKey = new NamespacedKey(plugin, "pack_uuid");
        this.packIdKey = new NamespacedKey(plugin, "pack_id");
    }

    // ---- Cards ----

    /** Card value shown on the item: base value x condition (doesn't depend on the buylist rate). */
    public static long cardValue(CardDefinition def, Condition condition, boolean foil, double foilMultiplier) {
        return Math.max(1, Math.round(cardValue(def, condition) * (foil ? foilMultiplier : 1)));
    }

    public static long cardValue(CardDefinition def, Condition condition) {
        return Math.max(1, Math.round(def.baseValue() * condition.multiplier()));
    }

    public ItemStack createCard(CardRecord record, CardDefinition def, Condition condition) {
        ItemStack item = new ItemStack(CARD_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text((record.foil() ? "Foil " : "") + def.name(), def.rarity().color())
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, def.rarity().glint()));
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.plain(setName(def) + " · #" + def.number(), NamedTextColor.DARK_GRAY));
        lore.add(Component.empty());
        lore.add(Msg.plain("Rarity: ", NamedTextColor.GRAY)
                .append(Msg.plain(def.rarity().displayName(), def.rarity().color())));
        lore.add(Msg.plain("Condition: ", NamedTextColor.GRAY)
                .append(Msg.plain(condition.name(), condition.color())));
        long value = plugin.buylist().value(def, condition, record.grade(), record.foil(), plugin.settings());
        if (record.foil()) {
            lore.add(Msg.plain("⭐ Foil - shiny and worth " + Math.round(plugin.settings().foilMultiplier() * 10) / 10.0
                    + "x", NamedTextColor.AQUA));
        }
        if (record.grade() > 0) {
            lore.add(Msg.plain("Grade: ", NamedTextColor.GRAY)
                    .append(Msg.plain(record.grade() + "/10", NamedTextColor.AQUA)));
        }
        lore.add(Msg.plain("Value: ", NamedTextColor.GRAY)
                .append(Msg.plain(Msg.coins(value) + " coins", NamedTextColor.YELLOW)));
        lore.add(Msg.plain("Buylist price: see /buylist", NamedTextColor.DARK_GRAY));
        lore.add(Component.empty());
        lore.add(Msg.plain("ID " + record.uuid().toString().substring(0, 8), NamedTextColor.DARK_GRAY));
        meta.lore(lore);
        meta.setMaxStackSize(1);
        if (plugin.settings().itemModels()) {
            meta.setItemModel(model("card/" + def.id() + "/" + condition.texture()));
        } else if (def.rarity().glint()) {
            meta.setEnchantmentGlintOverride(true);
        }
        if (record.foil()) {
            meta.setEnchantmentGlintOverride(true);
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(cardUuidKey, PersistentDataType.STRING, record.uuid().toString());
        pdc.set(cardIdKey, PersistentDataType.STRING, def.id());
        pdc.set(conditionKey, PersistentDataType.STRING, condition.id());
        item.setItemMeta(meta);
        return item;
    }

    /** A card look-alike for admin previews: it has no data, so it is just paper. */
    public ItemStack createCardPreview(CardDefinition def, Condition condition, int grade) {
        return createCardPreview(def, condition, grade, false);
    }

    /** A card look-alike for displays (racks, customers). Foil cards shimmer. */
    public ItemStack createCardPreview(CardDefinition def, Condition condition, int grade, boolean foil) {
        ItemStack item = new ItemStack(CARD_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(def.name() + " " + grade + "/10", def.rarity().color()));
        if (plugin.settings().itemModels()) {
            meta.setItemModel(model("card/" + def.id() + "/" + condition.texture()));
        }
        if (foil) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    /** A card shown in a menu (buylist, collection). Has no UUID, so it can never be sold. */
    public ItemStack displayCard(CardDefinition def, List<Component> extraLore) {
        ItemStack item = new ItemStack(def.icon());
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("#" + def.number() + " " + def.name(), def.rarity().color())
                .decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.plain("Rarity: ", NamedTextColor.GRAY)
                .append(Msg.plain(def.rarity().displayName(), def.rarity().color())));
        lore.addAll(extraLore);
        meta.lore(lore);
        if (def.rarity().glint()) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    /** Lore lines with the buylist price for each condition. */
    public List<Component> priceLines(Iterable<Condition> conditions, ToLongFunction<Condition> priceFor) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.empty());
        lines.add(Msg.plain("Buylist pays:", NamedTextColor.GRAY));
        for (Condition condition : conditions) {
            lines.add(Msg.plain(" " + condition.name() + ": ", condition.color())
                    .append(Msg.plain(Msg.coins(priceFor.applyAsLong(condition)), NamedTextColor.YELLOW)));
        }
        return lines;
    }

    public UUID cardUuid(ItemStack item) {
        return readUuid(item, cardUuidKey);
    }

    /** The card type stored on the item (display only, the database is the real source). */
    public String cardId(ItemStack item) {
        return readString(item, cardIdKey);
    }

    public boolean isCard(ItemStack item) {
        return cardUuid(item) != null;
    }

    // ---- Packs ----

    public ItemStack createPack(UUID packUuid, PackDefinition pack) {
        ItemStack item = new ItemStack(PACK_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(pack.name(), NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.plain("Sealed booster pack", NamedTextColor.GRAY));
        lore.add(Msg.plain(packContents(pack), NamedTextColor.GRAY));
        lore.add(Component.empty());
        lore.add(Msg.plain("Right-click or hit to open!", NamedTextColor.YELLOW));
        lore.add(Component.empty());
        lore.add(Msg.plain("ID " + packUuid.toString().substring(0, 8), NamedTextColor.DARK_GRAY));
        meta.lore(lore);
        meta.setMaxStackSize(1);
        if (plugin.settings().itemModels()) {
            meta.setItemModel(model("pack/" + pack.id()));
        } else {
            meta.setEnchantmentGlintOverride(true);
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(packUuidKey, PersistentDataType.STRING, packUuid.toString());
        pdc.set(packIdKey, PersistentDataType.STRING, pack.id());
        item.setItemMeta(meta);
        return item;
    }

    public UUID packUuid(ItemStack item) {
        return readUuid(item, packUuidKey);
    }

    public String packId(ItemStack item) {
        return readString(item, packIdKey);
    }

    public boolean isPack(ItemStack item) {
        return packUuid(item) != null;
    }

    /** True for any item made by this plugin (cards and packs). */
    public boolean isShopItem(ItemStack item) {
        return isCard(item) || isPack(item);
    }

    /**
     * Face-down card used in the opening animation (never given to players).
     *
     * @param tier null for the normal back, or a rarity name for the glowing "rarity climb" back
     */
    public ItemStack cardBack(String tier) {
        ItemStack item = new ItemStack(CARD_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Msg.plain("???", NamedTextColor.GRAY));
        if (plugin.settings().itemModels()) {
            meta.setItemModel(model("card_back/" + (tier == null ? "normal" : tier.toLowerCase(java.util.Locale.ROOT))));
        }
        item.setItemMeta(meta);
        return item;
    }

    /** The 3D card rack from the resource pack (a bookshelf without it). */
    public ItemStack rack() {
        if (!plugin.settings().itemModels()) {
            return new ItemStack(Material.CHISELED_BOOKSHELF);
        }
        ItemStack item = new ItemStack(CARD_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(model("shelf/rack"));
        item.setItemMeta(meta);
        return item;
    }

    /** The counter case from the resource pack, where cards lie flat (a slab without it). */
    public ItemStack counterCase() {
        if (!plugin.settings().itemModels()) {
            return new ItemStack(Material.SMOOTH_STONE_SLAB);
        }
        ItemStack item = new ItemStack(CARD_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(model("shelf/case"));
        item.setItemMeta(meta);
        return item;
    }

    private static NamespacedKey model(String path) {
        return new NamespacedKey(MODEL_NAMESPACE, path);
    }

    // ---- Helpers ----

    /** Reads without copying the item meta (Paper's read-only PDC view). */
    private static String readString(ItemStack item, NamespacedKey key) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        return item.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private static UUID readUuid(ItemStack item, NamespacedKey key) {
        String raw = readString(item, key);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** e.g. "5 cards · 1 Rare or better", worked out from the pack's slots. */
    private static String packContents(PackDefinition pack) {
        Rarity best = Rarity.COMMON;
        for (Map<Rarity, Integer> slot : pack.slots()) {
            Rarity lowest = null;
            for (Rarity rarity : slot.keySet()) {
                if (lowest == null || rarity.ordinal() < lowest.ordinal()) {
                    lowest = rarity;
                }
            }
            if (lowest != null && lowest.ordinal() > best.ordinal()) {
                best = lowest;
            }
        }
        String text = pack.size() + " cards";
        return best == Rarity.COMMON ? text : text + " · 1 " + best.displayName() + " or better";
    }

    private static String setName(CardDefinition def) {
        String set = def.set();
        return set.isEmpty() ? set : Character.toUpperCase(set.charAt(0)) + set.substring(1);
    }
}
