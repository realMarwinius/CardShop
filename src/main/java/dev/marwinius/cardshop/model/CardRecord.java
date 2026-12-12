package dev.marwinius.cardshop.model;

import java.util.UUID;

/**
 * One physical card that exists in the game. Every card has its own UUID in the database,
 * which is also stored on the item. This is what makes duplicated items detectable.
 *
 * @param uuid        unique id of this card
 * @param cardId      which {@link CardDefinition} it is
 * @param conditionId which {@link Condition} it has
 * @param owner       player who pulled or last sold it
 * @param status      ACTIVE or SOLD
 * @param createdAt   epoch millis
 */
public record CardRecord(UUID uuid, String cardId, String conditionId, UUID owner, String status, long createdAt) {

    public static final String ACTIVE = "ACTIVE";
    public static final String SOLD = "SOLD";

    public boolean isActive() {
        return ACTIVE.equals(status);
    }
}
