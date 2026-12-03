package bus;

import api.Direction;
import api.MotionControllerAPI;
import manager.TripController;
import sim.MotionEngine;
import Utilities.Message;
import java.util.ArrayDeque;
import java.util.Optional;

/**
 * Translates between elevator cabin state and software-bus messages.
 */
public class BusCabinGateway {

    // The dispatcher sends GOTO for travel or SERVICE for a stop with doors open.
    private static final int[] CALL_TOPICS = {BusCodes.GOTO, BusCodes.SERVICE};

    //How often CABIN_STATUS is repeated while nothing changes. The command center calls a car stale after 5 s.
    private static final long STATUS_REPEAT_NANOS = 1_000_000_000L;

    private final MotionControllerAPI motion;
    private final TripController trip;
    private final BusMessageDispatcher bus;
    private final int elevator;
    // Stores the requested floor and whether the doors should open there.
    private record Stop(int floor, boolean openDoors) { }
    private final ArrayDeque<Stop> pendingFloors = new ArrayDeque<>();
    private Stop activeStop;
    private boolean fireActive;
    private boolean fireTestActive;
    private boolean fireLocked;
    private boolean fireRecall;
    private boolean serviceRequested;
    private boolean outOfService;
    private boolean doorOpen;
    private boolean doorClosed;
    private long lastDoorStatus;
    private boolean waitingForDoorOpen;
    private long keepDoorOpenUntil;
    private long nextDoorCommand;
    private boolean manageDoors;
    private boolean mockDoorOpen;
    private long lastServiceTime = 0;       //System.nanoTime() of the last SERVICE_STATUS
    private boolean serviceAnnounced = false;
    private boolean doorBlocked = false; // latest DOOR_STATUS: something is in the doorway
    private boolean doorOverweight = false; // latest DOOR_STATUS: the car is overloaded
    private boolean lastFault = false;  //false = no fault announced
    private int lastAlignment = -1;     //-1 = nothing announced yet
    private int lastStatus = -1;          //-1 = nothing announced yet
    private long lastStatusTime = 0;       //System.nanoTime() of the last CABIN_STATUS


    /**
     * Creates and initializes the BusCabinGateway instance.
     *
     * @param motion value for motion
     * @param trip trip controller for the cabin
     * @param bus software-bus instance
     * @param elevator elevator identifier
     * @throws IllegalArgumentException if an argument or state violates the method’s requirements
     */
    public BusCabinGateway(MotionControllerAPI motion, TripController trip,
                           BusMessageDispatcher bus, int elevator) {

        if (elevator < BusCodes.ELEVATOR_1 || elevator > BusCodes.ELEVATOR_4) {
            throw new IllegalArgumentException("elevator must be 1 to 4: " + elevator);
        }
        this.motion = motion;
        this.trip = trip;
        this.bus = bus;
        this.elevator = elevator;

        bus.register();
        for (int topic : CALL_TOPICS) {
            bus.subscribe(topic, elevator);
        }
        bus.subscribe(BusCodes.FIRE, BusCodes.ALL);     //building-wide, subtopic 0
        bus.subscribe(BusCodes.KEY, elevator);
        bus.subscribe(BusCodes.ELEVATOR_COMMAND, elevator);     //command center: take out of / return to service
        bus.subscribe(BusCodes.DOOR_STATUS, elevator);          //our door: blocked or overloaded keeps the car where it is
    }

    /**
     * Reads DOOR_STATUS from this car's door and keeps the latest values. P3 = 1 means something is in the
     * doorway and P4 = 1 means the car is overloaded. Either one keeps the car from starting a trip.
     */
    private void readDoorStatus() {
        Optional<Message> status = bus.get(BusCodes.DOOR_STATUS, elevator);
        while (status.isPresent()) {
            boolean blocked = status.get().payload(3) == 1;
            boolean overweight = status.get().payload(4) == 1;
            if (blocked != doorBlocked || overweight != doorOverweight) {
                System.out.println("Elevator " + elevator + (blocked || overweight
                        ? ": waiting, door " + (blocked ? "blocked" : "") + (blocked && overweight ? " and " : "") + (overweight ? "overloaded" : "")
                        : ": door clear"));
            }
            // Integration: Read the door limits and report time before allowing the car to move.
            doorOpen = status.get().flag(1) && !status.get().flag(2);
            doorClosed = status.get().flag(2) && !status.get().flag(1);
            lastDoorStatus = System.nanoTime();
            doorBlocked = blocked;
            doorOverweight = overweight;
            status = bus.get(BusCodes.DOOR_STATUS, elevator);
        }
    }

    // The integrated launch has real door telemetry. The motion-only harnesses do not.
    public void manageDoors() {
        manageDoors = true;
    }

