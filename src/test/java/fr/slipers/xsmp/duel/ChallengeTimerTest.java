package fr.slipers.xsmp.duel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Compte à rebours d'un défi envoyé (bandeau du menu). */
class ChallengeTimerTest {

    @Test
    void compteDe60A0() {
        long at = 1_000_000;
        assertEquals(60, Duels.secondsLeft(at, at));
        assertEquals(59, Duels.secondsLeft(at, at + 1000));
        assertEquals(1, Duels.secondsLeft(at, at + 59_500));
        assertEquals(0, Duels.secondsLeft(at, at + Duels.CHALLENGE_MS));
        assertEquals(0, Duels.secondsLeft(at, at + 90_000));
    }
}
