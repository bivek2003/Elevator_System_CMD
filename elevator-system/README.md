# CS 460 Elevator System

One JavaFX window runs the whole project locally. It shows the hallway panel,
four elevator cars with working doors and passenger controls, and Team 5's
Command Center. The programs exchange messages on a single Team 3 Software Bus. See the [Software Bus license](third-party/software-bus/LICENSE).

## Run on your Mac

Use Maven and JDK 25 or newer. From the repository root, run:

```bash
bash elevator-system/run.sh
```

The launcher compiles the project and opens the window. The first build may
download JavaFX through Maven. Close the window or press Control+C to stop
the local bus. If port 6000 is already in use, run `bash elevator-system/run.sh --local-port=16004`.

## Try it

1. Choose **Floor 2** in the Hallway and press **Up** on that floor's panel.
   A car should arrive and open its doors.
2. Press **3** inside that car. It should close its doors, travel to floor 3,
   and open its doors.
3. At a stop, click **Block door** or **Overload** in that car's Command Center
   column and request another floor. The warning lights up and the car waits
   until you click the same switch again to clear it.
4. Press **Take out of service**. The car returns to floor 1, opens its doors,
   and reports out of service. Press **Return to service** to restore it.
5. Press **Fire Test**. The hall alarm lights and sounds, and all cars recall
   to floor 1 and open their doors. Press **Fire Reset** to silence the alarm,
   then click the key icon in each passenger panel to release that car. A key
   keeps any out-of-service car parked.

Use the speed slider to shorten travel time during a demo.

## Team sources

- Team 1 door assembly: [CS460-Elevator-Door](https://github.com/chuongng25/CS460-Elevator-Door)
- Team 2 passenger panels: [Elevator-Passenger-Facing-Devices](https://github.com/catalinaep/Elevator-Passenger-Facing-Devices)
- Team 3 Software Bus and dispatcher: [CS460_T03_ElevatorProject](https://github.com/Wallyhoo/CS460_T03_ElevatorProject)
- Team 4 motion and combined layout: [ElevatorMotion integrationJD at d22fb52](https://github.com/nevdiaz/ElevatorMotion/tree/d22fb52eb7c44c722fed1bcefbf8ccddb4a25544)
- Team 5 Command Center: [Elevator_System_CMD at 6bc1386](https://github.com/bivek2003/Elevator_System_CMD/tree/6bc1386dae0c5667897d8d181cbf73eedae649bc)

The combined branch supplies Teams 1–4. This local project brings in the current
Team 5 panel and uses Team 3's separate service command and confirmation topics.
The cabin waits for closed doors before leaving and confirms out of service after
parking with its doors open. The local simulation includes obstruction and load
switches for testing.
