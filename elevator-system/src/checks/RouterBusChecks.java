package checks;

import SoftwareBus.MessageBus;
import SoftwareBus.RouterLink;
import SoftwareBus.SoftwareBusServer;
import Utilities.Message;
import VirtualRouter.Server;
import bus.BusCodes;
import bus.BusMessageDispatcher;
import bus.BusSource;
import bus.SocketBusDispatcher;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Checks the final-integration setup: our own bus (started by BusSource.withRouter) linked through Team03's
 * Virtual Router to another team's bus. Uses ports 6102 (router), 6103 (our bus) and 6104 (the other team's bus).
 */
public class RouterBusChecks {

    private static final int ROUTER_PORT = 6102;
    private static final int OUR_PORT = 6103;
    private static final int OTHER_PORT = 6104;

    private static int checksRun = 0;
    private static int checksFailed = 0;

    public static void main(String[] args) throws Exception {
        startRouter();
        BusSource ours = BusSource.fromArguments(List.of("--router=localhost:" + ROUTER_PORT, "--local-port=" + OUR_PORT));
        check(ours.isRealBus() && ours.describe().contains("Virtual Router"), "--router describes our own bus linked to the router");
        startOtherTeamsBus();

        BusMessageDispatcher car = ours.open();                         //a cabin on our bus
        car.subscribe(BusCodes.GOTO, BusCodes.ELEVATOR_1);
        BusMessageDispatcher controlCenter = SocketBusDispatcher.connect("localhost", OTHER_PORT, 50);   //Team03's control center
        controlCenter.register();
        controlCenter.subscribe(BusCodes.CABIN_STATUS, BusCodes.ELEVATOR_1);
        waitForLinks();

        //Another team's message reaches our cabin through the router
        controlCenter.publish(Message.gotoFloor(BusCodes.ELEVATOR_1, 7));
        Optional<Message> call = waitFor(car, BusCodes.GOTO, BusCodes.ELEVATOR_1);
        check(call.isPresent() && call.get().payload(1) == 7, "a GOTO from the other bus reaches our cabin");

        //Our message reaches the other team's bus
        car.publish(Message.ofPayload(BusCodes.CABIN_STATUS, BusCodes.ELEVATOR_1, 1, 7, BusCodes.DIR_IDLE));
        Optional<Message> status = waitFor(controlCenter, BusCodes.CABIN_STATUS, BusCodes.ELEVATOR_1);
        check(status.isPresent() && status.get().payload(2) == 7, "our CABIN_STATUS reaches the other bus");

        //Messages nobody subscribed to on our bus are not queued for our cabin
        controlCenter.publish(Message.gotoFloor(BusCodes.ELEVATOR_2, 3));
        sleep(500);
        check(car.get(BusCodes.GOTO, BusCodes.ELEVATOR_1).isEmpty(), "a GOTO for another elevator does not reach elevator 1");

        System.out.println(checksRun + " checks run, " + checksFailed + " failed");
        System.exit(checksFailed > 0 ? 1 : 0);      //exit explicitly, the bus and router threads are still running
    }

    /** Starts Team03's Virtual Router on its own thread. */
    private static void startRouter() {
        Thread thread = new Thread(() -> {
            try {
                new Server(ROUTER_PORT).start();
            } catch (IOException e) {
                System.err.println("router stopped: " + e);
            }
        }, "router");
        thread.setDaemon(true);
        thread.start();
    }

    /** Starts a second bus, as another team's program would, linked to the same router. */
    private static void startOtherTeamsBus() {
        MessageBus other = new MessageBus();
        Thread link = new Thread(new RouterLink(other, "localhost", ROUTER_PORT), "other-link");
        link.setDaemon(true);
        link.start();
        Thread server = new Thread(() -> {
            try {
                new SoftwareBusServer(OTHER_PORT, other).start();
            } catch (IOException e) {
                System.err.println("other bus stopped: " + e);
            }
        }, "other-bus");
        server.setDaemon(true);
        server.start();
    }

    /** The links retry every two seconds, so give both buses time to connect to the router. */
    private static void waitForLinks() {
        sleep(2500);
    }

    /**
     * Waits up to three seconds for a message to arrive.
     *
     * @param connection where to look
     * @param topic topic number
     * @param subtopic subtopic number
     * @return the message, or empty if none arrived
     */
    private static Optional<Message> waitFor(BusMessageDispatcher connection, int topic, int subtopic) {
        for (int i = 0; i < 30; i++) {
            Optional<Message> message = connection.get(topic, subtopic);
            if (message.isPresent()) {
                return message;
            }
            sleep(100);
        }
        return Optional.empty();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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
