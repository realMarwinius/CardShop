package dev.marwinius.cardshop;

import dev.marwinius.cardshop.command.AdminCommand;
import dev.marwinius.cardshop.command.CardShopCommand;
import dev.marwinius.cardshop.command.CoinsCommand;
import dev.marwinius.cardshop.command.ClaimCommand;
import dev.marwinius.cardshop.command.MenuCommand;
import dev.marwinius.cardshop.command.PackCommand;
import dev.marwinius.cardshop.command.SellCommand;
import dev.marwinius.cardshop.command.ShopCommand;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.ConfigException;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Database;
import dev.marwinius.cardshop.gui.MenuListener;
import dev.marwinius.cardshop.gui.Menus;
import dev.marwinius.cardshop.item.ItemFactory;
import dev.marwinius.cardshop.listener.OpeningListener;
import dev.marwinius.cardshop.listener.PackListener;
import dev.marwinius.cardshop.listener.PlayerListener;
import dev.marwinius.cardshop.listener.ProtectionListener;
import dev.marwinius.cardshop.service.Actions;
import dev.marwinius.cardshop.service.BattleService;
import dev.marwinius.cardshop.service.BoxService;
import dev.marwinius.cardshop.service.CustomerService;
import dev.marwinius.cardshop.service.ShopBuilder;
import dev.marwinius.cardshop.service.IslandService;
import dev.marwinius.cardshop.command.VisitCommand;
import dev.marwinius.cardshop.service.StorageService;
import dev.marwinius.cardshop.service.UpgradeService;
import dev.marwinius.cardshop.service.BuylistService;
import dev.marwinius.cardshop.service.DeliveryService;
import dev.marwinius.cardshop.service.EconomyService;
import dev.marwinius.cardshop.service.GradingService;
import dev.marwinius.cardshop.service.PackOpeningManager;
import dev.marwinius.cardshop.service.PackService;
import dev.marwinius.cardshop.service.ResourcePackService;
import dev.marwinius.cardshop.service.ShopService;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;

public final class CardShopPlugin extends JavaPlugin {

    // volatile: replaced on /cardadmin reload, read from the database thread
    private volatile Settings settings;
    private volatile CardRegistry cards;
    private volatile Boxes boxes;
    private Actions actions;
    private BoxService boxService;
    private BattleService battles;
    private UpgradeService upgrades;
    private StorageService cardStorage;
    private CustomerService customers;
    private ShopBuilder shopBuilder;
    private IslandService islands;

    /** Callbacks from the database thread, run on the main thread every tick (and drained on shutdown). */
    private final Queue<Runnable> mainThreadQueue = new ConcurrentLinkedQueue<>();

