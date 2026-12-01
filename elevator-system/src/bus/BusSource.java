package bus;

import SoftwareBus.MessageBus;
import SoftwareBus.RouterLink;
import SoftwareBus.SoftwareBusServer;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides where every connection to the bus comes from, so Main does not have to know.
 * With no option it is our in-process BusStandIn. With --bus=host:port (for example --bus=localhost:6100), or
 * two plain arguments "host port" like Team03's README, every connection is a SocketBusDispatcher to Team03's
 * real Software Bus. Each car and each harness calls open() once,
 * because the real bus does not give a connection its own messages back.
 */
public class BusSource implements AutoCloseable {

    private static final String OPTION = "--bus=";
    private static final String ROUTER_OPTION = "--router=";
    private static final String LOCAL_PORT_OPTION = "--local-port=";
    private static final int DEFAULT_LOCAL_PORT = 6000;     //Team03's README: "your program's bus" is on 6000

    private final String host;                  //null means the stand-in
    private final int port;
    private final BusStandIn standIn;           //null means the real bus
    private final List<SocketBusDispatcher> opened = new ArrayList<>();
    private String routerText = null;           //set when our own bus is linked to the Virtual Router
    private volatile IOException localBusFailure = null;    //why our own bus could not start, if it could not
    private int connectAttempts = 50;           //Team03's README suggests about 50 (5 seconds)

    /** The in-process stand-in bus. */
    public BusSource() {
        this.host = null;
        this.port = 0;
        this.standIn = new BusStandIn();
    }

