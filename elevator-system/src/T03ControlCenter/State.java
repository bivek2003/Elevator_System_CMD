package T03ControlCenter;

import java.util.ArrayList;

// Holds one snapshot of fire state, cars, and passenger requests.
public record State(
    boolean Fire,
    boolean[] Available,
    boolean[] Stopped,
    int[] CabinLocation,
    int[] CabinDirection,
    ArrayList<Integer> UpRequests,
    ArrayList<Integer> DownRequests,
    ArrayList<ArrayList<Integer>> CabinRequests
) {

    private static ArrayList<ArrayList<Integer>> emptyCabinRequests(int n) {
        ArrayList<ArrayList<Integer>> list = new ArrayList<>();
        for (int i = 0; i < n; i++) list.add(new ArrayList<>());
        return list;
    }

    private static final State INITIAL = new State(
        false,
            new boolean[] {false, false, false, false},
            new boolean[] {true, true, true, true},
            new int[] {1, 1, 1, 1},
            new int[] {0, 0, 0, 0},   // Message.DIR_IDLE
            new ArrayList<Integer>(),
            new ArrayList<Integer>(),
            emptyCabinRequests(4)
    );

    public static State initial() {
        return INITIAL;
    }
}
