package integration;

import T02ButtonPanels.java.Panel.FloorPanel.FloorPanel;
import api.CabinSnapshot;
import api.Direction;
import gui.CabinView;
import gui.ShaftView;
import sim.MotionEngine;
import javafx.animation.AnimationTimer;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The one demo window. It only places each team's own JavaFX widgets; every widget still
 * gets its data the way it always did (the shafts from Team 4's cars, the panels and the
 * Command Center from the bus).
 *
 * <pre>
 *  +----------+-------------+-------------+-------------+-------------+
 *  | Hallway  | Elevator 1  | Elevator 2  | Elevator 3  | Elevator 4  |   Team 4 shaft (follows the cab,
 *  | floor    |  shaft      |  shaft      |  shaft      |  shaft      |   doors open and close)
 *  | picker + |             |             |             |             |
 *  | Team 2   |  car panel  |  car panel  |  car panel  |  car panel  |   Team 2 panel inside the cab
 *  | hall     |             |             |             |             |
 *  | panel    |             |             |             |             |
 *  +----------+-------------+-------------+-------------+-------------+
 *  |                    Team 5 Command Center                          |
 *  +-------------------------------------------------------------------+
 * </pre>
 * The whole layout is scaled to fit the window, so it works on any screen size.
 *
 * TODO(shaftview-doors): Team 4's ShaftView does not move the door leaves drawn in Shaft.fxml, so
 *   this window finds them by their fx:id ("doorLeft", "doorRight", "doorOpening") and moves them
 *   itself (see updateDoor). If ShaftView gets its own door animation, delete updateDoor.
 */
public final class IntegratedDisplay {

    private static final double COLUMN_WIDTH = 270;
    private static final double SHAFT_VIEW_HEIGHT = 330;
    private static final double SHAFT_SCALE = 0.62;      // Team 4 draws 20 px per foot; this shows about 2 floors
    private static final double CAR_PANEL_SCALE = 0.72;
    private static final double HALL_PANEL_SCALE = 0.8;
    private static final double COMMAND_CENTER_SCALE = 0.72;

    private final ElevatorSystem elevators;
    private final PassengerPanels panels;
    private final Parent commandCenter;

    private final List<ShaftView> shafts = new ArrayList<>();
    private final List<DoorLeaves> doorLeaves = new ArrayList<>();
    private final List<Label> carHeaders = new ArrayList<>();
    private final Label[] floorCalls = new Label[PassengerPanels.FLOORS + 1];
    private final Button[] floorButtons = new Button[PassengerPanels.FLOORS + 1];
    private final StackPane hallPanelHolder = new StackPane();
    private final Node[] hallPanels = new Node[PassengerPanels.FLOORS + 1];   // each floor's panel, scaled once
    private int shownFloor = 1;

    public IntegratedDisplay(ElevatorSystem elevators, PassengerPanels panels, Parent commandCenter) {
        this.elevators = elevators;
        this.panels = panels;
        this.commandCenter = commandCenter;
    }

    /** Builds the window on the given stage and starts redrawing it. Call on the JavaFX thread. */
    public void show(Stage stage) throws IOException {
        HBox cars = new HBox(10);
        List<CabinView> views = elevators.views();
        for (int i = 0; i < views.size(); i++) {
            cars.getChildren().add(carColumn(i + 1, views.get(i)));
        }

        HBox middle = new HBox(16, hallwayColumn(), cars);
        Node cc = scaled(commandCenter, COMMAND_CENTER_SCALE);
        HBox ccRow = new HBox(cc);
        ccRow.setAlignment(Pos.CENTER);

        BorderPane content = new BorderPane();
        content.setTop(header());
        content.setCenter(middle);
        content.setBottom(ccRow);
        BorderPane.setMargin(middle, new Insets(8, 0, 8, 0));
        content.setPadding(new Insets(12));
        content.setStyle("-fx-background-color: #ececec;");

        // Scale the whole layout to fit the window, keeping its proportions.
        Group fitted = new Group(content);
        StackPane root = new StackPane(fitted);
        root.setStyle("-fx-background-color: #ececec;");
        Scale fit = new Scale(1, 1, 0, 0);
        content.getTransforms().add(fit);
        Runnable refit = () -> {
            double w = content.getLayoutBounds().getWidth(), h = content.getLayoutBounds().getHeight();
            if (w <= 0 || h <= 0) return;
            double s = Math.min(root.getWidth() / w, root.getHeight() / h);
            fit.setX(s);
            fit.setY(s);
        };
        root.widthProperty().addListener((o, a, b) -> refit.run());
        root.heightProperty().addListener((o, a, b) -> refit.run());
        content.layoutBoundsProperty().addListener((o, a, b) -> refit.run());

        var screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(root, Math.min(1700, screen.getWidth()), Math.min(1050, screen.getHeight()));
        stage.setTitle("Elevator system — integrated demo");
        stage.setScene(scene);
        stage.show();
        showFloor(1);

        new AnimationTimer() {
            @Override public void handle(long now) { redraw(now); }
        }.start();
    }

