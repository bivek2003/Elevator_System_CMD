package T03ControlCenter;

// Defines the commands the dispatcher sends to cars and passenger panels.
public sealed interface ReturnMessages {
    // Moves a car to a floor with its doors closed.
    record GOTO(int ElevatorNum, int FloorNum) implements ReturnMessages {}

    // Moves a car to a floor and opens its doors there.
    record ServiceFloor(int ElevatorNum, int FloorNum) implements ReturnMessages {}

    // Clears a hall call for one floor and direction.
    record ClearRequest(int FloorNum, int Direction) implements ReturnMessages {}

    // Clears a floor button inside one car.
    record ClearButtons(int ElevatorNum, int ButtonNum) implements ReturnMessages {}
}
