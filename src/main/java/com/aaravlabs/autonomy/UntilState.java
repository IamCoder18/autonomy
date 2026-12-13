package com.aaravlabs.autonomy;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Waits for a condition to become true, then ends.
 *
 * <p>The companion to {@link WaitState}, which waits for a duration: this one waits for the
 * world -- a wheel at speed, a sensor seeing game pieces, a beam breaking. It is the state a
 * branch of a {@link Parallel} reaches for when its next step depends on something outside
 * the route, and the state a sequential step reaches for when "wait until" is the whole job:
 *
 * <pre>{@code
 * new UntilState("WaitAtRpm", () -> shooter.atRpm(), 4.0)
 * }</pre>
 *
 * <h2>Give it a timeout</h2>
 *
 * <p>The constructor with a timeout ends the state on whichever comes first, the condition
 * or the timer -- the same give-up bound {@link AbstractState}'s timer exists for. A wait
 * with no bound is how an autonomous routine freezes for the rest of the match when the
 * thing it is watching never happens (a renamed telemetry topic will do it), so prefer the
 * bounded form. The unbounded constructor exists for conditions the team has reason to
 * trust completely, and says so in its name's absence of a number.
 *
 * <p>The condition is the caller's to make cheap and non-blocking, exactly as for
 * {@link State#endCondition()}: it is read once per iteration.
 */
public final class UntilState extends AbstractState {

    private final String name;
    private final BooleanSupplier condition;
    private final Double timeoutSeconds;

    /**
     * Creates a wait named "Until", with no timeout: it ends only when {@code condition}
     * becomes true.
     *
     * @param condition what ends the wait; read once per iteration
     * @throws NullPointerException if {@code condition} is {@code null}
     */
    public UntilState(BooleanSupplier condition) {
        this("Until", condition, null, System::nanoTime);
    }

    /**
     * Creates a wait with no timeout: it ends only when {@code condition} becomes true.
     *
     * @param name label shown on the Driver Station while it runs, e.g. "WaitAtRpm"
     * @param condition what ends the wait; read once per iteration
     * @throws NullPointerException if {@code name} or {@code condition} is {@code null}
     */
    public UntilState(String name, BooleanSupplier condition) {
        this(name, condition, null, System::nanoTime);
    }

    /**
     * Creates a wait named "Until", ending when {@code condition} becomes true or
     * {@code timeoutSeconds} elapse, whichever comes first.
     *
     * @param condition what ends the wait; read once per iteration
     * @param timeoutSeconds how long to wait before giving up anyway; must be >= 0
     * @throws NullPointerException     if {@code condition} is {@code null}
     * @throws IllegalArgumentException if {@code timeoutSeconds} is negative, NaN, or infinite
     */
    public UntilState(BooleanSupplier condition, double timeoutSeconds) {
        this("Until", condition, timeoutSeconds, System::nanoTime);
    }

    /**
     * Creates a wait ending when {@code condition} becomes true or {@code timeoutSeconds}
     * elapse, whichever comes first.
     *
     * @param name label shown on the Driver Station while it runs, e.g. "WaitAtRpm"
     * @param condition what ends the wait; read once per iteration
     * @param timeoutSeconds how long to wait before giving up anyway; must be >= 0
     * @throws NullPointerException     if {@code name} or {@code condition} is {@code null}
     * @throws IllegalArgumentException if {@code timeoutSeconds} is negative, NaN, or infinite
     */
    public UntilState(String name, BooleanSupplier condition, double timeoutSeconds) {
        this(name, condition, timeoutSeconds, System::nanoTime);
    }

    /**
     * Creates a bounded wait measuring against an explicit clock, so a test outside this
     * package can make timings deterministic. The other constructors measure against
     * {@link System#nanoTime()}.
     *
     * @throws NullPointerException     if {@code name}, {@code condition}, or {@code nanoTime} is {@code null}
     * @throws IllegalArgumentException if {@code timeoutSeconds} is negative, NaN, or infinite
     */
    public UntilState(String name, BooleanSupplier condition, double timeoutSeconds,
            LongSupplier nanoTime) {
        super(nanoTime);
        this.name = Objects.requireNonNull(name, "name");
        this.condition = Objects.requireNonNull(condition, "condition");
        Timing.requireFiniteNonNegative(timeoutSeconds);
        this.timeoutSeconds = timeoutSeconds;
    }

    private UntilState(String name, BooleanSupplier condition, Double timeoutSeconds,
            LongSupplier nanoTime) {
        super(nanoTime);
        this.name = Objects.requireNonNull(name, "name");
        this.condition = Objects.requireNonNull(condition, "condition");
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public void init() {
        if (timeoutSeconds != null) {
            startTimer(timeoutSeconds.doubleValue());
        }
        setEndCondition(
                () -> condition.getAsBoolean() || (timeoutSeconds != null && timer().hasElapsed()));
    }

    @Override
    public void loop() {
        // Nothing to do beyond holding the condition: this state ends on the world, or on
        // its timer, neither of which needs per-iteration work here.
    }

    @Override
    public String name() {
        return name;
    }
}