    /** Team03's real bus at host:port.
     *
     * @param host software-bus host name or IP address
     * @param port software-bus TCP port number
     * @throws IllegalArgumentException if an argument or state violates the method’s requirements
     */
    public BusSource(String host, int port) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("bus host must not be empty");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("bus port must be 1 to 65535: " + port);
        }
        this.host = host;
        this.port = port;
        this.standIn = null;
    }

    /**
     * Reads the command-line arguments. Two forms connect to the real bus: --bus=host:port, or Team03's own
     * convention of two plain arguments, host then port (192.168.8.10 6000). No bus arguments means the stand-in.
     *
     * @param arguments command-line arguments
     * @return the configured bus source
     * @throws IllegalArgumentException if an argument or state violates the method’s requirements
     */
    public static BusSource fromArguments(List<String> arguments) {
        String router = null;
        int localPort = DEFAULT_LOCAL_PORT;
        boolean hasBus = false;
        for (String argument : arguments) {
            if (argument.startsWith(ROUTER_OPTION)) {
                router = argument;
            } else if (argument.startsWith(LOCAL_PORT_OPTION)) {
                localPort = parsePort(argument.substring(LOCAL_PORT_OPTION.length()), argument);
            } else if (argument.startsWith(OPTION)) {
                hasBus = true;
            }
        }
        if (router != null) {
            if (hasBus) {
                throw new IllegalArgumentException("use --bus=host:port or --router=host:port, not both");
            }
            String value = router.substring(ROUTER_OPTION.length());
            int colon = value.lastIndexOf(':');
            if (colon < 1 || colon == value.length() - 1) {
                throw new IllegalArgumentException("expected --router=host:port, got " + router);
            }
            return withRouter(localPort, value.substring(0, colon), parsePort(value.substring(colon + 1), router));
        }
        for (String argument : arguments) {
            if (argument.startsWith(OPTION)) {
                String value = argument.substring(OPTION.length());
                int colon = value.lastIndexOf(':');
                if (colon < 1 || colon == value.length() - 1) {
                    throw new IllegalArgumentException("expected --bus=host:port, got " + argument);
                }
                return realBus(value.substring(0, colon), value.substring(colon + 1), argument);
            }
        }
        if (arguments.size() == 2 && !arguments.get(0).startsWith("--") && !arguments.get(1).startsWith("--")) {
            return realBus(arguments.get(0), arguments.get(1), arguments.get(0) + " " + arguments.get(1));
        }
        // Integration: Start a local bus on a different port when requested.
        if (arguments.size() == 1 && arguments.get(0).startsWith(LOCAL_PORT_OPTION)) {
            return startLocalBus(localPort, null, 0);
        }
        return new BusSource();
    }

    /**
     * Reads a TCP port number.
     *
     * @param text the port as text
     * @param whole original argument text used in an error message
     * @return the port number
     * @throws IllegalArgumentException if the text is not a port number from 1 to 65535
     */
    private static int parsePort(String text, String whole) {
        try {
            int port = Integer.parseInt(text);
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("the port must be 1 to 65535: " + whole);
            }
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("the port must be a number: " + whole);
        }
    }

    /**
     * Starts our own Software Bus inside this program, linked to the Virtual Router, and returns a source
     * whose connections go to that bus. This is how the final integration runs: every team has its own bus, and
     * the router passes messages between them. The bus has no stop method, so it runs until the program exits.
     *
     * @param localPort port that our own bus listens on
     * @param routerHost host name or IP address of the Virtual Router
     * @param routerPort TCP port of the Virtual Router (5555 unless it was started with another)
     * @return a source connected to our own bus
     */
    public static BusSource withRouter(int localPort, String routerHost, int routerPort) {
        return startLocalBus(localPort, routerHost, routerPort);
    }

    private static BusSource startLocalBus(int localPort, String routerHost, int routerPort) {
        BusSource source = new BusSource("localhost", localPort);
        // Integration: Claim the port before clients connect. Standalone local runs only accept this Mac.
        ServerSocket listener;
        try {
            InetAddress address = routerHost == null ? InetAddress.getLoopbackAddress() : null;
            listener = new ServerSocket(localPort, 50, address);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start the Software Bus on port " + localPort + ": " + e.getMessage(), e);
        }
        MessageBus localBus = new MessageBus();
        if (routerHost != null) {
            source.routerText = routerHost + ":" + routerPort;
            Thread link = new Thread(new RouterLink(localBus, routerHost, routerPort), "router-link");
            link.setDaemon(true);
            link.start();
        }
        Thread server = new Thread(() -> {
            try {
                new SoftwareBusServer(localPort, localBus).serve(listener);
            } catch (IOException e) {
                source.localBusFailure = e;
                System.err.println("Our Software Bus on port " + localPort + " stopped: " + e);
            }
        }, "software-bus");
        server.setDaemon(true);
        server.start();
        return source;
    }

    // Integration: Start a single Software Bus for the combined demo.
    public static BusSource local() {
        return startLocalBus(DEFAULT_LOCAL_PORT, null, 0);
    }

    // Integration: Expose the shared bus address to Team 5's socket client.
    public String host() { return host; }

    public int port() { return port; }

    /**
     * Builds a source that connects to the real software bus.
     *
     * @param host software-bus host name or IP address
     * @param port software-bus TCP port number
     * @param whole original argument text used in an error message
     * @return the configured bus source
     * @throws IllegalArgumentException if an argument or state violates the method’s requirements
     */
    private static BusSource realBus(String host, String port, String whole) {
        try {
            return new BusSource(host, Integer.parseInt(port));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("the bus port must be a number: " + whole);
        }
    }

    /** Fewer retries make a missing bus fail faster (the checks use this).
     *
     * @param attempts maximum number of connection attempts
     * @return the configured bus source
     */
    public BusSource retries(int attempts) {
        this.connectAttempts = attempts;
        return this;
    }

    /**
     * Reports whether this source uses the real socket-based software bus.
     *
     * @return whether the requested condition is true
     */
    public boolean isRealBus() {
        return standIn == null;
    }

    /**
     * Returns a readable description of the supplied value.
     *
     * @return the resulting text
     */
    public String describe() {
        if (routerText != null) {
            return "our own Software Bus on port " + port + ", linked to the Virtual Router at " + routerText;
        }
        return isRealBus() ? "Team03's Software Bus at " + host + ":" + port : "in-process stand-in";
    }

    /** A new connection. For the real bus this connects and registers, and throws if the bus cannot be reached.
     *
     * @return the connected message dispatcher
     * @throws IOException if the operation cannot be completed
     */
    public synchronized BusMessageDispatcher open() throws IOException {
        if (standIn != null) {
            return standIn.connect();
        }
        if (localBusFailure != null) {
            throw new IOException("Our own Software Bus could not start on port " + port
                    + " (is another program using it?)", localBusFailure);
        }
        try {
            SocketBusDispatcher connection = SocketBusDispatcher.connect(host, port, connectAttempts);
            connection.register();
            opened.add(connection);
            return connection;
        } catch (ConnectException e) {
            throw new IOException("Could not connect to the Software Bus at " + host + ":" + port
                    + " (is it running?)", e);
        }
    }

    /** Closes every real-bus connection that was opened. The stand-in has nothing to close. */
    @Override
    public synchronized void close() {
        for (SocketBusDispatcher connection : opened) {
            connection.close();
        }
        opened.clear();
    }
}
