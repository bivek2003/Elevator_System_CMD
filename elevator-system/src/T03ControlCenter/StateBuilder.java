package T03ControlCenter;

import Utilities.Message;
import java.util.ArrayList;

// Collects bus updates and builds the next dispatcher snapshot.
public class StateBuilder {
    private boolean Fire = false;
    private boolean fireTest;
    // Integration: Track fire release, service requests, and cabin confirmations per car.
    private final boolean[] fireLocked = new boolean[4];
    private final boolean[] serviceRequested = new boolean[4];
    private final boolean[] inService = new boolean[4];
    private final boolean[] Stopped = new boolean[] {true, true, true, true};
    private final int[] CabinLocation = new int[] {1, 1, 1, 1};
    private final int[] CabinDirection = new int[] {0, 0, 0, 0};   // Message.DIR_IDLE
    private final ArrayList<Integer> UpRequests = new ArrayList<Integer>();
    private final ArrayList<Integer> DownRequests = new ArrayList<Integer>();
    private final ArrayList<ArrayList<Integer>> CabinRequests = new ArrayList<ArrayList<Integer>>();

    public StateBuilder() {
        for (int i = 0; i < 4; i++) {
            CabinRequests.add(new ArrayList<>());
        }
    }

    // A hallway alarm takes priority over a test and keeps the per-car key requirement.
    public void setFire(boolean active, boolean test) {
        boolean testOnly = active && test && (!Fire || fireTest);
        if (active && !testOnly && (!Fire || fireTest)) {
            java.util.Arrays.fill(fireLocked, true);
        }
        if (Fire != active || fireTest != testOnly) dirty = true;
        Fire = active;
        fireTest = testOnly;
    }

    public Message fireReport() { return Message.fireReport(Fire, fireTest); }

    // Integration: A turned key clears only its own car's fire lock.
    public void setKey(int elevator, boolean key) {
        if (key && fireLocked[elevator]) { fireLocked[elevator] = false; dirty = true; }
    }

    public void setServiceRequested(int elevator, boolean requested) {
        if (serviceRequested[elevator] != requested) { serviceRequested[elevator] = requested; dirty = true; }
    }

    public void setInService(int elevator, boolean value) {
        if (inService[elevator] != value) { inService[elevator] = value; dirty = true; }
    }

    public void AddStopped(int elevator, boolean value) {
        if (Stopped[elevator] != value) { Stopped[elevator] = value; dirty = true; }
    }

    public void AddCabinLocation(int elevator, int value) {
        if (CabinLocation[elevator] != value) { CabinLocation[elevator] = value; dirty = true; }
    }

    public void AddCabinDirection(int elevator, int value) {
        if (CabinDirection[elevator] != value) { CabinDirection[elevator] = value; dirty = true; }
    }

    private boolean dirty = true;

    public void AddUpRequest(int floor)   { if (!UpRequests.contains(floor))   { UpRequests.add(floor);   dirty = true; } }

    public void AddDownRequest(int floor) { if (!DownRequests.contains(floor)) { DownRequests.add(floor); dirty = true; } }

    public void AddCabinRequest(int e, int floor) {
        if (!CabinRequests.get(e).contains(floor)) { CabinRequests.get(e).add(floor); dirty = true; }
    }

    public void RemoveHallRequest(int floor, int direction) {
        ArrayList<Integer> list = ((direction == Message.DIR_UP)) ? UpRequests : DownRequests;
        if (list.remove(Integer.valueOf(floor))) dirty = true;
    }
    public void RemoveCabinRequest(int e, int floor) {
        if (CabinRequests.get(e).remove(Integer.valueOf(floor))) dirty = true;
    }
    public boolean isDirty() { return dirty; }

    public State BuildNewState() {
        dirty = false;
        ArrayList<ArrayList<Integer>> cabinCopy = new ArrayList<>(CabinRequests.size());
        for (ArrayList<Integer> floors : CabinRequests) {
            cabinCopy.add(new ArrayList<>(floors));
        }
        // Integration: Only assign calls after the car's fire and service holds are clear.
        boolean[] available = new boolean[4];
        for (int i = 0; i < available.length; i++) {
            available[i] = !Fire && !fireLocked[i] && !serviceRequested[i] && inService[i];
        }
        return new State(Fire, available, Stopped.clone(), CabinLocation.clone(), CabinDirection.clone(),
                new ArrayList<>(UpRequests), new ArrayList<>(DownRequests), cabinCopy);
    }
}
