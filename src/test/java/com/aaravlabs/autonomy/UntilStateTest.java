package com.aaravlabs.autonomy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Waiting on the world: a condition, optionally bounded by a timeout.
 */
class UntilStateTest {

    private final List<String> log = new ArrayList<>();
    private final FakeClock clock = new FakeClock();

    @Test
    @DisplayName("ends when its condition becomes true")
    void endsWhenTheConditionBecomesTrue() {
        AtomicBoolean ready = new AtomicBoolean(false);
        StateMachine machine = new StateMachine(
                new UntilState("wait", ready::get, 10.0, clock),
                RecordingState.lasting("z", log, 1));

        machine.start();
        machine.update();
        assertFalse(machine.isFinished());

        ready.set(true);
        machine.update();
        machine.update();

        assertEquals(Arrays.asList("z.init", "z.loop", "z.stop"), log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("a condition already true on entry still loops once, then ends")
    void alreadyTrueConditionStillLoopsOnce() {
        StateMachine machine = new StateMachine(
                new UntilState("wait", () -> true, 10.0, clock),
                RecordingState.lasting("z", log, 1));

        machine.start();
        machine.update();

        assertEquals(Arrays.asList("z.init"), log);
    }

    @Test
    @DisplayName("ends on its timeout when the condition never comes")
    void endsOnTimeout() {
        StateMachine machine = new StateMachine(
                new UntilState("wait", () -> false, 1.0, clock),
                RecordingState.lasting("z", log, 1));

        machine.start();
        machine.update();
        assertFalse(machine.isFinished());

        clock.advance(1.0);
        machine.update();

        assertEquals(Arrays.asList("z.init"), log);
    }

    @Test
    @DisplayName("without a timeout, only the condition ends it")
    void unboundedWaitsForTheCondition() {
        AtomicBoolean ready = new AtomicBoolean(false);
        StateMachine machine = new StateMachine(
                new UntilState("wait", ready::get),
                RecordingState.lasting("z", log, 1));

        machine.start();
        clock.advance(3600.0);
        for (int i = 0; i < 5; i++) {
            machine.update();
        }
        assertFalse(machine.isFinished(), "elapsed time alone must not end an unbounded wait");

        ready.set(true);
        machine.update();
        assertEquals(Arrays.asList("z.init"), log);
    }

    @Test
    @DisplayName("bad arguments are rejected at construction, not discovered mid-route")
    void badArgumentsAreRejected() {
        assertThrows(NullPointerException.class, () -> new UntilState(null, () -> true));
        assertThrows(NullPointerException.class, () -> new UntilState("wait", null));
        assertThrows(NullPointerException.class, () -> new UntilState(null, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new UntilState("wait", () -> true, -1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new UntilState("wait", () -> true, Double.NaN));
    }

    @Test
    @DisplayName("is named by the caller, or \"Until\" by default")
    void naming() {
        assertEquals("WaitAtRpm", new UntilState("WaitAtRpm", () -> true, 1.0, clock).name());
        assertEquals("Until", new UntilState(() -> true, 1.0).name());
        assertEquals("Until", new UntilState(() -> true).name());
    }
}
