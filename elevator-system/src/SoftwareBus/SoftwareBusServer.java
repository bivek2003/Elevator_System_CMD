package SoftwareBus;

import Utilities.Message;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

// Listens for devices and starts a bus client handler for each one.
public class SoftwareBusServer {

    private final int listenPort;
    private final MessageBus bus;

    public SoftwareBusServer(int listenPort, MessageBus bus) {
        this.listenPort = listenPort;
        this.bus = bus;
    }

    public void start() throws IOException {
        serve(new ServerSocket(listenPort));
    }

    // Integration: Use the listening socket the combined app binds during startup.
    public void serve(ServerSocket listener) throws IOException {
        try (ServerSocket serverSocket = listener) {
            System.out.println("Server listening on port " + listenPort);

            // Listen loop
            while (true) {
                Socket socket = serverSocket.accept();

                System.out.println("Client connected: " + socket.getRemoteSocketAddress());

                // Create a new client and attach them to the internal bus
                SoftwareBusClient client = new SoftwareBusClient(socket, bus);

                // Launch a new thread for the client
                Thread thread = new Thread(client);
                thread.start();
            }
        }
    }
}
