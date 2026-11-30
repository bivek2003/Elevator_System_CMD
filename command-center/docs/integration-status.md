# Command Center integration status

30 November 2026

Team 5 monitors four elevators serving ten floors. The panel and isolated
Test1/Test2 harnesses use unchanged Team 3 sources from
`44402531af830541001fc74b478beeeb62c95def`. REGISTER replies, wildcard polling,
client reconnect, and router reconnect remain supported.

## Agreed responsibilities and messages

| Component | Responsibility |
| --- | --- |
| Control Center | Assign elevators and order stops |
| Cabin group | Motion, door sequencing, fire recall, and service confirmation |
| Door group | Door movement, limit/obstruction sensors, and DOOR_STATUS including overweight |
| Passenger group | Hall/cabin calls, fire input, and passenger keys |
| Team 5 Command Center | Display reported state and send fire/service requests |

| Message | Team 5 behavior |
| --- | --- |
| FIRE, topic 1 | Send 1 for Fire Test and 0 for Fire Reset; display incoming 1 as Active because alarm and test share the flag |
| ELEVATOR_COMMAND, topic 2 | Send the requested service state and read cabin confirmations on the same topic |
| CABIN_STATUS, topic 3 | Display floor 1-10 and direction; reject invalid values |
| DOOR_STATUS, topic 7 | Display open/closed/transition, obstruction, and overweight |
| KEY, topic 14 | Passenger input; the harness consumes it for its owned cars, and the operator panel does not publish it |

The pinned main-branch catalog has no SERVICE_STATUS topic. The agreed service
feedback uses ELEVATOR_COMMAND. Its frame has no sender role, so another
operator's command can look like cabin confirmation. The cabin controller must
be the confirmed-state authority during the real integration run.

## Panel and harness behavior

The panel starts with unknown values. Cabin, door/warning, service, and global
fire status each become stale after five seconds without valid telemetry, or
immediately after a lost client connection. The harnesses publish their current
status once per second; only Test1 publishes global fire status. The real door
publisher is expected to publish every 500 ms.

Service requests stay pending until matching reported state arrives. A request
can be retried after 15 seconds or after stale status recovers; retry preserves
the requested state. Out-of-service confirmation follows arrival at floor 1
with the doors open. A passenger key does not override an out-of-service state.

Fire Reset clears the global signal when reported, but the harness cars remain
recalled at floor 1 with doors open. Each car needs its own KEY = 1 to release
that hold. A removed key, an invalid key, or another car's key does not release
it. The panel's Active label covers both an alarm and a test; it does not guess
which caused FIRE = 1.

![Command Center sample](command-center.png)

![Stale source sample](command-center-stale.png)

## Verification

Passed on 30 November 2026:

- Compilation and upstream source/license checksums.
- Local protocol checks, floors 6 and 10, invalid floor 11, door/warning updates,
  unknown/stale state, and service commands/confirmations.
- Fire reset without key release, false/invalid/unrelated keys, correct-key
  release, and key input while out of service.
- Test1/Test2 ownership, client reconnect, late router startup, router restart,
  cross-bus key delivery, and independent harness shutdown/restart.
- JavaFX controls, pending confirmation and retry, the Active fire label,
  stale alarm retention, and the floor 10 display. The screenshots above are
  illustrative states captured by that check.

The upstream bus still prints exceptions when test clients disconnect. Those
sources were not changed. The updated requirements are in
[CCR version 1.1](Team05_CCR.docx).

## Final run and remaining work

For real integration, start the agreed router, buses, Control Center, cabin/door
controllers, and passenger panels. Start only Team 5's `commandcenter.Main` from
this repository. Give it `[routerHost routerPort [localBusPort]]`, or
`--connect busHost busPort` for an existing bus. Applications connect to a bus,
not directly to the router. Do not run Test1/Test2 alongside the real controllers;
their simulated status would compete with actual telemetry.

- The cabin group still needs to close doors and wait for fully closed before
  travel, open after arrival, implement out-of-service recall/confirmation, and
  hold doors during fire recall until key release.
- The door group still needs an actual overweight source; the reviewed door
  simulation always reports that flag as false.
- Confirm the final component revisions, live status publishers, machine IPs,
  ports, and any global fire publisher. Test the scenarios across the actual
  controllers and machines and record the results here.

The branch completes the agreed Team 5 changes. It does not claim a complete
combined elevator system. Commands published while the router is disconnected
are not retained by the upstream link; reissue an unconfirmed request after
communication and fresh status return.
