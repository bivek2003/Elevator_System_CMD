
import T03ControlCenter.*;
import Utilities.Message;
import Utilities.Topics;
import api.Direction;
import api.ShaftSpec;
import assembly.CabinAssembly;
import assembly.CabinRunner;
import bus.BusCodes;
import bus.BusMessageDispatcher;
import bus.BusSource;
import commandcenter.CommandCenterView;
import gui.CabinView;
import harness.EveryTwoHarness;
import harness.LeverStopHarness;
import harness.NudgeHarness;
import harness.TopAndBottomHarness;
import integration.ElevatorSystem;
import integration.IntegratedDisplay;
import integration.PassengerPanels;
import javafx.application.Application;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import manager.FloorSequencer;
import manager.SimulationManager;
import sim.MotionEngine;
import commandcenter.Manager;
import commandcenter.SoftwareBusManager;
import java.util.ArrayList;
import java.util.List;

// Starts the full elevator demo and connects all five teams to the bus.
public class Main extends Application {

    private static final int[][] DEMO_ROUTES = {
            {2, 10, 4, 1},
            {5, 1, 8},
            {10, 3},
            {7, 2, 9}
    };

    // Selects the combined demo or one of Team 4's motion checks.
    private enum Mode {
        DEMO,
        ROUTE_HARNESS,
        TOP_BOTTOM_HARNESS,
        NUDGE_HARNESS,
        LEVER_TOP_HARNESS,
        LEVER_BOTTOM_HARNESS,
        EVERY_TWO_HARNESS,
        LIVE_BUS
    }

    private static final Mode MODE = Mode.LIVE_BUS;

    @Override
    public void start(Stage primaryStage) throws Exception {

        // Integration: Start one shared Software Bus by default when all teams run on this Mac.
        List<String> arguments = getParameters().getRaw();
        BusSource bus = arguments.isEmpty() ? BusSource.local() : BusSource.fromArguments(arguments);
        if (!bus.isRealBus()) {
            throw new IllegalArgumentException("Use --local-port=port, --bus=host:port, or --router=host:port.");
        }

        System.out.println("Bus: " + bus.describe());
        StateBuilder stateBuilder = new StateBuilder();
        LatestState latestState = new LatestState();
        OutgoingMessages outgoingMessages = new OutgoingMessages();

        ControlCenterManager scheduler =
                new ControlCenterManager(latestState, outgoingMessages);

        BusMessageDispatcher schedulerBus = bus.open();
        schedulerBus.subscribe(Topics.FIRE, Topics.ALL);

        for (int elevator = 1; elevator <= 4; elevator++) {
            schedulerBus.subscribe(Topics.KEY, elevator);
            schedulerBus.subscribe(Topics.CABIN_STATUS, elevator);
            schedulerBus.subscribe(Topics.CABIN_CALL, elevator);
            // Integration: Track both the operator request and the cabin's confirmed service state.
            schedulerBus.subscribe(Topics.SERVICE_STATUS, elevator);
            schedulerBus.subscribe(Topics.ELEVATOR_COMMAND, elevator);
        }

        schedulerBus.subscribe(Topics.UP_CALL, Topics.NONE);
        schedulerBus.subscribe(Topics.DOWN_CALL, Topics.NONE);

        Thread schedulerThread = new Thread(() -> {
            try {
                scheduler.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "control-center-scheduler");

        schedulerThread.setDaemon(true);
        schedulerThread.start();

        List<CabinAssembly> cars = new ArrayList<>();
        List<CabinView> views = new ArrayList<>();

        ShaftSpec spec = new ShaftSpec(
                MotionEngine.FLOORS,
                MotionEngine.FLOOR_HEIGHT,
                MotionEngine.LEVER_MARGIN,
                MotionEngine.CRUISE_SPEED,
                MotionEngine.ACCELERATION,
                MotionEngine.DECELERATION
        );

        for (int n = BusCodes.ELEVATOR_1;
             n <= BusCodes.ELEVATOR_4;
             n++) {

            CabinAssembly car = new CabinAssembly(n, bus.open());

            // Integration: Require Team 1's door reports before this car can depart.
            car.gateway().manageDoors();
            cars.add(car);

            views.add(new CabinView(
                    "Elevator " + n,
                    car.engine(),
                    car.trip()::getNudgingFloor,
                    spec
            ));
        }

        CabinAssembly car1 = cars.get(0);

        List<SimulationManager> managers = new ArrayList<>();

        for (CabinAssembly car : cars) {
            SimulationManager manager = new SimulationManager(
                    car.trip(),
                    car.engine()::tick
            );

            manager.setBeforeStep(car.gateway()::update);
            managers.add(manager);
        }

        PassengerPanels passengerPanels = new PassengerPanels();
        passengerPanels.connect(bus.open());

        ElevatorSystem elevators = new ElevatorSystem(
                views,
                managers,
                bus
        );

        elevators.startDoors();
        CommandCenterView commandCenterView = new CommandCenterView();
        // Integration: Connect Team 5's test switches to each car's simulated door and load.
        for (int i = 0; i < elevators.doors().size(); i++) {
   
                sb.setInService(index, message.get().flag(1));
                message = bus.get(Topics.SERVICE_STATUS, elevator);
            }

            message = bus.get(Topics.CABIN_CALL, elevator);
            while (message.isPresent()) {
                sb.AddCabinRequest(index, message.get().payload(1));
                message = bus.get(Topics.CABIN_CALL, elevator);
            }
        }

        message = bus.get(Topics.UP_CALL, Topics.NONE);
        while (message.isPresent()) {
            sb.AddUpRequest(message.get().payload(1));
            message = bus.get(Topics.UP_CALL, Topics.NONE);
        }

        message = bus.get(Topics.DOWN_CALL, Topics.NONE);
        while (message.isPresent()) {
            sb.AddDownRequest(message.get().payload(1));
            message = bus.get(Topics.DOWN_CALL, Topics.NONE);
        }
    }

    private static void sendControlCenterMessages(
            BusMessageDispatcher bus,
            OutgoingMessages outgoing,
            StateBuilder sb
    ) {
        ReturnMessages message;

        while ((message = outgoing.poll()) != null) {
            switch (message) {
                case ReturnMessages.GOTO g ->
                        bus.publish(Message.gotoFloor(
                                g.ElevatorNum() + 1, g.FloorNum()
                        ));

                case ReturnMessages.ServiceFloor s ->

                        bus.publish(Message.service(
                                s.ElevatorNum() + 1, s.FloorNum()
                        ));

                case ReturnMessages.ClearRequest c -> {
                    bus.publish(Message.clearRequest(
                            c.FloorNum(), c.Direction()
                    ));
                    sb.RemoveHallRequest(c.FloorNum(), c.Direction());
                }

                case ReturnMessages.ClearButtons b -> {
                    bus.publish(Message.clearButtons(
                            b.ElevatorNum() + 1, b.ButtonNum()
                    ));
                    sb.RemoveCabinRequest(
                            b.ElevatorNum(), b.ButtonNum()
                    );
                }
            }
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
