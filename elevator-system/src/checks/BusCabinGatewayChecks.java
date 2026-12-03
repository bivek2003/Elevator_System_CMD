package checks;

import Utilities.Message;
import api.Direction;
import bus.*;
import manager.TripController;
import sim.MotionEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Runs checks for cabin-to-bus message translation and gateway behavior.
 */
public class BusCabinGatewayChecks {

    private static int checksRun = 0;
    private static int checksFailed = 0;

    public static void main(String[] args) {

        initialAnnouncementChecks();
        callServedChecks();
        queuedCallsChecks();
        gotoAndServiceChecks();
        invalidCallChecks();
        sameFloorChecks();
        otherElevatorChecks();
        constructorChecks();
        faultChecks();
        fireChecks();
        doorHoldChecks();
        chimeChecks();

        System.out.println(checksRun + " checks run, " + checksFailed + " failed");
        if (checksFailed > 0) {
            System.exit(1);
        }
    }

    /** One CABIN_STATUS message: P1 stopped, P2 floor, P3 direction. */
    private record Status(int stopped, int floor, int direction) {}

    /** The status of a car that has stopped at a floor. */
    private static Status stoppedAt(int floor) {
        return new Status(1, floor, BusCodes.DIR_IDLE);
    }

    /** One car, one bus, a command-center connection, and a monitor that listens to what the cabin publishes. */
    private static class Rig {
        final MotionEngine engine = new MotionEngine();
        final TripController trip = new TripController(engine);
        final BusStandIn bus = new BusStandIn();
        final BusMessageDispatcher center = bus.connect();
        final BusMessageDispatcher monitor = bus.connect();
        final BusCabinGateway gateway;

        Rig() {
            monitor.subscribe(BusCodes.CABIN_STATUS, BusCodes.ELEVATOR_1);
            monitor.subscribe(BusCodes.ALIGN, BusCodes.ELEVATOR_1);
            monitor.subscribe(BusCodes.CAR_FAULT, BusCodes.ELEVATOR_1);
            monitor.subscribe(BusCodes.DOOR_COMMAND, BusCodes.ELEVATOR_1);
            monitor.subscribe(BusCodes.ARRIVAL_CHIME, BusCodes.ELEVATOR_1);
            gateway = new BusCabinGateway(engine, trip, bus.connect(), BusCodes.ELEVATOR_1);
        }

        void run(int ticks) {
            for (int i = 0; i < ticks; i++) {
                gateway.update();
                trip.controlStep();
                engine.tick();
            }
        }

        /**
         * Creates or queues the requested cabin-call message.
         *
         * @param subtopic subtopic number
         * @param floor floor number
         */
        void call(int subtopic, int floor) {
            // Integration: Send the dispatcher's command directly to the cabin.
            send(BusCodes.GOTO, subtopic, floor);
        }

        /**
         * Queues or sends a message to the connected router or bus endpoint.
         *
         * @param topic topic number
         * @param subtopic subtopic number
         * @param floor floor number
         */
        void send(int topic, int subtopic, int floor) {
            center.publish(Message.ofPayload(topic, subtopic, floor));
        }

        /**
         * Takes every CABIN_STATUS the monitor has queued, oldest first.
         *
         * @return the resulting List value
         */
        List<Status> statuses() {
            List<Status> found = new ArrayList<>();
            for (Message m : drain(BusCodes.CABIN_STATUS)) {
                found.add(new Status(m.payload(1), m.payload(2), m.payload(3)));
            }
            return found;
        }

        /**
         * Takes every CABIN_STATUS queued and keeps only the stopped ones. A repeat of the same status
         * (the heartbeat) counts once, so this lists the stops, not the repeats.
         *
         * @return the stopped statuses, oldest first, without immediate repeats
         */
        List<Status> stoppedStatuses() {
            List<Status> stops = new ArrayList<>();
            for (Status s : statuses()) {
                if (s.stopped() == 1 && (stops.isEmpty() || !stops.get(stops.size() - 1).equals(s))) {
                    stops.add(s);
                }
            }
            return stops;
        }

