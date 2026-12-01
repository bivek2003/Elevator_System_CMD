package T03ControlCenter;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

// Queues dispatcher commands for the bus worker to send.
public final class OutgoingMessages {
    private final ConcurrentLinkedQueue<ReturnMessages> queue = new ConcurrentLinkedQueue<>();

    public void send(ReturnMessages m) { queue.offer(m); }
    public ReturnMessages poll() { return queue.poll(); }
}
