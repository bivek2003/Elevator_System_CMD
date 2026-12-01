package T01DoorAssembly;

import Utilities.Message;
import Utilities.Protocol;
import Utilities.Topics;

import java.io.*;
import java.net.Socket;

// Checks that the door publishes status over the Software Bus.
public class DoorBusTest {

    private static final int CAR = 1;

    public static void main(String[] args)
            throws Exception {

        try (Socket socket = new Socket("localhost", 5555)) {

            socket.setSoTimeout(3000);

            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            // Register
            Protocol.writeMessage(out, Message.of(Protocol.REGISTER, 0, 0));

            Message registration = Protocol.readMessage(in);

            if (registration == null || registration.topic() != Protocol.REGISTER || registration.subtopic() == 0) {
                throw new IOException("Registration failed");
            }

            // Subscribe to door status
            Protocol.writeMessage(out,
                    Message.of(
                            Protocol.SUBSCRIBE,
                            Topics.DOOR_STATUS,
                            CAR
                    ));

            // Wait for initial telemetry
            waitForStatus(in, out, 0);

            // Test opening
            System.out.println("Opening door...");

            Protocol.writeMessage(out, Message.doorCommand(CAR, true));

            waitForStatus(in, out, 1);

            System.out.println("Door fully open!");

            // Test closing
            System.out.println("Closing door...");

            Protocol.writeMessage(out, Message.doorCommand(CAR, false));

            waitForStatus(in, out, 2);

            System.out.println("Door fully closed!");
            System.out.println("TEST PASSED");
        }
    }

    private static void waitForStatus(
            InputStream in,
            OutputStream out,
            int expectedPayload
    ) throws Exception {

        long deadline = System.currentTimeMillis() + 20000;

        while (System.currentTimeMillis() < deadline) {

            Protocol.writeMessage(out,
                    Message.of(
                            Protocol.GET,
                            Topics.DOOR_STATUS,
                            CAR
                    ));

            Message msg = Protocol.readMessage(in);

            if (msg == null) throw new EOFException("Bus disconnected");

            if (msg.topic() == Topics.DOOR_STATUS && msg.subtopic() == CAR) {

                System.out.printf(
                        "Open=%d Closed=%d Blocked=%d Overweight=%d%n",
                        msg.payload(1),
                        msg.payload(2),
                        msg.payload(3),
                        msg.payload(4)
                );

                if (expectedPayload == 0 ||
                        msg.payload(expectedPayload) == 1) {
                    return;
                }
            }

            Thread.sleep(50);
        }

        throw new IOException(
                "Timed out waiting for door status"
        );
    }
}