        /**
         * Takes every ALIGN or CAR_FAULT message queued, and returns payload byte 1 of each.
         *
         * @param topic topic number
         * @return the resulting List value
         */
        List<Integer> firstBytes(int topic) {
            List<Integer> found = new ArrayList<>();
            for (Message m : drain(topic)) {
                found.add(m.payload(1));
            }
            return found;
        }

        /**
         * Removes and returns queued messages for the requested topic.
         *
         * @param topic topic number
         * @return the resulting List value
         */
        private List<Message> drain(int topic) {
            List<Message> messages = new ArrayList<>();
            Optional<Message> next = monitor.get(topic, BusCodes.ELEVATOR_1);
            while (next.isPresent()) {
                messages.add(next.get());
                next = monitor.get(topic, BusCodes.ELEVATOR_1);
            }
            return messages;
        }

        /**
         * Forgets everything announced so far
         */
        void clear() {
            statuses();
            firstBytes(BusCodes.ALIGN);
            firstBytes(BusCodes.CAR_FAULT);
        }
    }

    /**
     * Checks the gateway’s initial status announcements.
     */
    private static void initialAnnouncementChecks() {
        Rig rig = new Rig();
        rig.run(1);
        check(rig.statuses().equals(List.of(stoppedAt(1))), "the first update announces stopped at floor 1, direction idle");
        check(rig.firstBytes(BusCodes.ALIGN).equals(List.of(BusCodes.ALIGN_BOTTOM)),
                "the first update announces the car is aligned with the bottom of the shaft");

        rig.run(50);
        check(rig.statuses().isEmpty(), "the status is not repeated while the car sits still");
        check(rig.firstBytes(BusCodes.ALIGN).isEmpty(), "the alignment is not repeated while the car sits still");
    }