    private Database database;
    private ItemFactory items;
    private DeliveryService delivery;
    private EconomyService economy;
    private PackService packs;
    private BuylistService buylist;
    private PackOpeningManager openings;
    private ResourcePackService resourcePack;
    private ShopService shop;
    private GradingService grading;
    private Menus menus;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "cards.yml").exists()) {
            saveResource("cards.yml", false);
        }
        if (!new File(getDataFolder(), "boxes.yml").exists()) {
            saveResource("boxes.yml", false);
        }
        try {
            loadConfigs();
        } catch (ConfigException e) {
            getLogger().severe("Config error: " + e.getMessage() + " - CardShop is disabled.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        database = new Database(getLogger(), new File(getDataFolder(), "cardshop.db"));
        try {
            database.start();
        } catch (SQLException e) {
            getLogger().log(Level.SEVERE, "Could not open the database - CardShop is disabled.", e);
            database = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        items = new ItemFactory(this);
        delivery = new DeliveryService(this);
        economy = new EconomyService(this);
        buylist = new BuylistService(this);
        openings = new PackOpeningManager(this);
        shop = new ShopService(this);
        grading = new GradingService(this);
        menus = new Menus(this);
        packs = new PackService(this);
        resourcePack = new ResourcePackService(this);
        actions = new Actions(this);
        boxService = new BoxService(this);
        battles = new BattleService(this);
        upgrades = new UpgradeService(this);
        cardStorage = new StorageService(this);
        customers = new CustomerService(this);
        shopBuilder = new ShopBuilder(this);
        islands = new IslandService(this);

        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new PackListener(this), this);
        getServer().getPluginManager().registerEvents(new OpeningListener(this), this);
        getServer().getPluginManager().registerEvents(new ProtectionListener(this), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        getServer().getPluginManager().registerEvents(customers, this);
        getServer().getPluginManager().registerEvents(islands, this);

        bindCommand("cardshop", new CardShopCommand(menus::hub));
        bindCommand("coins", new CoinsCommand(this));
        bindCommand("pack", new PackCommand(this));
        bindCommand("buylist", new MenuCommand(player -> menus.buylist(player, null)));
        bindCommand("shop", new ShopCommand(this));
        bindCommand("grade", new MenuCommand(grading::gradeHand));
        bindCommand("quests", new MenuCommand(menus::quests));
        bindCommand("sell", new SellCommand(this));
        bindCommand("collection", new MenuCommand(player -> menus.collection(player, null)));
        bindCommand("claim", new ClaimCommand(this));
        bindCommand("boxes", new MenuCommand(menus::boxes));
        bindCommand("battle", new MenuCommand(menus::battles));
        bindCommand("upgrader", new MenuCommand(player -> menus.upgrader(player, 0)));
        bindCommand("storage", new MenuCommand(player -> menus.storage(player, 0)));
        bindCommand("upgrades", new MenuCommand(menus::upgrades));
        bindCommand("island", new MenuCommand(player -> islands.home(player)));
        bindCommand("visit", new VisitCommand(this));
        bindCommand("cardadmin", new AdminCommand(this));

        getServer().getScheduler().runTaskTimer(this, this::drainMainThreadQueue, 1L, 1L);
        // Shop sales: every 10 seconds, pay out what customers have bought
        getServer().getScheduler().runTaskTimer(this, shop::settleOnline, 200L, 200L);
        resourcePack.load();
        customers.start();
        islands.start();

        // Players already online (e.g. after /reload) need an account too
        for (Player player : Bukkit.getOnlinePlayers()) {
            economy.ensureAccount(player);
            delivery.claim(player, true);
        }
        logExpectedValues();
        getLogger().info("Loaded " + cards.size() + " cards and " + settings.packs().size() + " pack(s).");
    }

    @Override
    public void onDisable() {
        if (resourcePack != null) {
            resourcePack.stop();
        }
        if (customers != null) {
            customers.stop();
        }
        if (database != null) {
            // 1. let running database work finish, 2. run its callbacks (hand out items),
            // 3. finish pack openings, 4. save the delivery state and close the database.
            database.awaitIdle();
            drainMainThreadQueue();
            database.awaitIdle();
            drainMainThreadQueue();
            if (openings != null) {
                openings.flushAll();
            }
            database.shutdown();
            mainThreadQueue.clear();
        }
    }

    /** Loads config.yml and cards.yml. Keeps the old values if something is wrong. */
    public void loadConfigs() throws ConfigException {
        reloadConfig();
        File cardsFile = new File(getDataFolder(), "cards.yml");
        CardRegistry newCards = CardRegistry.load(YamlConfiguration.loadConfiguration(cardsFile));
        Boxes newBoxes = Boxes.load(YamlConfiguration.loadConfiguration(new File(getDataFolder(), "boxes.yml")),
                newCards);
        Settings newSettings = Settings.load(getConfig(), newCards, newBoxes.quests());
        this.boxes = newBoxes;
        this.cards = newCards;
        this.settings = newSettings;
    }

    /** Warns in the console if a pack pays out more on the buylist than it costs (free money). */
    public void logExpectedValues() {
        var game = settings.gameplay();
        if (game.averageGradeMultiplier() - 1 >= game.gradeFee()) {
            getLogger().warning("Grading earns coins on average! Raise grading.fee or lower the multipliers.");
        }
        double bestShop = settings.gameplay().tiers().values().stream().mapToDouble(t -> t.value()).max()
                .orElse(0) * (1 + boxes.amount(Boxes.PRICE, Integer.MAX_VALUE));
        double mostLuck = boxes.luck(boxes.prestigeMax(), Integer.MAX_VALUE);
        for (Boxes.Box box : boxes.boxes().values()) {
            if (!box.paid()) {
                continue;
            }
            // average card value of this box, estimated by rolling it many times
            var random = new java.util.Random(1);
            double value = 0;
            int rolls = 20_000;
            for (int i = 0; i < rolls; i++) {
                var pull = BoxService.roll(box, mostLuck, cards, settings, random);
                value += dev.marwinius.cardshop.item.ItemFactory.cardValue(pull.def(), pull.condition(), pull.foil(),
                        settings.foilMultiplier());
            }
            if (value / rolls * box.cards() * bestShop >= box.price() * 1.05) {
                getLogger().warning("Box " + box.id() + " can pay out more than it costs with full luck. "
                        + "Raise its price in boxes.yml.");
            }
        }
        for (var pack : settings.packs().values()) {
            double expected = settings.expectedBuylistPerPack(pack, cards);
            getLogger().info(String.format(java.util.Locale.US,
                    "%s: price %d, expected buylist payout %.0f (%.0f%%)",
                    pack.id(), pack.price(), expected, expected * 100 / pack.price()));
            // Best a player can do: sell every card at the most expensive shop price.
            double bestRate = settings.gameplay().tiers().values().stream()
                    .mapToDouble(t -> t.value()).max().orElse(0);
            if (expected / settings.buylistRate() * bestRate >= pack.price()) {
                getLogger().warning("Pack " + pack.id() + " pays out more in the card shop than it costs! "
                        + "Lower the shop tier values or raise the price.");
            }
            if (expected >= pack.price()) {
                getLogger().warning("Pack " + pack.id() + " pays out more on the buylist than it costs! "
                        + "Players can make infinite coins. Lower buylist-rate or raise the price.");
            }
        }
    }

    private void bindCommand(String name, TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().warning("Command /" + name + " is missing from plugin.yml");
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /**
     * Runs code on the main server thread (needed for anything touching players or the world).
     * From another thread it is queued and run on the next tick, or during shutdown.
     */
    public void sync(Runnable runnable) {
        if (Bukkit.isPrimaryThread()) {
            runnable.run();
        } else {
            mainThreadQueue.add(runnable);
        }
    }

    private void drainMainThreadQueue() {
        Runnable next;
        while ((next = mainThreadQueue.poll()) != null) {
            try {
                next.run();
            } catch (RuntimeException e) {
                getLogger().log(Level.SEVERE, "Error in a CardShop task", e);
            }
        }
    }

    public Boxes boxes() {
        return boxes;
    }

    public Actions actions() {
        return actions;
    }

    public BoxService boxService() {
        return boxService;
    }

    public BattleService battles() {
        return battles;
    }

    public UpgradeService upgrades() {
        return upgrades;
    }

    public IslandService islands() {
        return islands;
    }

    public ShopBuilder shopBuilder() {
        return shopBuilder;
    }

    public CustomerService customers() {
        return customers;
    }

    public StorageService cardStorage() {
        return cardStorage;
    }

    public Settings settings() {
        return settings;
    }

    public CardRegistry cards() {
        return cards;
    }

    public Database database() {
        return database;
    }

    public ItemFactory items() {
        return items;
    }

    public DeliveryService delivery() {
        return delivery;
    }

    public EconomyService economy() {
        return economy;
    }

    public PackService packs() {
        return packs;
    }

    public BuylistService buylist() {
        return buylist;
    }

    public PackOpeningManager openings() {
        return openings;
    }

    public ShopService shop() {
        return shop;
    }

    public GradingService grading() {
        return grading;
    }

    public Menus menus() {
        return menus;
    }

    public ResourcePackService resourcePack() {
        return resourcePack;
    }
}
