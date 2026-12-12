package dev.marwinius.cardshop.service;

/** Thrown inside a transaction to undo it and tell the player why. */
public final class Refused extends RuntimeException {

    public Refused(String message) {
        super(message, null, false, false);
    }
}
