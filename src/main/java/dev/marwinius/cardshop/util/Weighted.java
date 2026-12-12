package dev.marwinius.cardshop.util;

import java.util.Map;
import java.util.random.RandomGenerator;

/** Picks a key from a map of weights. */
public final class Weighted {

    private Weighted() {
    }

    public static <T> T pick(Map<T, Integer> weights, RandomGenerator random) {
        int total = 0;
        for (int weight : weights.values()) {
            total += Math.max(0, weight);
        }
        if (total <= 0) {
            throw new IllegalArgumentException("All weights are zero");
        }
        int roll = random.nextInt(total);
        for (Map.Entry<T, Integer> entry : weights.entrySet()) {
            roll -= Math.max(0, entry.getValue());
            if (roll < 0) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("Unreachable");
    }
}
