package T01DoorAssembly;

/**
 * Team 01's side of the T03 Software Bus message format. This file contains no
 * networking: the door only builds and reads 8-byte messages, and whatever
 * connects the door to the bus (the "transport") carries them.
 *
 * Every message is 8 bytes: [topic][subtopic][6-byte big-endian body].
 * The bus knows nothing about doors; the subtopic is the elevator number
 * (1..255, 0 = all elevators).
 *
 * Door topics (DOOR_STATE is the agreed T03 topic; the others are Team 01's own
 * numbers and still need to be added to the shared T03 topic table):
 *   7  DOOR_STATE        DoorManager -> bus   body 0 closed, 1 opening, 2 open, 3 closing
 *   8  DOOR_COMMAND      bus -> DoorManager   body 1 = open, 0 = close
 *   9  DOOR_OBSTRUCTION  DoorManager -> bus   body 1 = blocked, 0 = clear
 */
import Utilities.Message;

// Defines the link the door manager uses to publish bus messages.
public final class DoorBus {

    private DoorBus() {}

    // Sends a door message through the connection supplied by the app.
    @FunctionalInterface
    public interface Link {
        void send(Message message);
    }
}
