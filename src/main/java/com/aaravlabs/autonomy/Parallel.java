package com.aaravlabs.autonomy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * A {@link State} that runs several states at the same time: its children all start together,
 * each advances on every iteration, and the group ends when its last child ends.
 *
 * <p>For the parts of a routine that overlap in real life -- a flywheel spinning up while the
 * elevator feeds it, an intake running while the robot drives to the next pickup. A
 * {@link Submachine} sequences those steps, so expressing the overlap there means relying on
 * work latched by an earlier step still being in effect during a later one, which is
 * invisible in the route and breaks the moment the steps are reordered.
 *
 * <pre>{@code
 * new Parallel("ShootWindow",
 *         new SpinUpState(shooter, gate),
 *         new WaitState("FeedWindow", 2.5))
 * }</pre>
 *
 * <h2>How the branches are driven</h2>
 *
 * <p>Each child runs in its own {@link StateMachine}, started when the group is entered and
 * updated once per group {@code loop()}, in the order the children were given. That keeps the
 * runner's stack a single path, as it has always been: the group is a leaf as far as the
 * enclosing machine is concerned, and inside the group each branch is an ordinary sequence
 * with the ordinary guarantees -- a branch's states loop at least once, a finished branch's
 * state is stopped before the branch moves on, and a branch that is a {@link Submachine}
 * nests exactly as it would anywhere else. Groups nest in both directions: a {@code Parallel}
 * inside a {@code Submachine}, a {@code Submachine} inside a {@code Parallel}, either inside
 * either.
 *
 * <p>Because each branch is advanced in turn within one iteration, {@code loop()}s interleave
 * in child order, and a branch that ends mid-iteration still lets the branches after it have
 * theirs. Nothing about the branches is concurrent in the threaded sense -- they share the
 * OpMode loop, like everything else in this library.
 *
 * <h2>Ending</h2>
 *
 * <p>The group ends when every branch has finished, so it costs as many iterations as its
 * slowest branch. There is deliberately no "ends when the first child ends" mode: in a route,
 * that state is almost always a mistake that stops feeding a mechanism the moment its spin-up
 * finished, and the symmetric mistake -- teardown running while a branch is still working --
 * is the failure this class exists to make unwritable. If a phase should end early, say so
 * with an exit condition, as a {@link Submachine} does.
 *
 * <p>An exit condition is read after the group's {@code loop()}, so every branch gets that
 * iteration first. When it fires -- or when the enclosing machine stops the group -- every
 * branch that is still running is stopped before the group itself stops, so a mechanism a
 * branch was holding is still released, the same guarantee {@link Submachine} makes.
 *
 * <h2>Doing something on entry or exit</h2>
 *
 * <p>As with {@link Submachine}, {@code init()}, {@code loop()} and {@code stop()} are
 * overridable. A subclass that overrides {@code init()} must call {@code super.init()}: that
 * is what starts the branches.
 */
public class Parallel implements State {

    /**
     * The default exit condition: never leave early. See {@link Submachine}'s {@code NEVER}
     * for why a group that "forgets" its exit condition should run everything it holds.
     */
    private static final BooleanSupplier NEVER = () -> false;

    private final String name;
    private final List<State> children;

    /**
     * The exit condition this group was constructed with, and the one {@link #exitWhen} adds
     * to. See {@link Submachine}'s {@code baseExitCondition}.
     */
    private final BooleanSupplier baseExitCondition;

    /** {@link #baseExitCondition}, plus whatever {@link #exitWhen} has added since entry. */
    private BooleanSupplier exitCondition;

    /**
     * The end condition handed to the runner: the exit condition, or every branch finished.
     * One supplier, allocated once, reading the fields it combines, so the per-iteration
     * check stays a pair of field reads.
     */
    private final BooleanSupplier endCondition = () -> exitCondition.getAsBoolean() || allFinished();

    /** How many non-group states this group holds, directly or nested. */
    private final int steps;

    /** The clock this group's timer and branch machines measure against. */
    private final LongSupplier nanoTime;

    private final LazyTimer timers = new LazyTimer();

    /** One machine per child, created and started on entry. Null until then. */
    private List<StateMachine> branches;

    /**
     * Creates a group that runs {@code children} at the same time.
     *
     * @throws NullPointerException     if {@code name} or {@code children} is {@code null}
     * @throws IllegalArgumentException if {@code children} is empty, or contains a {@code null}
     */
    public Parallel(String name, State... children) {
        this(name, Arrays.asList(Objects.requireNonNull(children, "children")));
    }

    /**
     * Creates a group that runs {@code children} at the same time, measuring its timer and its
     * branch machines against an explicit clock, so a test outside this package can make
     * timings deterministic.
     *
     * <p>Only needed by tests. The other constructors measure against {@link System#nanoTime()}.
     *
     * @throws NullPointerException     if any argument is {@code null}
     * @throws IllegalArgumentException if {@code children} is empty, or contains a {@code null}
     */
    public Parallel(String name, LongSupplier nanoTime, State... children) {
        this(name, Arrays.asList(Objects.requireNonNull(children, "children")), NEVER, nanoTime);
    }

    /**
     * Creates a group that runs {@code children} at the same time.
     *
     * @throws NullPointerException     if {@code name} or {@code children} is {@code null}
     * @throws IllegalArgumentException if {@code children} is empty, or contains a {@code null}
     */
    public Parallel(String name, List<State> children) {
        this(name, children, NEVER);
    }

