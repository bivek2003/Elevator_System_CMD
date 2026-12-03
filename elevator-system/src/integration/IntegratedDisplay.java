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
import javafx.geometry.Rectangle2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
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
 * Places the existing team views in separate windows for the same simulation.
 *
 * TODO(shaftview-doors): Team 4's ShaftView does not move the door leaves drawn in Shaft.fxml, so
 *   this window finds them by their fx:id ("doorLeft", "doorRight", "doorOpening") and moves them
 *   itself (see updateDoor). If ShaftView gets its own door animation, delete updateDoor.
 */
public final class IntegratedDisplay {

    private static final double COLUMN_WIDTH = 270;
    private static final double SHAFT_VIEW_HEIGHT = 330;
    private static final double SHAFT_SCALE = 0.62;      // Team 4 draws 20 px per foot; this shows about 2 floors

    private final ElevatorSystem elevators;
    private final PassengerPanels panels;
    private final Parent commandCenter;
    private final List<Stage> auxiliaryWindows = new ArrayList<>();
    private final AnimationTimer animation = new AnimationTimer() {
        @Override public void handle(long now) { redraw(now); }
    };

    private final List<ShaftView> shafts = new ArrayList<>();
    private final List<DoorLeaves> doorLeaves = new ArrayList<>();
    private final List<Label> carHeaders = new ArrayList<>();
    private final Label[] floorCalls = new Label[PassengerPanels.FLOORS + 1];
    private final Button[] floorButtons = new Button[PassengerPanels.FLOORS + 1];
    private final StackPane hallPanelHolder = new StackPane();

    public IntegratedDisplay(ElevatorSystem elevators, PassengerPanels panels, Parent commandCenter) {
        this.elevators = elevators;
        this.panels = panels;
        this.commandCenter = commandCenter;
    }

    /** Opens the four windows and starts redrawing the shafts and hall call lights. */
    public void show(Stage primaryStage) throws IOException {
        HBox cars = new HBox(10);
        HBox cabinButtons = new HBox(12);
        cabinButtons.setAlignment(Pos.CENTER);
        List<CabinView> views = elevators.views();
        for (int i = 0; i < views.size(); i++) {
            int car = i + 1;
            cars.getChildren().add(carColumn(car, views.get(i)));
            cabinButtons.getChildren().add(panels.carPanel(car).getGui());
        }
        VBox motion = new VBox(8, header(), cars);

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double left = screen.getMinX() + 8;
        double top = screen.getMinY() + 8;
        double width = screen.getWidth() - 24;
        double height = screen.getHeight() - 24;
        double wide = width * 0.61;
        double upper = height * 0.5;
        double right = left + wide + 8;
        double lower = top + upper + 8;

        openWindow("Elevators and Doors", fit(motion), left, top, wide, upper);
        openWindow("Cabin Buttons", fit(cabinButtons), right, top, width - wide, upper);
        Region hallway = hallway();
        showFloor(1);
        openWindow("Hallway Floor Panel", fit(hallway), right, lower, width - wide, height - upper);

        Menu windows = new Menu("Windows");
        for (Stage window : auxiliaryWindows) {
            MenuItem item = new MenuItem(window.getTitle());
            item.setOnAction(event -> {
                window.setIconified(false);
                window.show();
                window.toFront();
            });
            windows.getItems().add(item);
        }
        BorderPane controls = new BorderPane(fit(commandCenter));
        controls.setTop(new MenuBar(windows));
        showStage(primaryStage, "Command Center", controls, left, lower, wide, height - upper);
        animation.start();
    }

    private void openWindow(String title, Parent root, double x, double y, double width, double height) {
        Stage window = new Stage();
        auxiliaryWindows.add(window);
        showStage(window, title, root, x, y, width, height);
    }

    private static void showStage(Stage stage, String title, Parent root,
                                  double x, double y, double width, double height) {
        stage.setTitle(title);
        stage.setScene(new Scene(root));
        stage.setX(x);
        stage.setY(y);
        stage.setWidth(width);
        stage.setHeight(height);
        stage.show();
    }

    /** Fit the original panel inside its window without changing the panel itself. */
    private static StackPane fit(Parent content) {
        Group fitted = new Group(content);
        StackPane root = new StackPane(fitted);
        root.setStyle("-fx-background-color: #ececec;");
        root.setPadding(new Insets(8));
        root.setMinSize(0, 0);
        Scale scale = new Scale(1, 1, 0, 0);
        content.getTransforms().add(scale);
        Runnable refit = () -> {
            double w = content.getLayoutBounds().getWidth(), h = content.getLayoutBounds().getHeight();
            double availableWidth = root.getWidth() - 16, availableHeight = root.getHeight() - 16;
            if (w <= 0 || h <= 0 || availableWidth <= 0 || availableHeight <= 0) return;
            double s = Math.min(1, Math.min(availableWidth / w, availableHeight / h));
            scale.setX(s);
            scale.setY(s);
        };
        root.widthProperty().addListener((o, a, b) -> refit.run());
        root.heightProperty().addListener((o, a, b) -> refit.run());
        content.layoutBoundsProperty().addListener((o, a, b) -> refit.run());
        return root;
    }

    /** Closing the Command Center ends the demo and closes its other windows. */
    public void close() {
        animation.stop();
        auxiliaryWindows.forEach(Stage::close);
    }

    // ---- parts of the window ---------------------------------------------------------

    private Node header() {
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
        HBox bar = new HBox(12, gap, speedLabel, speed);
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    /** One car's existing shaft, with the current floor above it. */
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

        VBox column = new VBox(6, header, port);
        column.setAlignment(Pos.TOP_CENTER);
        column.setPrefWidth(COLUMN_WIDTH);
        column.setMinWidth(COLUMN_WIDTH);
        return column;
    }

    /** The hallway: one row per floor (top floor first) showing its lit calls, and the chosen floor's panel. */
    private Region hallway() {
        Label title = new Label("Select a hallway floor");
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
            calls.setMinWidth(62);
            floorButtons[f] = pick;
            floorCalls[f] = calls;
            floors.addRow(PassengerPanels.FLOORS - f, pick, calls);
        }
        VBox picker = new VBox(6, title, floors);
        HBox hallway = new HBox(12, picker, hallPanelHolder);
        hallway.setAlignment(Pos.CENTER_LEFT);
        return hallway;
    }

    private void showFloor(int floor) {
        hallPanelHolder.getChildren().setAll(panels.floorPanel(floor).getGui());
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
}
