package commandcenter;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polygon;
import javafx.util.Duration;

/**
 * JavaFX Command Center screen: one grid with the fire controls in the top row and one column per
 * elevator below it. Colours live in command-center.css; this class only gives each box and button
 * a {@link Tone}. The API methods are thread-safe.
 */
public class CommandCenterView implements CommandCenterApi {

    /**
     * What a box or button means, which sets its colour. OK is green: moving, or the button that
     * restores normal. CAUTION is amber: a warning, or a command still in progress. ALARM is red.
     * MUTED dims an out-of-service elevator. PLAIN has no colour.
     */
    private enum Tone {
        PLAIN, OK, CAUTION, ALARM, MUTED;

        final PseudoClass pseudoClass = PseudoClass.getPseudoClass(name().toLowerCase(Locale.ROOT));
    }

    /** Set on the arrow of the current direction, and on an obstruction or overload box while active. */
    private static final PseudoClass ON = PseudoClass.getPseudoClass("on");

    private static final double COLUMN_WIDTH = 180;

    /** One elevator: its last reported state and the widgets in its column. */
    private static final class Elevator {
        final int id;
        ServiceStatus service = ServiceStatus.IN_SERVICE;
        int floor;                                   // 0 until the manager reports one
        Direction direction = Direction.NONE;
        DoorStatus door = DoorStatus.CLOSED;
        boolean obstruction, overload;
        boolean cabinFresh, doorFresh, serviceFresh;
        boolean cabinKnown, doorKnown, serviceKnown;
        boolean pending;                             // service command sent, new status not reported yet
        boolean retryAllowed;
        ServiceStatus pendingTarget;
        final PauseTransition retryDelay = new PauseTransition(Duration.seconds(15));
        final AtomicBoolean takeOutOfService = new AtomicBoolean();
        final AtomicBoolean returnToService = new AtomicBoolean();

        final Label title;
        final Button serviceButton = button("");
        final Polygon upArrow = arrow(true), downArrow = arrow(false);
        final Label floorDisplay = label("", "floor-display");
        final Label directionBox = box(""), spacerBox = box(""), doorBox = box(""),
                obstructionBox = lampBox("Obstruction"), overloadBox = lampBox("Overload");

        Elevator(int id) {
            this.id = id;
            title = label("Elevator " + id, "elevator-title");
            retryDelay.setOnFinished(ev -> {
                if (pending) { retryAllowed = true; render(this); }
            });
        }

        /** The column from top to bottom. */
        Node[] column() {
            return new Node[] {title, serviceButton, upArrow, floorDisplay, downArrow,
                    directionBox, spacerBox, doorBox, obstructionBox, overloadBox};
        }
    }

    private final GridPane root = new GridPane();
    private final Button fireReset = button("Fire Reset"), fireTest = button("Fire Test");
    private final Label fireAlarm = box("Fire Alarm");
    private final Elevator[] elevators = new Elevator[ELEVATORS];
    private FireStatus fire = FireStatus.NORMAL;
    private boolean fireFresh, fireKnown;
    private final AtomicBoolean fireResetPending = new AtomicBoolean();
    private final AtomicBoolean fireTestPending = new AtomicBoolean();

    public CommandCenterView() {
        root.getStyleClass().add("command-center");
        root.getStylesheets().add(Objects.requireNonNull(
                CommandCenterView.class.getResource("command-center.css"), "command-center.css is missing")
                .toExternalForm());
        for (int c = 0; c < ELEVATORS; c++) {
            ColumnConstraints column = new ColumnConstraints(COLUMN_WIDTH);
            column.setHalignment(HPos.CENTER);
            root.getColumnConstraints().add(column);
        }

        // Row 0: fire controls, one box per column
        fireReset.setOnAction(ev -> fireResetPending.set(true));
        fireTest.setOnAction(ev -> fireTestPending.set(true));
        fireReset.setTooltip(new Tooltip("Resets the fire signal. Each recalled elevator still needs its key to return to normal."));
        fireAlarm.setTooltip(new Tooltip("Active means a fire alarm or a fire test. The system reports them together."));
        root.addRow(0, fireReset, fireTest, box(""), fireAlarm);

        // Rows 1..10: one column per elevator, the same rows in every column
        for (int i = 0; i < ELEVATORS; i++) {
            Elevator e = elevators[i] = new Elevator(i + 1);
            e.serviceButton.setOnAction(ev -> onServiceButton(e));
            GridPane.setMargin(e.title, new Insets(18, 0, 0, 0));   // space below the fire row
            GridPane.setMargin(e.upArrow, new Insets(6, 0, 0, 0));
            GridPane.setMargin(e.directionBox, new Insets(6, 0, 0, 0));
            Node[] column = e.column();
            for (int r = 0; r < column.length; r++) {
                root.add(column[r], i, r + 1);
            }
        }

        renderFire();
        for (Elevator e : elevators) render(e);
    }

