package T03ControlCenter;

import java.util.concurrent.atomic.AtomicReference;

// Shares the latest snapshot between the bus worker and the dispatcher.
public final class LatestState {
    private final AtomicReference<State> current = new AtomicReference<>(State.initial());

    public void UpdateState(State s) { current.set(s); }

    public State get() { return current.get(); }
}