    /**
     * Creates a group that runs {@code children} at the same time, and can also be left early.
     *
     * <p>{@code exitCondition} is read once per OpMode iteration, after the group's
     * {@code loop()} -- and therefore after every branch's. When it fires, every branch still
     * running is stopped before the group itself stops, so a mechanism a branch was holding
     * is still released.
     *
     * @param exitCondition ends the group early when it returns {@code true}
     * @throws NullPointerException     if any argument is {@code null}
     * @throws IllegalArgumentException if {@code children} is empty, or contains a {@code null}
     */
    public Parallel(String name, List<State> children, BooleanSupplier exitCondition) {
        this(name, children, exitCondition, System::nanoTime);
    }

    /**
     * Creates a group that runs {@code children} at the same time, can be left early, and
     * measures against an explicit clock.
     *
     * @throws NullPointerException     if any argument is {@code null}
     * @throws IllegalArgumentException if {@code children} is empty, or contains a {@code null}
     */
    public Parallel(String name, List<State> children, BooleanSupplier exitCondition,
            LongSupplier nanoTime) {
        this.name = Objects.requireNonNull(name, "name");
        this.exitCondition = Objects.requireNonNull(exitCondition, "exitCondition");
        this.baseExitCondition = this.exitCondition;
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        Objects.requireNonNull(children, "children");

        List<State> copy = new ArrayList<>(children.size());
        int count = 0;
        for (int i = 0; i < children.size(); i++) {
            State child = children.get(i);
            if (child == null) {
                throw new IllegalArgumentException(
                        "Child " + i + " of parallel group '" + name + "' is null");
            }
            copy.add(child);
            count += Submachine.stepsIn(child);
        }
        if (copy.isEmpty()) {
            throw new IllegalArgumentException(
                    "Parallel group '" + name + "' needs at least one child; a group with nothing in it is never entered");
        }
        this.children = Collections.unmodifiableList(copy);
        this.steps = count;
    }

    @Override
    public final BooleanSupplier endCondition() {
        return endCondition;
    }

    /**
     * Starts one branch machine per child, in order. A subclass overriding this must call
     * {@code super.init()} first, or no branch will ever run.
     */
    @Override
    public void init() {
        List<StateMachine> started = new ArrayList<>(children.size());
        for (State child : children) {
            StateMachine branch = new StateMachine(Collections.singletonList(child), nanoTime);
            branch.start();
            started.add(branch);
        }
        branches = started;
    }

    /** Advances every branch that has not finished, in the order the children were given. */
    @Override
    public void loop() {
        if (branches == null) {
            return;
        }
        for (StateMachine branch : branches) {
            if (!branch.isFinished()) {
                branch.update();
            }
        }
    }

    /**
     * Stops every branch that is still running, so each active state releases what it holds.
     *
     * <p>Branches that ran to completion have already stopped their states, and
     * {@link StateMachine#stop()} on a finished machine does nothing, so this is safe to call
     * on every exit path: normal completion, early exit, and the machine being stopped.
     */
    @Override
    public void stop() {
        if (branches == null) {
            return;
        }
        for (StateMachine branch : branches) {
            branch.stop();
        }
    }

    @Override
    public final String name() {
        return name;
    }

    /** Whether every branch has run to completion. False before entry. */
    private boolean allFinished() {
        if (branches == null) {
            return false;
        }
        for (StateMachine branch : branches) {
            if (!branch.isFinished()) {
                return false;
            }
        }
        return true;
    }

    /**
     * This group's {@link Timer}, named after this group. Built on first call and reused
     * after. See {@link Submachine#timer()}.
     */
    protected final Timer timer() {
        return timers.get(nanoTime, name);
    }

    /** Starts this group's timer over, with no timeout. See {@link Submachine#startTimer()}. */
    protected final void startTimer() {
        timers.start(nanoTime, name);
    }

    /**
     * Starts this group's timer over, expiring after {@code seconds}. Hand
     * {@link Timer#hasElapsed()} to {@link #exitWhen} so the deadline actually ends the group.
     * See {@link Submachine#startTimer(double)}.
     *
     * @param seconds how long before {@link Timer#hasElapsed()} returns {@code true}
     * @throws IllegalArgumentException if {@code seconds} is negative, NaN, or infinite
     */
    protected final void startTimer(double seconds) {
        timers.start(nanoTime, name, seconds);
    }

    /**
     * Adds a way to leave this group early, alongside the one it was constructed with. Call
     * from {@link #init()}, after {@code super.init()}. See {@link Submachine#exitWhen}.
     *
     * @throws NullPointerException if {@code condition} is {@code null}
     */
    protected final void exitWhen(BooleanSupplier condition) {
        Objects.requireNonNull(condition, "condition");
        // Captured into a local first, as in Submachine: a lambda reading this.exitCondition
        // would otherwise find the lambda itself and recurse.
        BooleanSupplier existing = exitCondition;
        exitCondition = () -> existing.getAsBoolean() || condition.getAsBoolean();
    }

    /**
     * Restores the exit condition this group was constructed with. Called by the runner
     * immediately before {@link #init()}, as for a {@link Submachine}.
     */
    final void prepareForEntry() {
        exitCondition = baseExitCondition;
    }

    /** Stops this group's timer, so it reports no further time. See {@link Submachine#stopTimer()}. */
    protected final void stopTimer() {
        timers.stop();
    }

    /** The states this group holds. Package private, like {@link Submachine#children()}. */
    final List<State> children() {
        return children;
    }

    /** The branch machines, or empty before entry. Package private, for the enclosing machine. */
    final List<StateMachine> branches() {
        return branches == null ? Collections.emptyList() : branches;
    }

    /** How many non-group states this group holds, directly or nested. */
    final int stepCount() {
        return steps;
    }
}
