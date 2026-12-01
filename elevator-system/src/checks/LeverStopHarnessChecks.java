package checks;

import api.Direction;
import bus.BusCabinGateway;
import bus.BusCodes;
import bus.BusStandIn;
import harness.LeverStopHarness;
import manager.TripController;
import sim.MotionEngine;

/**
 * Checks the safety-lever stop scenarios.
 */
public class LeverStopHarnessChecks {

    private static int checksRun = 0;
    private static int checksFailed = 0;

    public static void main(String[] args) {
        play(Direction.Up, "top lever");
        play(Direction.Down, "bottom lever");

        System.out.println(checksRun + " checks run, " + checksFailed + " failed");
        if (checksFailed > 0) {
            System.exit(1);
        }
    }

    /**
     * Runs the supplied safety-lever scenario and checks its resulting fault.
     *
     * @param runaway direction of runaway travel
     * @param name display name for this cabin or component
     */
    private static void play(Direction runaway, String name) {
        MotionEngine engine = new MotionEngine();
        TripController trip = new TripController(engine);
        BusStandIn bus = new BusStandIn();
        BusCabinGateway gateway = new BusCabinGateway(engine, trip, bus.connect(), BusCodes.ELEVATOR_1);
        LeverStopHarness scenario = new LeverStopHarness(engine, bus.connect(), BusCodes.ELEVATOR_1, runaway, 20);

        int ticks = 0;
        while (scenario.isFinished() == false && ticks < CheckTime.runaway()) {
            scenario.update();
            gateway.update();
            trip.controlStep();
            engine.tick();
            ticks += 1;
        }

        check(scenario.isFinished(), name + ": the fault reached the bus before the tick limit");
        check(scenario.getFault() == BusCodes.FAULT, name + ": fault code " + scenario.getFault());
        boolean tripped = (runaway == Direction.Up)
                ? engine.isTopLimitTripped() : engine.isBottomLimitTripped();
        check(tripped, name + ": the matching lever is tripped");
        check(engine.isMoving() == false, name + ": the car is frozen");
    }

    /**
     * Asserts that the supplied condition is true and reports the message if it is false.
     *
     * @param condition condition that must be true for the check to pass
     * @param message description printed when the check fails
     */
    private static void check(boolean condition, String message) {
        checksRun++;
        if (!condition) {
            checksFailed++;
            System.out.println("FAIL: " + message);
        }
    }
}