    public Parent getRoot() { return root; }

    // Integration: Add simulation controls while keeping the warning lamps tied to bus reports.
    public void addDoorTestControls(int id, Consumer<Boolean> obstruction, Consumer<Boolean> overload) {
        Elevator e = elevator(id);
        ToggleButton block = testSwitch("Block door", "Simulate an obstruction for this elevator", obstruction);
        ToggleButton load = testSwitch("Overload", "Simulate an overweight load for this elevator", overload);
        block.setId("block-door-" + id);
        load.setId("overload-" + id);
        HBox controls = new HBox(6, block, load);
        controls.setAlignment(Pos.CENTER);
        int row = GridPane.getRowIndex(e.spacerBox);
        root.getChildren().remove(e.spacerBox);
        root.add(controls, id - 1, row);
    }

    // ---- CommandCenterApi -------------------------------------------------

    @Override public boolean fireReset() { return fireResetPending.getAndSet(false); }

    @Override public boolean fireTest() { return fireTestPending.getAndSet(false); }

    @Override public boolean takeOutOfService(int id) {
        return elevator(id).takeOutOfService.getAndSet(false);
    }

    @Override public boolean returnToService(int id) {
        return elevator(id).returnToService.getAndSet(false);
    }

    @Override public void setCurrentFloor(int id, int floor) {
        Elevator e = elevator(id);
        ui(() -> { e.floor = floor; e.cabinKnown = true; e.cabinFresh = true; render(e); });
    }

    @Override public void setDirection(int id, Direction d) {
        Elevator e = elevator(id);
        Objects.requireNonNull(d);
        ui(() -> { e.direction = d; e.cabinKnown = true; e.cabinFresh = true; render(e); });
    }

    @Override public void setDoorStatus(int id, DoorStatus s) {
        Elevator e = elevator(id);
        Objects.requireNonNull(s);
        ui(() -> { e.door = s; e.doorKnown = true; e.doorFresh = true; render(e); });
    }

    @Override public void setObstruction(int id, boolean active) {
        Elevator e = elevator(id);
        ui(() -> { e.obstruction = active; render(e); });
    }

    @Override public void setOverload(int id, boolean active) {
        Elevator e = elevator(id);
        ui(() -> { e.overload = active; render(e); });
    }

    /** Ends a pending service command only when its requested state is confirmed. */
    @Override public void setServiceStatus(int id, ServiceStatus s) {
        Elevator e = elevator(id);
        Objects.requireNonNull(s);
        ui(() -> {
            e.service = s;
            e.serviceKnown = true;
            e.serviceFresh = true;
            if (s == e.pendingTarget) {
                e.pending = false;
                e.pendingTarget = null;
                e.retryAllowed = false;
                e.retryDelay.stop();
            }
            render(e);
        });
    }

    @Override public void setFireStatus(FireStatus s) {
        Objects.requireNonNull(s);
        ui(() -> { fire = s; fireKnown = true; fireFresh = true; renderFire(); });
    }

    @Override public void setCabinStatusFresh(int id, boolean fresh) {
        Elevator e = elevator(id);
        ui(() -> { e.cabinFresh = fresh; render(e); });
    }

    @Override public void setDoorStatusFresh(int id, boolean fresh) {
        Elevator e = elevator(id);
        ui(() -> { e.doorFresh = fresh; render(e); });
    }

    @Override public void setServiceStatusFresh(int id, boolean fresh) {
        Elevator e = elevator(id);
        ui(() -> {
            e.serviceFresh = fresh;
            if (!fresh && e.pending) {
                e.retryAllowed = true;
                e.retryDelay.stop();
            }
            render(e);
        });
    }

    @Override public void setFireStatusFresh(boolean fresh) {
        ui(() -> { fireFresh = fresh; renderFire(); });
    }

    // ---- behaviour ----------------------------------------------------------

    /** Asks the manager for the opposite service state; the button stays lit amber until it reports back. */
    private void onServiceButton(Elevator e) {
        if (!e.serviceFresh || (e.pending && !e.retryAllowed)) return;
        if (!e.pending) {
            e.pending = true;
            e.pendingTarget = e.service == ServiceStatus.IN_SERVICE
                    ? ServiceStatus.OUT_OF_SERVICE : ServiceStatus.IN_SERVICE;
        }
        // Retry the same requested state; never assume an unconfirmed command completed.
        e.retryAllowed = false;
        e.retryDelay.playFromStart();
        render(e);
        if (e.pendingTarget == ServiceStatus.OUT_OF_SERVICE) e.takeOutOfService.set(true);
        else e.returnToService.set(true);
    }