    /**
     * Checks that a cabin call is served and reported.
     */
    private static void callServedChecks() {
        Rig rig = new Rig();
        rig.run(1);
        rig.clear();

        rig.call(BusCodes.ELEVATOR_1, 5);
        rig.run(100);
        check(rig.engine.isMoving(), "the car is travelling after the call");
        List<Status> travelling = rig.statuses();
        check(!travelling.isEmpty() && travelling.stream().allMatch(t -> t.stopped() == 0 && t.direction() == BusCodes.DIR_UP),
                "while the car travels up, every status says not stopped and direction up");

        rig.run(2000);
        check(rig.engine.isFloorAligned(5), "a cabin call for floor 5 takes the car to floor 5");
        check(rig.stoppedStatuses().equals(List.of(stoppedAt(5))),
                "one status is published, stopped at floor 5, and none for the floors it passed");
        check(rig.firstBytes(BusCodes.ALIGN).equals(List.of(BusCodes.ALIGN_NONE)),
                "the alignment goes to none when the car leaves floor 1 and stays none until it stops at floor 5");

        //The command center calls a car stale after 5 s of silence, so a parked car repeats its status
        rig.statuses();
        try {
            Thread.sleep(1100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        rig.run(1);
        check(rig.statuses().equals(List.of(stoppedAt(5))), "a parked car repeats its stopped status after about a second");
    }

    /**
     * Checks that queued calls are served in order.
     */
    private static void queuedCallsChecks() {
        Rig rig = new Rig();
        rig.run(1);
        rig.clear();

        rig.call(BusCodes.ELEVATOR_1, 3);
        rig.call(BusCodes.ELEVATOR_1, 2);
        rig.call(BusCodes.ELEVATOR_1, 4);
        rig.run(4000);
        check(rig.engine.isFloorAligned(4), "three calls are served and the car ends at floor 4");
        check(rig.stoppedStatuses().equals(List.of(stoppedAt(3), stoppedAt(2), stoppedAt(4))),
                "calls are served in the order they arrived (3, then 2, then 4), one status each");
    }

    /**
     * Checks GOTO and service-mode message handling.
     */
    private static void gotoAndServiceChecks() {
        Rig rig = new Rig();
        rig.run(1);
        rig.clear();

        rig.send(BusCodes.GOTO, BusCodes.ELEVATOR_1, 3);
        rig.run(2000);
        check(rig.engine.isFloorAligned(3), "GOTO takes the car to the floor");
        check(rig.stoppedStatuses().equals(List.of(stoppedAt(3))), "GOTO ends with a stopped status at floor 3");

        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 2);
        rig.run(2000);
        check(rig.engine.isFloorAligned(2), "SERVICE takes the car to the floor");
        check(rig.stoppedStatuses().equals(List.of(stoppedAt(2))), "SERVICE ends with a stopped status at floor 2");
    }

    /**
     * Checks that invalid floor calls are ignored or rejected.
     */
    private static void invalidCallChecks() {
        Rig rig = new Rig();
        rig.run(1);

        rig.call(BusCodes.ELEVATOR_1, 0);
        rig.call(BusCodes.ELEVATOR_1, 11);
        rig.call(BusCodes.ELEVATOR_1, 255);
        //The old number style puts the floor in payload byte 6, so payload byte 1 is 0 and the call is not a floor
        rig.center.publish(Message.of(BusCodes.GOTO, BusCodes.ELEVATOR_1, 5));
        rig.run(200);
        check(rig.engine.isFloorAligned(1), "invalid floors and old-style messages do not move the car");

        rig.call(BusCodes.ELEVATOR_1, 2);
        rig.run(2000);
        check(rig.engine.isFloorAligned(2), "invalid floors are skipped and the valid call is still served");
    }

    /**
     * Checks the behavior of a request for the current floor.
     */
    private static void sameFloorChecks() {
        Rig rig = new Rig();
        rig.run(1);
        rig.clear();

        rig.call(BusCodes.ELEVATOR_1, 1);
        rig.run(200);
        check(rig.engine.isFloorAligned(1), "a call for the current floor does not move the car");
        check(rig.statuses().isEmpty(), "a call for the current floor publishes no new status");
        check(rig.firstBytes(BusCodes.ALIGN).isEmpty(), "a call for the current floor publishes no alignment change");
    }

    /**
     * Checks that messages for another elevator are not consumed.
     */
    private static void otherElevatorChecks() {
        Rig rig = new Rig();
        rig.run(1);

        rig.call(BusCodes.ELEVATOR_2, 5);
        rig.run(200);
        check(rig.engine.isFloorAligned(1), "a call for elevator 2 is ignored by elevator 1");
    }

    /**
     * Checks constructor validation and initial state.
     */
    private static void constructorChecks() {
        MotionEngine engine = new MotionEngine();
        TripController trip = new TripController(engine);
        BusStandIn bus = new BusStandIn();
        checkRejects(() -> new BusCabinGateway(engine, trip, bus.connect(), 0), "elevator 0 rejected");
        checkRejects(() -> new BusCabinGateway(engine, trip, bus.connect(), 5), "elevator 5 rejected");
    }

    /**
     * Checks publication of elevator fault messages.
     */
    private static void fireChecks() {
        //Fire while the car is parked at floor 5
        Rig rig = new Rig();
        rig.run(1);
        rig.clear();
        rig.call(BusCodes.ELEVATOR_1, 5);
        rig.run(2000);
        check(rig.engine.isFloorAligned(5), "fire setup: the car is at floor 5");
        rig.firstBytes(BusCodes.DOOR_COMMAND);
        rig.statuses();

        rig.send(BusCodes.FIRE, BusCodes.ALL, 1);
        rig.run(3000);
        check(rig.engine.isFloorAligned(1), "a fire takes the car down to floor 1");
        check(rig.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(1)), "the doors are told to open once, at floor 1");
        check(rig.stoppedStatuses().contains(stoppedAt(1)), "the car reports stopped at floor 1");

        rig.call(BusCodes.ELEVATOR_1, 7);
        rig.run(1500);
        check(rig.engine.isFloorAligned(1), "calls are ignored during a fire");

        // Integration: Verify that the right key is needed after Fire Reset.
        rig.send(BusCodes.FIRE, BusCodes.ALL, 0);
        rig.run(5);
        check(rig.firstBytes(BusCodes.DOOR_COMMAND).isEmpty(), "reset alone keeps the doors open");
        rig.call(BusCodes.ELEVATOR_1, 3);
        rig.run(1500);
        check(rig.engine.isFloorAligned(1), "reset alone keeps the car at the recall floor");
        rig.send(BusCodes.KEY, BusCodes.ELEVATOR_2, 1);
        rig.run(5);
        check(rig.firstBytes(BusCodes.DOOR_COMMAND).isEmpty(), "another car's key does not close these doors");
        rig.send(BusCodes.KEY, BusCodes.ELEVATOR_1, 1);
        rig.run(5);
        check(rig.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(0)), "the right key releases the recalled car");
        rig.call(BusCodes.ELEVATOR_1, 3);
        rig.run(1500);
        check(rig.engine.isFloorAligned(3), "after reset and key release the car serves calls again");

