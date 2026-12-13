package com.aaravlabs.autonomy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One-shot actions: the work happens on entry, and the state ends after its one loop.
 */
class InstantStateTest {

    private final List<String> log = new ArrayList<>();

    @Test
    @DisplayName("runs its action on entry and ends after one loop")
    void runsOnEntryAndEndsAfterOneLoop() {
        StateMachine machine = new StateMachine(
                new InstantState("act", () -> log.add("action")),
                RecordingState.lasting("z", log, 1));

        machine.start();
        // The action has already happened: entry is when an instant state does its work,
        // not its first loop.
        assertEquals(Arrays.asList("action"), log);

        machine.update();
        machine.update();

        assertEquals(Arrays.asList("action", "z.init", "z.loop", "z.stop"), log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("runs its action exactly once, however many iterations the route takes")
    void runsExactlyOnce() {
        int[] runs = {0};
        StateMachine machine = new StateMachine(
                new InstantState("act", () -> runs[0]++),
                RecordingState.lasting("z", log, 3));

        machine.start();
        for (int i = 0; i < 10 && !machine.isFinished(); i++) {
            machine.update();
        }

        assertEquals(1, runs[0]);
    }

    @Test
    @DisplayName("is named by the caller, or \"Instant\" by default")
    void naming() {
        assertEquals("Chopper up", new InstantState("Chopper up", () -> { }).name());
        assertEquals("Instant", new InstantState(() -> { }).name());
    }

    @Test
    @DisplayName("installs a real end condition on entry, so it is never mistaken for a forgotten one")
    void installsItsEndConditionOnEntry() {
        InstantState state = new InstantState("act", () -> { });
        StateMachine machine = new StateMachine(state);

        machine.start();

        assertFalse(state.isEndConditionDefaulted());
    }

    @Test
    @DisplayName("a null name or action is rejected at construction")
    void nullsAreRejected() {
        assertThrows(NullPointerException.class, () -> new InstantState(null, () -> { }));
        assertThrows(NullPointerException.class, () -> new InstantState("act", null));
        assertThrows(NullPointerException.class, () -> new InstantState((Runnable) null));
    }
}