    private static void render(Elevator e) {
        boolean out = e.service == ServiceStatus.OUT_OF_SERVICE;
        Tone dim = out ? Tone.MUTED : Tone.PLAIN;   // an out-of-service column is dimmed

        if (e.pending) {
            String action = e.pendingTarget == ServiceStatus.IN_SERVICE
                    ? e.retryAllowed ? "Retry return to service" : "Returning to service…"
                    : e.retryAllowed ? "Retry out of service" : "Taking out of service…";
            show(e.serviceButton, action, Tone.CAUTION);
        } else if (!e.serviceFresh) {
            show(e.serviceButton, e.serviceKnown ? "Service: Stale" : "Service: Unknown", Tone.CAUTION);
        } else {
            show(e.serviceButton, out ? "Return to service" : "Take out of service", out ? Tone.OK : Tone.PLAIN);
        }
        e.serviceButton.setDisable((e.pending && !e.retryAllowed) || !e.serviceFresh);

        e.upArrow.pseudoClassStateChanged(ON, e.cabinFresh && e.direction == Direction.UP);
        e.downArrow.pseudoClassStateChanged(ON, e.cabinFresh && e.direction == Direction.DOWN);
        setTone(e.upArrow, dim);
        setTone(e.downArrow, dim);
        show(e.floorDisplay, e.cabinFresh && e.floor > 0 ? Integer.toString(e.floor) : "–", dim);

        show(e.directionBox, !e.cabinFresh ? e.cabinKnown ? "Direction: Stale" : "Direction: Unknown" : switch (e.direction) {
            case UP -> "Up";
            case DOWN -> "Down";
            case NONE -> "Stopped";
        }, !e.cabinFresh ? Tone.CAUTION : out ? Tone.MUTED : e.direction == Direction.NONE ? Tone.PLAIN : Tone.OK);
        setTone(e.spacerBox, dim);
        show(e.doorBox, !e.doorFresh ? e.doorKnown ? "Door: Stale" : "Door: Unknown" : switch (e.door) {
            case OPEN -> "Door: Open";
            case CLOSED -> "Door: Closed";
            case TRANSITION -> "Door: Transition";
        }, e.doorFresh ? dim : Tone.CAUTION);
        e.obstructionBox.setText(e.doorFresh ? "Obstruction" : e.doorKnown ? "Obstruction: Stale" : "Obstruction: Unknown");
        e.overloadBox.setText(e.doorFresh ? "Overload" : e.doorKnown ? "Overload: Stale" : "Overload: Unknown");
        showLamp(e.obstructionBox, e.obstruction, out);
        showLamp(e.overloadBox, e.overload, out);
    }

    private void renderFire() {
        String status = switch (fire) {
            case NORMAL -> "Normal";
            case TEST -> "TEST";
            case ALARM -> "Active";
        };
        fireAlarm.setText(!fireKnown ? "Fire: Unknown" : "Fire: " + status + (fireFresh ? "" : " (stale)"));
        setTone(fireAlarm, switch (fire) {
            case NORMAL -> Tone.PLAIN;
            case TEST -> Tone.CAUTION;
            case ALARM -> Tone.ALARM;
        });
        setTone(fireTest, fire == FireStatus.TEST ? Tone.CAUTION : Tone.PLAIN);     // lit while the test runs
        setTone(fireReset, fire == FireStatus.NORMAL ? Tone.PLAIN : Tone.OK);       // lit when there is something to reset
    }

    // ---- helpers ------------------------------------------------------------

    private Elevator elevator(int id) {
        if (id < 1 || id > ELEVATORS) throw new IllegalArgumentException("elevator " + id);
        return elevators[id - 1];
    }

    private static void ui(Runnable r) {
        if (Platform.isFxApplicationThread()) r.run(); else Platform.runLater(r);
    }

    private static void show(Labeled node, String text, Tone tone) {
        node.setText(text);
        setTone(node, tone);
    }

    private static void showLamp(Label box, boolean on, boolean muted) {
        box.pseudoClassStateChanged(ON, on);
        setTone(box, muted ? Tone.MUTED : on ? Tone.CAUTION : Tone.PLAIN);
    }

    private static void setTone(Node node, Tone tone) {
        for (Tone t : Tone.values()) node.pseudoClassStateChanged(t.pseudoClass, t == tone);
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static Label box(String text) {
        Label box = label(text, "box");
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private static Label lampBox(String text) {
        Circle lamp = new Circle(7);
        lamp.getStyleClass().add("lamp");
        Label box = box(text);
        box.setGraphic(lamp);
        return box;
    }

    private static Polygon arrow(boolean up) {
        Polygon p = up ? new Polygon(0, 26, 42, 26, 21, 0) : new Polygon(0, 0, 42, 0, 21, 26);
        p.getStyleClass().add("dir-arrow");
        return p;
    }

    private static Button button(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("cc-button");
        b.setMaxWidth(Double.MAX_VALUE);
        return b;
    }

    private static ToggleButton testSwitch(String text, String help, Consumer<Boolean> change) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().addAll("cc-button", "door-test");
        button.setTooltip(new Tooltip(help));
        button.setOnAction(event -> change.accept(button.isSelected()));
        return button;
    }
}
