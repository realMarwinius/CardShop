package dev.marwinius.cardshop.config;

/** Thrown when config.yml or cards.yml contains something invalid. */
public final class ConfigException extends Exception {

    public ConfigException(String message) {
        super(message);
    }
}
