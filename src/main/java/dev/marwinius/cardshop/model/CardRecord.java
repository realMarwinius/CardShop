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
 * @param grade       0 = not graded, otherwise the grade it got (see "grading" in config.yml)
 */
public record CardRecord(UUID uuid, String cardId, String conditionId, UUID owner, String status, long createdAt,
                         int grade, boolean foil) {

    /** A card without the foil finish. */
    public CardRecord(UUID uuid, String cardId, String conditionId, UUID owner, String status, long createdAt,
                      int grade) {
        this(uuid, cardId, conditionId, owner, status, createdAt, grade, false);
    }

    public static final String ACTIVE = "ACTIVE";
    public static final String SOLD = "SOLD";
    /** On a shelf in the player's card shop. */
    public static final String LISTED = "LISTED";

    /** In the card storage, not in any inventory. */
    public static final String STORED = "STORED";
    /** Bet in the upgrader: gone. */
    public static final String UPGRADED = "UPGRADED";

    public boolean isActive() {
        return ACTIVE.equals(status);
    }
}
