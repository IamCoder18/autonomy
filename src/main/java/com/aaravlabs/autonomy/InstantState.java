package com.aaravlabs.autonomy;

import java.util.Objects;

/**
 * A state that does its work once, on entry, and ends on its first iteration.
 *
 * <p>For the steps that are an action rather than a duration: set a servo position, latch a
 * mechanism override, publish a command. Those steps used to be hand-rolled as an
 * {@link AbstractState} whose end condition was installed in the constructor or on a flag the
 * first {@code loop()} set -- both against the contract {@link AbstractState} documents, and
 * both easy to get subtly wrong. This is that shape, stated once:
 *
 * <pre>{@code
 * new InstantState("Chopper up", () -> chopper.setPosition(FlowerChopper.CLOSED_POSITION))
 * }</pre>
 *
 * <p>The action runs in {@link #init()}, so it lands in the same iteration the runner enters
 * the state, and the state ends after its one guaranteed {@code loop()}. An instant state
 * holds nothing, so there is nothing for {@link #stop()} to release -- if the action starts
 * something that must later be stopped, that stopping is a later step's job, and naming it as
 * its own instant step keeps the pair visible in the route.
 *
 * <p>Use it only for work that is complete the moment it is issued. If the effect matters --
 * a motor actually reaching power, a wheel actually stopping -- the state that waits for it
 * should end on that feedback, not on the issuing.
 */
public final class InstantState extends AbstractState {

    private final String name;
    private final Runnable action;

    /**
     * Creates an instant state named "Instant".
     *
     * @param action what to do on entry
     * @throws NullPointerException if {@code action} is {@code null}
     */
    public InstantState(Runnable action) {
        this("Instant", action);
    }

    /**
     * Creates an instant state.
     *
     * @param name label shown on the Driver Station while it runs, e.g. "Chopper up"
     * @param action what to do on entry
     * @throws NullPointerException if {@code name} or {@code action} is {@code null}
     */
    public InstantState(String name, Runnable action) {
        this.name = Objects.requireNonNull(name, "name");
        this.action = Objects.requireNonNull(action, "action");
    }

    @Override
    public void init() {
        action.run();
        setEndCondition(() -> true);
    }

    @Override
    public void loop() {
        // Nothing to do: the work happened in init(), and the end condition above ends
        // this state after this one loop.
    }

    @Override
    public String name() {
        return name;
    }
}
