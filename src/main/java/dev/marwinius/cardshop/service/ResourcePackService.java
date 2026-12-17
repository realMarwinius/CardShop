package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Sends the CardShop resource pack to every player on join, so server.properties isn't needed.
 * The SHA-1 is worked out automatically by downloading the pack once on startup (and on /cardadmin reload),
 * so a new release never needs a copied hash.
 */
public final class ResourcePackService {

    /** Same id every time, so a new version replaces the old one on the client. */
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("cardshop-resource-pack".getBytes(StandardCharsets.UTF_8));
    private static final long MAX_BYTES = 100L * 1024 * 1024;

    private final CardShopPlugin plugin;
    private volatile String url;
    private volatile byte[] hash;

    public ResourcePackService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** Reads the config and (re)loads the pack hash. Sends the pack to online players once it is ready. */
    public void load() {
        // PackManager takes the pack out of this jar and sends it merged with the packs of the other plugins.
        if (plugin.getServer().getPluginManager().getPlugin("PackManager") != null) {
            plugin.getLogger().info("Resource pack: sent by PackManager.");
            return;
        }
        String configUrl = plugin.getConfig().getString("resource-pack.url", "").trim();
        String configSha1 = plugin.getConfig().getString("resource-pack.sha1", "").trim();
        if (configUrl.isEmpty()) {
            url = null;
            hash = null;
            plugin.getLogger().info("No resource-pack.url set: CardShop does not send a resource pack.");
            return;
        }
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
        String packUrl = url;
        byte[] sha1 = hash;
        if (packUrl == null || sha1 == null) {
            return;
        }
        boolean required = plugin.getConfig().getBoolean("resource-pack.required", true);
        String prompt = plugin.getConfig().getString("resource-pack.prompt",
                "CardShop needs this pack for the card textures.");
        player.setResourcePack(PACK_ID, packUrl, sha1, Component.text(prompt, NamedTextColor.GOLD), required);
    }
}