    // Integration: Keep a service request separate from the state confirmed after recall.
    private void readServiceCommands() {
        Optional<Message> command = bus.get(BusCodes.ELEVATOR_COMMAND, elevator);
        while (command.isPresent()) {
            int value = command.get().payload(1);
            if (value <= 1) serviceRequested = value == 0;
            command = bus.get(BusCodes.ELEVATOR_COMMAND, elevator);
        }
    }

    // A test recalls the cars while active. Only a hallway alarm latches the key hold.
    private void readFireAndKey() {
        Optional<Message> fire = bus.get(BusCodes.FIRE, BusCodes.ALL);
        while (fire.isPresent()) {
            Message message = fire.get();
            int value = message.payload(1);
            // Integrated cars follow the dispatcher. Standalone motion checks can inject FIRE directly.
            if ((!manageDoors || message.isFireReport()) && message.subtopic() == BusCodes.ALL && value <= 1) {
                boolean testOnly = message.isFireTest() && (!fireActive || fireTestActive);
                if (value == 1 && !testOnly && (!fireActive || fireTestActive)) {
                    fireLocked = true;
                    fireRecall = true;
                }
                fireActive = value == 1;
                fireTestActive = testOnly;
            }
            fire = bus.get(BusCodes.FIRE, BusCodes.ALL);
        }
        Optional<Message> key = bus.get(BusCodes.KEY, elevator);
        while (key.isPresent()) {
            if (key.get().payload(1) == 1) fireLocked = false;
            key = bus.get(BusCodes.KEY, elevator);
        }
    }

    // Integration: Keep recall active until the car parks and its fire or service hold clears.
    private boolean recallRequested() {
        return fireActive || fireLocked || fireRecall || serviceRequested;
    }

    // Integration: Drop normal trips during recall and avoid queueing the same stop twice.
    private void readCalls() {
        boolean lockedOut = limitTripped() || recallRequested();
        if (lockedOut) pendingFloors.clear();
        for (int topic : CALL_TOPICS) {
            Optional<Message> call = bus.get(topic, elevator);
            while (call.isPresent()) {
                int floor = call.get().payload(1);
                if (!lockedOut && floor >= 1 && floor <= MotionEngine.FLOORS
                        && (activeStop == null || activeStop.floor() != floor)
                        && pendingFloors.stream().noneMatch(stop -> stop.floor() == floor)) {
                    pendingFloors.addLast(new Stop(floor, topic == BusCodes.SERVICE));
                }
                call = bus.get(topic, elevator);
            }
        }
    }

    private void drive(long now) {
        if (limitTripped() || trip.isTripActive() || motion.isMoving()) return;

        if (!serviceRequested && outOfService) {
            outOfService = false;
            serviceAnnounced = false;
        }
        // Integration: Complete recall at floor 1 and confirm out of service once the doors open.
        if (recallRequested()) {
            activeStop = null;
            waitingForDoorOpen = false;
            keepDoorOpenUntil = 0;
            if (motion.isFloorAligned(1)) {
                commandDoor(true, now);
                if (!manageDoors || doorOpen && doorIsFresh(now)) {
                    fireRecall = false;
                    if (serviceRequested && !outOfService) {
                        outOfService = true;
                        serviceAnnounced = false;
                    }
                }
            } else if (readyToMove(now)) {
                trip.goToFloor(1);
            }
            return;
        }

        // Integration: Open at a service stop and give passengers time to board.
        if (activeStop != null) {
            if (activeStop.openDoors() && motion.isFloorAligned(activeStop.floor())) {
                waitingForDoorOpen = true;
            }
            activeStop = null;
        }
        if (waitingForDoorOpen || now < keepDoorOpenUntil) {
            commandDoor(true, now);
            if (waitingForDoorOpen && (!manageDoors || doorOpen && doorIsFresh(now))) {
                waitingForDoorOpen = false;
                keepDoorOpenUntil = manageDoors ? now + 2_000_000_000L : 0;
            }
            return;
        }

        // Integration: A request at the current floor can open the doors without moving the car.
        Stop next = pendingFloors.peekFirst();
        if (next != null && motion.isFloorAligned(next.floor())) {
            pendingFloors.removeFirst();
            if (next.openDoors()) {
                waitingForDoorOpen = true;
                commandDoor(true, now);
                return;
            }
        }
        if (readyToMove(now) && !pendingFloors.isEmpty()) {
            activeStop = pendingFloors.removeFirst();
            trip.goToFloor(activeStop.floor());
        }
    }

    private boolean doorIsFresh(long now) {
        return lastDoorStatus != 0 && now - lastDoorStatus < 2_000_000_000L;
    }

    // Integration: Wait for clear warnings and a recent fully closed door report before departure.
    private boolean readyToMove(long now) {
        if (doorBlocked || doorOverweight) return false;
        if (!manageDoors) {
            commandDoor(false, now);
            return true;
        }
        if (!doorIsFresh(now) || !doorClosed) {
            commandDoor(false, now);
            return false;
        }
        return true;
    }

