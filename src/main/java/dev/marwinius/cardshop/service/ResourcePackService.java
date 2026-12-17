package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * Sends the CardShop resource pack to every player on join.
 * <p>
 * Players download it from "resource-pack.url" (by default the GitHub release). With
 * "resource-pack.host.enabled" the plugin instead serves the pack inside its jar on a small web server.
 */
public final class ResourcePackService {

    /** Same id every time, so a new version replaces the old one on the client. */
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("cardshop-resource-pack".getBytes(StandardCharsets.UTF_8));
    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private static final String OLD_DEFAULT_URL =
            "https://github.com/realMarwinius/CardShop/releases/download/latest/CardShop-ResourcePack.zip";
    /** This test version's pack, uploaded by the build of the new-gamemode branch. */
    private static final String GAMEMODE_URL =
            "https://github.com/realMarwinius/CardShop/releases/download/gamemode/CardShop-ResourcePack.zip";

    private final CardShopPlugin plugin;
    private volatile String url;
    private volatile byte[] hash;
    /** Built-in hosting: the web server and the path the pack is served under. */
    private HttpServer server;
    private ExecutorService serverThreads;
    private String selfPath;
    private int selfPort;

    public ResourcePackService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** Reads the config and (re)loads the pack. Sends it to online players once it is ready. */
    public void load() {
        stop();
        url = null;
        hash = null;
        // PackManager takes the pack out of this jar and sends it merged with the packs of the other plugins.
        if (plugin.getServer().getPluginManager().getPlugin("PackManager") != null) {
            plugin.getLogger().info("Resource pack: sent by PackManager.");
            return;
        }
        if (!plugin.getConfig().getBoolean("resource-pack.item-models", true)) {
            return;
        }
        String configUrl = plugin.getConfig().getString("resource-pack.url", "").trim();
        if (plugin.getConfig().getBoolean("resource-pack.host.enabled", false)) {
            host();
            return;
        }
        // Empty, or the old link to the pack without the new cards: use this version's pack.
        if (configUrl.isEmpty() || configUrl.equals(OLD_DEFAULT_URL)) {
            configUrl = GAMEMODE_URL;
        }
        String configSha1 = plugin.getConfig().getString("resource-pack.sha1", "").trim();
        if (!configSha1.isEmpty()) {
            try {
                apply(configUrl, HexFormat.of().parseHex(configSha1));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("resource-pack.sha1 is not a valid SHA-1, working it out instead.");
                download(configUrl);
            }
            return;
        }
        download(configUrl);
    }

    /** Serves the pack that is inside the jar. */
    private void host() {
        byte[] zip;
        byte[] sha1;
        try (InputStream in = plugin.getResource("resourcepack.zip")) {
            if (in == null) {
                plugin.getLogger().severe("This jar has no resource pack inside. Build it with ./gradlew build.");
                return;
            }
            zip = in.readAllBytes();
            sha1 = MessageDigest.getInstance("SHA-1").digest(zip);
        } catch (IOException | NoSuchAlgorithmException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not read the built-in resource pack", e);
            return;
        }
        int port = plugin.getConfig().getInt("resource-pack.host.port", 8163);
        String path = "/cardshop-" + HexFormat.of().formatHex(sha1) + ".zip";
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException | IllegalArgumentException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not host the resource pack on port " + port
                    + ". Pick a free port in resource-pack.host.port.", e);
            return;
        }
        serverThreads = Executors.newFixedThreadPool(4, task -> {
            Thread thread = new Thread(task, "CardShop-PackHost");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(serverThreads);
        // Only this one file can be downloaded; everything else is "not found".
        server.createContext("/", exchange -> {
            try (exchange) {
                if (!exchange.getRequestMethod().equals("GET")
                        || !exchange.getRequestURI().getPath().equals(path)) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", "application/zip");
                exchange.sendResponseHeaders(200, zip.length);
                exchange.getResponseBody().write(zip);
            }
        });
        server.start();
        selfPath = path;
        selfPort = port;
        hash = sha1;
        plugin.getLogger().info("Hosting the resource pack on port " + port + " (" + zip.length / 1024
                + " KB). That port must be open to your players.");
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            send(player);
        }
    }

    /** Stops the built-in web server (plugin disable and reload). */
    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (serverThreads != null) {
            serverThreads.shutdownNow();
            serverThreads = null;
        }
        selfPath = null;
    }

    /**
     * The download link for the built-in pack. The address is the one in the config, or else the one this
     * player typed to join, which normally reaches this machine.
     */
    private String selfUrl(Player player) {
        String address = plugin.getConfig().getString("resource-pack.host.public-address", "").trim();
        if (address.isEmpty()) {
            InetSocketAddress joined = player.getVirtualHost();
            address = joined == null ? "" : joined.getHostString();
            if (address.endsWith(".")) {
                address = address.substring(0, address.length() - 1);
            }
            if (address.isEmpty()) {
                plugin.getLogger().warning("Don't know which address " + player.getName()
                        + " used. Set resource-pack.host.public-address in config.yml.");
                return null;
            }
            if (address.contains(":")) {
                address = "[" + address + "]"; // IPv6
            }
        }
        // "host:1234" overrides the port, e.g. if your host maps it to a different one outside
        boolean hasPort = address.matches(".*[^:]:[0-9]+$") && (address.indexOf(':') == address.lastIndexOf(':')
                || address.contains("]:"));
        return "http://" + address + (hasPort ? "" : ":" + selfPort) + selfPath;
    }

    private void download(String packUrl) {
        plugin.getLogger().info("Downloading the resource pack to work out its SHA-1: " + packUrl);
        CompletableFuture.supplyAsync(() -> {
            try {
                HttpClient client = HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(15))
                        .build();
                HttpRequest request = HttpRequest.newBuilder(URI.create(packUrl))
                        .timeout(Duration.ofSeconds(60))
                        .header("User-Agent", "CardShop-Plugin")
                        .GET()
                        .build();
                HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("HTTP " + response.statusCode());
                }
                byte[] body = response.body();
                if (body.length == 0 || body.length > MAX_BYTES) {
                    throw new IllegalStateException("unexpected size " + body.length + " bytes");
                }
                return MessageDigest.getInstance("SHA-1").digest(body);
            } catch (Exception e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }).whenComplete((sha1, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not download the resource pack from " + packUrl
                        + " - players won't get the card textures. Check resource-pack.url in config.yml.", error);
                return;
            }
            apply(packUrl, sha1);
        }));
    }

    private void apply(String packUrl, byte[] sha1) {
        this.url = packUrl;
        this.hash = sha1;
        plugin.getLogger().info("Resource pack ready (sha1 " + HexFormat.of().formatHex(sha1) + ").");
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            send(player);
        }
    }

    /** Sends the pack to one player (does nothing until the hash is known). */
    public void send(Player player) {
        byte[] sha1 = hash;
        String packUrl = selfPath != null ? selfUrl(player) : url;
        if (packUrl == null || sha1 == null) {
            return;
        }
        boolean required = plugin.getConfig().getBoolean("resource-pack.required", true);
        String prompt = plugin.getConfig().getString("resource-pack.prompt",
                "CardShop needs this pack for the card textures.");
        plugin.getLogger().info("Sending the resource pack to " + player.getName() + ": " + packUrl);
        player.setResourcePack(PACK_ID, packUrl, sha1, Component.text(prompt, NamedTextColor.GOLD), required);
    }
}