    // ---- parts of the window ---------------------------------------------------------

    private Node header() {
        Label title = new Label("Elevator system — Teams 1–5 on the Software Bus");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        Label speedLabel = new Label("Simulation speed: 1.0x");
        Slider speed = new Slider(0.5, 8, 1);
        speed.setMajorTickUnit(0.5);
        speed.setMinorTickCount(0);
        speed.setSnapToTicks(true);
        speed.setPrefWidth(220);
        speed.valueProperty().addListener((o, a, v) -> {
            elevators.setTimeScale(v.doubleValue());
            speedLabel.setText(String.format("Simulation speed: %.1fx", v.doubleValue()));
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(12, title, gap, speedLabel, speed);
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    /** One car: header, Team 4's shaft following the cab, and Team 2's car panel. */
    private Node carColumn(int car, CabinView view) throws IOException {
        Label header = new Label("Elevator " + car);
        header.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        carHeaders.add(header);

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/Shaft.fxml"));
        loader.load();
        ShaftView shaft = loader.getController();
        shaft.show(view);
        shafts.add(shaft);
        doorLeaves.add(DoorLeaves.find(shaft.getRoot()));

        // The scale sits on the holder, so ShaftView.centerOn() keeps working in Team 4's own (unscaled) units.
        Group holder = new Group(shaft.getRoot());
        holder.getTransforms().add(new Scale(SHAFT_SCALE, SHAFT_SCALE, 0, 0));
        holder.setLayoutX((COLUMN_WIDTH - 300 * SHAFT_SCALE) / 2);
        Pane port = new Pane(holder);
        port.setPrefSize(COLUMN_WIDTH, SHAFT_VIEW_HEIGHT);
        port.setMinSize(COLUMN_WIDTH, SHAFT_VIEW_HEIGHT);
        port.setMaxSize(COLUMN_WIDTH, SHAFT_VIEW_HEIGHT);
        port.setClip(new Rectangle(COLUMN_WIDTH, SHAFT_VIEW_HEIGHT));
        port.setStyle("-fx-background-color: white; -fx-border-color: #9a9a9a;");

        Node carPanel = scaled(panels.carPanel(car).getGui(), CAR_PANEL_SCALE);
        // Integration: The door test switches are in the matching Command Center column.
        VBox column = new VBox(6, header, port, carPanel);
        column.setAlignment(Pos.TOP_CENTER);
        column.setPrefWidth(COLUMN_WIDTH);
        column.setMinWidth(COLUMN_WIDTH);
        return column;
    }

    /** The hallway: one row per floor (top floor first) showing its lit calls, and the chosen floor's panel. */
    private Node hallwayColumn() {
        Label title = new Label("Hallway");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        GridPane floors = new GridPane();
        floors.setHgap(6);
        floors.setVgap(3);
        for (int f = PassengerPanels.FLOORS; f >= 1; f--) {
            final int floor = f;
            Button pick = new Button("Floor " + f);
            pick.setPrefWidth(80);
            pick.setOnAction(e -> showFloor(floor));
            Label calls = new Label();
            calls.setMinWidth(90);
            floorButtons[f] = pick;
            floorCalls[f] = calls;
            floors.addRow(PassengerPanels.FLOORS - f, pick, calls);
        }
        Label hint = new Label("Pick a floor to use its hall panel:");
        VBox column = new VBox(6, title, floors, hint, hallPanelHolder);
        column.setPrefWidth(300);
        return column;
    }

    private void showFloor(int floor) {
        shownFloor = floor;
        if (hallPanels[floor] == null) {
            hallPanels[floor] = scaled(panels.floorPanel(floor).getGui(), HALL_PANEL_SCALE);
        }
        hallPanelHolder.getChildren().setAll(hallPanels[floor]);
        for (int f = 1; f <= PassengerPanels.FLOORS; f++) {
            floorButtons[f].setStyle(f == floor ? "-fx-font-weight: bold; -fx-base: #b9d7ff;" : "");
        }
    }

    // ---- every frame -----------------------------------------------------------------

    private void redraw(long now) {
        List<CabinView> views = elevators.views();
        for (int i = 0; i < shafts.size(); i++) {
            CabinSnapshot s = views.get(i).cabin().snapshot();
            shafts.get(i).render(s, now);
            shafts.get(i).centerOn(SHAFT_VIEW_HEIGHT / SHAFT_SCALE);

            int floor = (int) Math.round(s.position() / MotionEngine.FLOOR_HEIGHT) + 1;
            floor = Math.max(1, Math.min(MotionEngine.FLOORS, floor));
            String arrow = s.state() == api.MotionState.STOPPED ? ""
                    : s.direction() == Direction.Up ? "  ▲" : "  ▼";
            String fault = s.topLimitTripped() || s.bottomLimitTripped() ? "  EMERGENCY STOP" : "";
            carHeaders.get(i).setText("Elevator " + (i + 1) + "  ·  floor " + floor + arrow + fault);

            DoorView door = elevators.doors().get(i);
            doorLeaves.get(i).update(door);
        }
        for (int f = 1; f <= PassengerPanels.FLOORS; f++) {
            FloorPanel p = panels.floorPanel(f);
            // TODO(t2-two-calls): show Up and Down together once FloorPanel keeps both (isUpRequested/isDownRequested).
            var lit = p.getRequestedDirection();
            String text = (lit == T02ButtonPanels.java.Panel.Direction.UP ? "▲ " : lit == T02ButtonPanels.java.Panel.Direction.DOWN ? "▼ " : "")
                    + (p.alarmPressed() ? "ALARM" : "");
            floorCalls[f].setText(text);
            floorCalls[f].setStyle(p.alarmPressed() ? "-fx-text-fill: #c62828; -fx-font-weight: bold;"
                    : "-fx-text-fill: #2e7d32; -fx-font-weight: bold;");
        }
    }

    /**
     * The door leaves Team 4 drew on the cab in Shaft.fxml. They are moved here from the car's door.
     * TODO(shaftview-doors): delete once ShaftView animates its own doors.
     */
    private record DoorLeaves(Rectangle left, Rectangle right,
                              Rectangle opening, double leafWidth, double rightClosedX) {

        static DoorLeaves find(Node shaftRoot) {
            var left = (Rectangle) shaftRoot.lookup("#doorLeft");
            var right = (Rectangle) shaftRoot.lookup("#doorRight");
            var opening = (Rectangle) shaftRoot.lookup("#doorOpening");
            return new DoorLeaves(left, right, opening, left.getWidth(), right.getLayoutX());
        }

        void update(DoorView door) {
            double open = Math.max(0, Math.min(1, door.position()));
            double width = Math.max(0.5, leafWidth * (1 - open));
            left.setWidth(width);
            right.setWidth(width);
            right.setLayoutX(rightClosedX + leafWidth * open);
            opening.setFill(door.overweight() ? javafx.scene.paint.Color.web("#d1342a")
                    : door.blocked() ? javafx.scene.paint.Color.ORANGE : javafx.scene.paint.Color.web("#7c838a"));
        }
    }

    /** Wraps a widget so layouts see it at the given scale. */
    private static Node scaled(Node node, double scale) {
        node.getTransforms().add(new Scale(scale, scale, 0, 0));
        return new Group(node);
    }
}