    // Integration: Resend the door command at intervals until the sensor confirms it.
    private void commandDoor(boolean open, long now) {
        if (!manageDoors) {
            if (mockDoorOpen != open) bus.publish(Message.doorCommand(elevator, open));
            mockDoorOpen = open;
            return;
        }
        if ((doorIsFresh(now) && (open ? doorOpen : doorClosed)) || now < nextDoorCommand) return;
        bus.publish(Message.doorCommand(elevator, open));
        nextDoorCommand = now + 250_000_000L;
    }

    /** Send on the bus only what has changed */
    /**
     * The direction the car will leave in after stopping at this floor: toward its next waiting call, or none.
     *
     * @param floor the floor the car stopped at
     * @return BusCodes.DIR_UP, BusCodes.DIR_DOWN or BusCodes.DIR_IDLE
     */
    private int leavingDirection(int floor) {
        Stop next = pendingFloors.peekFirst();
        if (next == null || next.floor() == floor) {
            return BusCodes.DIR_IDLE;
        }
        return next.floor() > floor ? BusCodes.DIR_UP : BusCodes.DIR_DOWN;
    }

    private void publishChanges() {
        boolean fault = limitTripped();
        if (fault != lastFault) {
            bus.publish(Message.carFault(elevator, fault));
            lastFault = fault;
        }

        //SERVICE_STATUS: on every change and repeated, so the command center knows the car is alive and can enable its button
        long nowService = System.nanoTime();
        if (!serviceAnnounced || nowService - lastServiceTime >= STATUS_REPEAT_NANOS) {
            bus.publish(Message.serviceStatus(elevator, !outOfService));
            serviceAnnounced = true;
            lastServiceTime = nowService;
        }

        //ALIGN: the sensors at the ends of the shaft. Bottom is the floor 1 zone and top is the floor 10 zone.
        int alignment = BusCodes.ALIGN_NONE;
        if (motion.isBottomAligned()) {
            alignment += BusCodes.ALIGN_BOTTOM;
        }
        if (motion.isTopAligned()) {
            alignment += BusCodes.ALIGN_TOP;
        }
        if (alignment != lastAlignment) {
            bus.publish(Message.ofPayload(BusCodes.ALIGN, elevator, alignment));
            lastAlignment = alignment;
        }

        //CABIN_STATUS: sent when it changes, and repeated every STATUS_REPEAT_NANOS so a listener can tell a live car from a silent one.
        //Moving (or levelling): stopped = 0, nearest floor, direction of travel. Stopped and level: stopped = 1, the floor, idle.
        boolean travelling = motion.isMoving() || trip.isTripActive();
        int floor = 0;
        int direction = BusCodes.DIR_IDLE;
        if (travelling) {
            int nearest = (int) Math.round(motion.getPosition() / MotionEngine.FLOOR_HEIGHT) + 1;
            floor = Math.max(1, Math.min(MotionEngine.FLOORS, nearest));
            direction = motion.getDirection() == Direction.Up ? BusCodes.DIR_UP : BusCodes.DIR_DOWN;
        } else {
            for (int f = 1; f <= MotionEngine.FLOORS; f++) {
                if (motion.isFloorAligned(f)) {
                    floor = f;
                }
            }
        }
        //A car stopped between floors (a tripped safety lever) has no floor to report
        if (floor == 0) {
            return;
        }
        int status = (travelling ? 0 : 1) * 1000 + floor * 10 + direction;   //one number that changes when anything we report changes

        // ARRIVAL_CHIME: when the car goes from moving to stopped and level at a floor. The panels play the ding.
        boolean wasTravelling = lastStatus >= 0 && lastStatus < 1000;
        if (!travelling && wasTravelling) {
            bus.publish(Message.arrivalChime(elevator, floor, leavingDirection(floor)));
        }

        long now = System.nanoTime();
        if (status != lastStatus || now - lastStatusTime >= STATUS_REPEAT_NANOS) {
            bus.publish(Message.ofPayload(BusCodes.CABIN_STATUS, elevator, travelling ? 0 : 1, floor, direction));
            lastStatus = status;
            lastStatusTime = now;
        }
    }

    /** Updates the component for the current simulation step.*/
    public void update() {
        readFireAndKey();
        readServiceCommands();
        readDoorStatus();
        readCalls();
        publishChanges(); //report the car's state first so a finished trip shows as stopped
        drive(System.nanoTime());

    }

    /**
     * Reports whether either safety lever is tripped, which is the car's one fault.
     *
     * @return true when the top or the bottom lever has been hit
     */
    private boolean limitTripped() {
        return motion.isTopLimitTripped() || motion.isBottomLimitTripped();
    }
}