        //A key turned when there is no fire changes nothing
        Rig quiet = new Rig();
        quiet.run(1);
        quiet.clear();
        quiet.send(BusCodes.KEY, BusCodes.ELEVATOR_1, 1);
        quiet.run(5);
        check(quiet.firstBytes(BusCodes.DOOR_COMMAND).isEmpty(), "a key without a fire sends no door command");

        //Fire while the car is travelling: the trip is finished, then the car goes to floor 1
        Rig moving = new Rig();
        moving.run(1);
        moving.clear();
        moving.call(BusCodes.ELEVATOR_1, 9);
        moving.run(100);
        check(moving.engine.isMoving(), "fire setup: the car is travelling");
        moving.send(BusCodes.FIRE, BusCodes.ALL, 1);
        moving.run(6000);
        check(moving.engine.isFloorAligned(1), "a fire during a trip still ends at floor 1");
        check(moving.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(1)), "the doors open once after the trip");

        //Fire while already at floor 1: the doors open at once
        Rig home = new Rig();
        home.run(1);
        home.clear();
        home.send(BusCodes.FIRE, BusCodes.ALL, 1);
        home.run(5);
        check(home.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(1)), "a fire at floor 1 opens the doors straight away");

        Rig test = new Rig();
        test.center.publish(Message.fireTest());
        test.run(5);
        check(test.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(1)), "Fire Test still opens the doors at floor 1");
        test.center.publish(Message.fire(false));
        test.run(5);
        check(test.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(0)), "Fire Reset closes the doors after a test without a key");
        test.call(BusCodes.ELEVATOR_1, 3);
        test.run(1500);
        check(test.engine.isFloorAligned(3), "the car answers a call after test reset without a key");

        Rig mixed = new Rig();
        mixed.center.publish(Message.fireTest());
        mixed.run(5);
        mixed.firstBytes(BusCodes.DOOR_COMMAND);
        mixed.center.publish(Message.fire(true));
        mixed.center.publish(Message.fire(false));
        mixed.run(5);
        check(mixed.firstBytes(BusCodes.DOOR_COMMAND).isEmpty(), "a hallway alarm raised during a test still needs a key");
        mixed.center.publish(Message.key(BusCodes.ELEVATOR_1, true));
        mixed.run(5);
        check(mixed.firstBytes(BusCodes.DOOR_COMMAND).equals(List.of(0)), "the key releases a car after the hallway alarm is reset");
    }

    private static void faultChecks() {
        Rig rig = new Rig();
        rig.run(1);
        rig.clear();

        rig.engine.startMotor(Direction.Up);      //runaway: no trip, so nothing brakes
        rig.run(1000);
        check(rig.engine.isTopLimitTripped(), "the runaway car trips the top lever");
        check(rig.firstBytes(BusCodes.CAR_FAULT).equals(List.of(BusCodes.FAULT)),
                "the top lever fault is announced once, with the fault code in payload byte 1");
        check(rig.stoppedStatuses().isEmpty(), "a car stopped at a lever has no floor, so no stopped status is published");

        rig.call(BusCodes.ELEVATOR_1, 5);
        rig.run(40);
        check(rig.firstBytes(BusCodes.CAR_FAULT).isEmpty(), "the fault is not announced twice");
        check(rig.statuses().isEmpty(), "a call is ignored while locked out");
        check(rig.engine.getPosition() == MotionEngine.MAX_POSITION, "the car stays at the lever");

        Rig low = new Rig();
        low.run(1);
        low.clear();
        low.engine.startMotor(Direction.Down);
        low.run(200);
        check(low.engine.isBottomLimitTripped(), "the runaway car trips the bottom lever");
        check(low.firstBytes(BusCodes.CAR_FAULT).equals(List.of(BusCodes.FAULT)),
                "the bottom lever fault is announced once");
    }

    /**
     * Asserts that the supplied condition is true and reports the message if it is false.
     *
     * @param condition condition that must be true for the check to pass
     * @param message description printed when the check fails
     */

    /**
     * Checks that a blocked or overloaded door keeps the car from leaving, and that the car goes once the door is clear.
     */
    private static void doorHoldChecks() {
        Rig rig = new Rig();
        rig.run(1);

        rig.center.publish(Message.doorStatus(BusCodes.ELEVATOR_1, false, true, true, false));     // something in the doorway
        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 6);
        rig.run(1500);
        check(rig.engine.isFloorAligned(1), "a blocked door keeps the car at its floor");

        rig.center.publish(Message.doorStatus(BusCodes.ELEVATOR_1, false, true, false, false));    // doorway clear
        rig.run(1500);
        check(rig.engine.isFloorAligned(6), "the waiting call is served once the door is clear");

        rig.center.publish(Message.doorStatus(BusCodes.ELEVATOR_1, false, true, false, true));     // overloaded
        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 2);
        rig.run(1500);
        check(rig.engine.isFloorAligned(6), "an overloaded car stays at its floor");

        rig.center.publish(Message.doorStatus(BusCodes.ELEVATOR_1, false, true, false, false));    // load reduced
        rig.run(1500);
        check(rig.engine.isFloorAligned(2), "the car leaves once the load is reduced");

        rig.center.publish(Message.doorStatus(BusCodes.ELEVATOR_2, false, true, true, true));      // another car's door
        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 4);
        rig.run(1500);
        check(rig.engine.isFloorAligned(4), "another car's blocked door does not hold this car");
    }

    /** Takes every ARRIVAL_CHIME the monitor has queued, as {floor, leaving direction} pairs. */
    private static List<List<Integer>> chimes(Rig rig) {
        List<List<Integer>> out = new ArrayList<>();
        Optional<Message> m = rig.monitor.get(BusCodes.ARRIVAL_CHIME, BusCodes.ELEVATOR_1);
        while (m.isPresent()) {
            out.add(List.of(m.get().payload(1), m.get().payload(2)));
            m = rig.monitor.get(BusCodes.ARRIVAL_CHIME, BusCodes.ELEVATOR_1);
        }
        return out;
    }

    /**
     * Checks that the car sends one ARRIVAL_CHIME each time it stops at a floor, and none while parked or moving.
     */
    private static void chimeChecks() {
        Rig rig = new Rig();
        rig.run(200);
        check(chimes(rig).isEmpty(), "a car parked since start-up does not chime");

        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 4);
        rig.run(100);
        check(rig.engine.isMoving() && chimes(rig).isEmpty(), "no chime while the car is still travelling");
        rig.run(1500);
        check(chimes(rig).equals(List.of(List.of(4, BusCodes.DIR_IDLE))),
                "one chime at floor 4, leaving in no direction");
        rig.run(1500);
        check(chimes(rig).isEmpty(), "no more chimes while it stays parked");

        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 7);
        rig.send(BusCodes.SERVICE, BusCodes.ELEVATOR_1, 2);
        rig.run(4000);
        check(chimes(rig).equals(List.of(List.of(7, BusCodes.DIR_DOWN), List.of(2, BusCodes.DIR_IDLE))),
                "chimes at 7 (leaving down toward 2) and then at 2");
    }

    private static void check(boolean condition, String message) {
        checksRun++;
        if (!condition) {
            checksFailed++;
            System.out.println("FAIL: " + message);
        }
    }

    /**
     * Checks rejects and reports a failure when the expectation is not met.
     *
     * @param action operation expected to throw an exception
     * @param message description printed when the check fails
     */
    private static void checkRejects(Runnable action, String message) {
        boolean threw = false;
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, message);
    }
}
