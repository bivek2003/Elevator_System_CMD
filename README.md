# Elevator System

This is our CS 460 elevator project. It combines all five teams' work and
simulates four elevators in a ten-floor building. Our team made the
Command Center, which shows each car's floor, doors, and warnings.

## How to run it

Install Java 25 or newer and Maven. Open Terminal in this repo and run

```bash
bash elevator-system/run.sh
```

The demo opens four windows. Close Command Center to stop the demo.

## What to try

- Pick a hallway floor and press Up or Down. Then pick a floor inside the car.
- Use Block door or Overload in the Command Center to see the car wait.
  Click the same switch again to clear it.
- Take a car out of service, then return it to service.
- Press Fire Test, then Fire Reset. A test resets without keys. For a hallway
  alarm, reset the alarm and use each car's key to release it.

[More run instructions and team repos](elevator-system/README.md)

The standalone Team 5 panel and its test simulators are in [command-center](command-center/).
