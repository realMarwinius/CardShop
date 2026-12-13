package dev.marwinius.cardshop.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;

import java.util.Locale;

/** Small helpers for chat messages. */
public final class Msg {

    private static final Component PREFIX = Component.text("[", NamedTextColor.DARK_GRAY)
            .append(Component.text("CardShop", NamedTextColor.GOLD))
            .append(Component.text("] ", NamedTextColor.DARK_GRAY));

    private Msg() {
    }

    public static void info(CommandSender to, String text) {
        to.sendMessage(PREFIX.append(Component.text(text, NamedTextColor.GRAY)));
    }

    public static void ok(CommandSender to, String text) {
        to.sendMessage(PREFIX.append(Component.text(text, NamedTextColor.GREEN)));
    }

    public static void error(CommandSender to, String text) {
        to.sendMessage(PREFIX.append(Component.text(text, NamedTextColor.RED)));
    }

    public static void send(CommandSender to, Component message) {
        to.sendMessage(PREFIX.append(message));
    }

    /** Item names and lore are italic by default in Minecraft; this turns that off. */
    public static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /** 12345 -> "12,345" */
    /** "any moment", "about 40s" or "about 3 min". */
    public static String soon(long millis) {
        long seconds = millis / 1000;
        return seconds <= 5 ? "any moment" : seconds < 90 ? "about " + seconds + "s"
                : "about " + Math.round(seconds / 60.0) + " min";
    }

    public static String coins(long amount) {
        return String.format(Locale.US, "%,d", amount);
    }
}
