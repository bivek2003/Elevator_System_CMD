package T03ControlCenter;

import Utilities.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

// Assigns hall calls and queues stops for available elevators.
public class ControlCenterManager {
    LatestState state;
    private final OutgoingMessages outgoing;

    final int numElevators = 4;
    List<SortedSet<Integer>> elevatorQueues = new ArrayList<>();


    public ControlCenterManager(LatestState state, OutgoingMessages outgoing) {
        this.state = state;
        this.outgoing = outgoing;

        for (int i = 0; i < numElevators; i++) {
            elevatorQueues.add(new TreeSet<>());
        }
    }

    public void run() throws InterruptedException {
        State last = null;
        while (true) {
            State s = state.get();
            if (s == last) { Thread.sleep(10); continue; }
            last = s;
            for (int i = 0; i < numElevators; i++) {
                // Integration: Drop queued stops for a car while fire or service holds make it unavailable.
                if (!s.Available()[i]) {
                    elevatorQueues.get(i).clear();
                    for (int floor : s.CabinRequests().get(i)) {
                        outgoing.send(new ReturnMessages.ClearButtons(i, floor));
                    }
                }
            }
            // Integration: Clear passenger requests during an alarm. The cabins handle recall movement.
            if (s.Fire()) {
                for (int f : s.UpRequests()) outgoing.send(new ReturnMessages.ClearRequest(f, Message.DIR_UP));
                for (int f : s.DownRequests()) outgoing.send(new ReturnMessages.ClearRequest(f, Message.DIR_DOWN));
                continue;
            }
            queueHallCalls(s, s.UpRequests(), Message.DIR_UP);
            queueHallCalls(s, s.DownRequests(), Message.DIR_DOWN);
            for (int i = 0; i < numElevators; i++) {
                if (!s.Available()[i]) continue;
                elevatorQueues.get(i).addAll(s.CabinRequests().get(i));
                if (s.Stopped()[i]) ServeAndAdvance(s, i);
            }
        }
    }

    // Keep a hall call assigned while that car is available. Reassign if it goes out of service.
    private void queueHallCalls(State state, List<Integer> calls, int direction) {
        for (int floor : calls) {
            if (elevatorQueues.stream().anyMatch(queue -> queue.contains(floor))) continue;
            int car = direction == Message.DIR_UP
                    ? GetClosestUpElevator(state, floor) : GetClosestDownElevator(state, floor);
            if (car >= 0) elevatorQueues.get(car).add(floor);
        }
    }

    private void ServeAndAdvance(State s, int i) {
        int cur = s.CabinLocation()[i];
        SortedSet<Integer> q = elevatorQueues.get(i);

        // Integration: Issue a service stop so the doors also open for calls at the current floor.
        if (q.remove(cur)) {
            outgoing.send(new ReturnMessages.ServiceFloor(i, cur));
            outgoing.send(new ReturnMessages.ClearButtons(i, cur));
            if (s.UpRequests().contains(cur))   outgoing.send(new ReturnMessages.ClearRequest(cur, Message.DIR_UP));
            if (s.DownRequests().contains(cur)) outgoing.send(new ReturnMessages.ClearRequest(cur, Message.DIR_DOWN));
            return;
        }

        SortedSet<Integer> above = q.tailSet(cur + 1), below = q.headSet(cur);
        Integer next = null;
        if (s.CabinDirection()[i] == Message.DIR_DOWN) {
            if (!below.isEmpty()) {
                next = below.last();
            } else if (!above.isEmpty()) {
                next = above.first();
            }
        } else {
            if (!above.isEmpty()) {
                next = above.first();
            } else if (!below.isEmpty()) {
                next = below.last();
            }
        }

        if (next != null) outgoing.send(new ReturnMessages.ServiceFloor(i, next));
    }

    private int GetClosestUpElevator(State s, int floorNumber) {
        int elevator = -1;
        int shortest = 1000;
        for (int i = 0; i < numElevators; i++) {
            if (!s.Available()[i]) continue;
            int dir = s.CabinDirection()[i];
            int difference = floorNumber - s.CabinLocation()[i];
            // Idle, or already going up, and at or below the call
            if ((dir == Message.DIR_IDLE || dir == Message.DIR_UP) && difference >= 0) {
                if (Math.abs(difference) < shortest) { shortest = Math.abs(difference); elevator = i; }
            }
        }
        if (elevator == -1) {
            elevator = GetNearestElevator(s, floorNumber);
        }
        return elevator;
    }

    private int GetClosestDownElevator(State s, int floorNumber) {
        int elevator = -1;
        int shortest = 1000;
        for (int i = 0; i < numElevators; i++) {
            if (!s.Available()[i]) continue;
            int dir = s.CabinDirection()[i];
            int difference = s.CabinLocation()[i] - floorNumber;
            // Idle, or already going down, and at or above the call
            if ((dir == Message.DIR_IDLE || dir == Message.DIR_DOWN) && difference >= 0) {
                if (Math.abs(difference) < shortest) { shortest = Math.abs(difference); elevator = i; }
            }
        }
        if (elevator == -1) {
            elevator = GetNearestElevator(s, floorNumber);
        }
        return elevator;
    }

    private int GetNearestElevator(State s, int floorNumber) {
        int elevator = -1;
        int shortest = Integer.MAX_VALUE;
        for (int i = 0; i < numElevators; i++) {
            if (!s.Available()[i]) continue;
            int difference = Math.abs(floorNumber - s.CabinLocation()[i]);
            if (difference < shortest) {
                shortest = difference;
                elevator = i;
            }
        }
        return elevator;
    }
}
