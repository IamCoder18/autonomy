package com.aaravlabs.autonomy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Concurrent groups: branches started together, each advanced every iteration, the group
 * ending with its slowest branch.
 *
 * <p>Assertions are made against an ordered log of lifecycle callbacks, as in
 * {@link SubmachineTest}, because the interleaving is the contract: every branch loops on
 * every iteration until it finishes, and leaving the group -- however it leaves -- stops
 * every branch that is still running.
 */
class ParallelTest {

    private final List<String> log = new ArrayList<>();

    @Test
    @DisplayName("branches start together and the group ends when its slowest branch does")
    void branchesRunTogetherUntilTheSlowestEnds() {
        StateMachine machine = new StateMachine(
                new Parallel("p",
                        RecordingState.lasting("a", log, 1),
                        RecordingState.lasting("b", log, 3)),
                RecordingState.lasting("z", log, 1));

        machine.start();
        runToCompletion(machine);

        assertEquals(
                Arrays.asList(
                        "a.init", "b.init",
                        "a.loop", "a.stop", "b.loop",
                        "b.loop",
                        "b.loop", "b.stop",
                        "z.init", "z.loop", "z.stop"),
                log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("a branch may itself be a Submachine, sequencing inside the concurrency")
    void aBranchMayBeASubmachine() {
        StateMachine machine = new StateMachine(
                new Parallel("p",
                        new RecordingSubmachine("g", log,
                                RecordingState.lasting("s1", log, 1),
                                RecordingState.lasting("s2", log, 1)),
                        RecordingState.lasting("x", log, 3)));

        machine.start();
        runToCompletion(machine);

        assertEquals(
                Arrays.asList(
                        "g.init", "s1.init", "x.init",
                        "g.loop", "s1.loop", "s1.stop", "s2.init", "x.loop",
                        "g.loop", "s2.loop", "s2.stop", "g.stop", "x.loop",
                        "x.loop", "x.stop"),
                log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("an exit condition stops every branch still running, in child order")
    void exitConditionStopsEveryRunningBranch() {
        AtomicBoolean leave = new AtomicBoolean(false);
        StateMachine machine = new StateMachine(
                new Parallel("p",
                        Arrays.asList(
                                RecordingState.lasting("a", log, 100),
                                RecordingState.lasting("b", log, 100)),
                        leave::get),
                RecordingState.lasting("z", log, 1));

        machine.start();
        machine.update();
        leave.set(true);
        runToCompletion(machine);

        assertEquals(
                Arrays.asList(
                        "a.init", "b.init",
                        "a.loop", "b.loop",
                        "a.loop", "b.loop", "a.stop", "b.stop",
                        "z.init", "z.loop", "z.stop"),
                log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("stopping the machine mid-group stops the active state in every branch")
    void stoppingTheMachineStopsEveryBranch() {
        StateMachine machine = new StateMachine(
                new Parallel("p",
                        RecordingState.lasting("a", log, 100),
                        new RecordingSubmachine("g", log,
                                RecordingState.lasting("s", log, 100))));

        machine.start();
        machine.update();
        machine.update();
        machine.stop();

        assertEquals(
                Arrays.asList(
                        "a.init", "g.init", "s.init",
                        "a.loop", "g.loop", "s.loop",
                        "a.loop", "g.loop", "s.loop",
                        "a.stop", "s.stop", "g.stop"),
                log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("steps are counted through a parallel group, and it reports itself as current")
    void stepsAreCountedThroughTheGroup() {
        Parallel parallel = new Parallel("p",
                RecordingState.lasting("a", log, 5),
                RecordingState.lasting("b", log, 5));
        StateMachine machine = new StateMachine(
                parallel,
                new Submachine("g", Arrays.asList(
                        RecordingState.lasting("c", log, 1),
                        new Parallel("inner",
                                RecordingState.lasting("d", log, 1),
                                RecordingState.lasting("e", log, 1)))));

        assertEquals(5, machine.stepCount());

        machine.start();
        // Several branches are running at once, so there is no one step to name: the group
        // itself is current, at the offset its first branch would have had.
        assertSame(parallel, machine.currentState());
        assertEquals(0, machine.currentStepIndex());
    }

    @Test
    @DisplayName("the group's own timer can end it by timeout, stopping the branches")
    void timerTimeoutEndsTheGroup() {
        FakeClock clock = new FakeClock();
        StateMachine machine = new StateMachine(new TimedParallel(clock,
                RecordingState.lasting("a", log, 100),
                RecordingState.lasting("b", log, 100)));

        machine.start();
        machine.update();
        assertFalse(machine.isFinished(), "nothing has timed out yet");

        clock.advance(1.0);
        runToCompletion(machine);

        assertEquals(
                Arrays.asList(
                        "a.init", "b.init",
                        "a.loop", "b.loop",
                        "a.loop", "b.loop", "a.stop", "b.stop"),
                log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("the same group entered twice starts fresh branches both times")
    void reEntryStartsFreshBranches() {
        Parallel parallel = new Parallel("p",
                RecordingState.lasting("a", log, 1),
                RecordingState.lasting("b", log, 1));
        StateMachine machine = new StateMachine(Arrays.asList(parallel, parallel));

        machine.start();
        runToCompletion(machine);

        assertEquals(
                Arrays.asList(
                        "a.init", "b.init", "a.loop", "a.stop", "b.loop", "b.stop",
                        "a.init", "b.init", "a.loop", "a.stop", "b.loop", "b.stop"),
                log);
        assertTrue(machine.isFinished());
    }

    @Test
    @DisplayName("a group with no children, or a null child, is rejected at construction")
    void emptyAndNullChildrenAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Parallel("p"));
        assertThrows(IllegalArgumentException.class,
                () -> new Parallel("p", RecordingState.lasting("a", log, 1), null));
        assertThrows(NullPointerException.class,
                () -> new Parallel(null, RecordingState.lasting("a", log, 1)));
    }

    @Test
    @DisplayName("current leaves name every running branch, and a finished branch drops out")
    void currentLeavesFlattenBranches() {
        StateMachine machine = new StateMachine(
                new Parallel("p",
                        RecordingState.lasting("a", log, 1),
                        new RecordingSubmachine("g", log,
                                RecordingState.lasting("s1", log, 1),
                                RecordingState.lasting("s2", log, 100))));

        machine.start();
        assertEquals(Arrays.asList("a", "s1"), names(machine.currentLeaves()));

        machine.update();
        assertEquals(Arrays.asList("s2"), names(machine.currentLeaves()));
    }

    @Test
    @DisplayName("the route describes as a numbered tree, groups indented under their number")
    void describeRouteRendersTheTree() {
        StateMachine machine = new StateMachine(
                RecordingState.lasting("a", log, 1),
                new Submachine("grp", Arrays.asList(
                        RecordingState.lasting("b", log, 1),
                        new Parallel("par",
                                RecordingState.lasting("c", log, 1),
                                RecordingState.lasting("d", log, 1)))),
                RecordingState.lasting("e", log, 1));

        assertEquals(
                "Route (5 steps)\n"
                        + "1. a\n"
                        + "2. grp (submachine)\n"
                        + "    2.1. b\n"
                        + "    2.2. par (parallel)\n"
                        + "        2.2.1. c\n"
                        + "        2.2.2. d\n"
                        + "3. e",
                machine.describeRoute());
    }

    private static List<String> names(List<State> states) {
        List<String> out = new ArrayList<>();
        for (State state : states) {
            out.add(state.name());
        }
        return out;
    }

    /** A group that starts its own timer on entry and leaves when it runs out. */
    private class TimedParallel extends Parallel {

        TimedParallel(FakeClock clock, State... children) {
            super("timed", clock, children);
        }

        @Override
        public void init() {
            super.init();
            startTimer(1.0);
            exitWhen(timer()::hasElapsed);
        }
    }

    private static void runToCompletion(StateMachine machine) {
        for (int guard = 0; guard < 1000 && !machine.isFinished(); guard++) {
            machine.update();
        }
        assertTrue(machine.isFinished(), "the route should have finished within 1000 updates");
    }
}
