package integration;

/**
 * What the integrated window needs from one car's door: how far open it is, its two warnings,
 * and the two switches the demo operator can flip. Read and set from the JavaFX thread.
 *
 * TODO(door-in-cabinview): this interface lives here for now so the Integration package needs no
 *   change in Team 4's code. If T04ElevatorMotion/src/gui gets its own DoorView (so Team 4's tower
 *   window can draw doors too), switch to that one and delete this file.
 */
public interface DoorView {
    /** 0 = closed, 1 = fully open. */
    double position();
    boolean blocked();
    boolean overweight();
    void setBlocked(boolean blocked);
    void setOverweight(boolean overweight);
}
