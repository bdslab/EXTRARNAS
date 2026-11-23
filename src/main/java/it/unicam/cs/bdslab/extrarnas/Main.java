package it.unicam.cs.bdslab.extrarnas;

import it.unicam.cs.bdslab.extrarnas.controller.DockerController;
import it.unicam.cs.bdslab.extrarnas.view.HomeController;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.concurrent.Task;
import javafx.concurrent.Worker;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.logging.Logger;

/**
 * EXTRARNAS JavaFX application.
 *
 * @author Piero Hierro, Piermichele Rosati
 */

public class Main extends Application {
    public static Main instance;
    public static final Logger logger = Logger.getLogger("it.unicam.cs.bdslab.extrarnas.main");
    private Stage stage;

    @Override
    public void start(Stage stage) throws IOException, URISyntaxException {
        instance = this;
        this.stage = stage;
        this.openSetup();
    }

    /**
     * Shows ONE alert while stopping both containers. The dialog stays open
     * until both stops finish (success or failure). At 100% the Close button is
     * enabled
     * and the dialog auto-closes after a short delay.
     * <p>
     * Call this from Main.stop() like:
     * stopBothContainersWithOneAlert("x3dna-container", "all-tools-container", 10);
     */
    public void stopBothContainersWithOneAlert(String name1, String name2, Integer timeoutSeconds) {
        if (DockerController.getInstance().isContainerRunning(HomeController.dockerAllToolsContainer)
        || DockerController.getInstance().isContainerRunning(HomeController.dockerX3DNAContainer)) {
            // Build the alert UI
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("Stopping Docker Container");
            alert.setHeaderText(null);

            Label title = new Label("Stopping containers");
            ProgressBar bar = new ProgressBar(0);
            bar.setPrefWidth(380);
            Label percent = new Label("0%");

            VBox box = new VBox(10, title, bar, percent);
            box.setFillWidth(true);
            alert.getDialogPane().setContent(box);
            alert.getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);
            Button closeBtn = (Button) alert.getDialogPane().lookupButton(ButtonType.CLOSE);
            closeBtn.setDisable(true); // only enabled at 100%
            alert.getDialogPane().setPrefWidth(460);

            // Prevent closing before both are done
            final BooleanProperty done = new SimpleBooleanProperty(false);
            alert.setOnCloseRequest(ev -> {
                if (!done.get())
                    ev.consume();
            });

            // Two background tasks: stop by name/ID and mark progress at 100% on completion
            Task<Boolean> t1 = new Task<>() {
                @Override
                protected Boolean call() {
                    try {
                        updateProgress(0, 1);
                        // No fine-grained progress from Docker; jump to 100% when finished
                        boolean ok = DockerController.getInstance().stopContainerByNameOrId(name1, timeoutSeconds);
                        updateProgress(1, 1);
                        return ok;
                    } catch (Throwable t) {
                        updateProgress(1, 1);
                        return false;
                    }
                }
            };
           
            Task<Boolean> t2 = new Task<>() {
                @Override
                protected Boolean call() {
                    try {
                        updateProgress(0, 1);
                        boolean ok = DockerController.getInstance().stopContainerByNameOrId(name2, timeoutSeconds);
                        updateProgress(1, 1);
                        return ok;
                    } catch (Throwable t) {
                        updateProgress(1, 1);
                        return false;
                    }
                }
            };

            // Combined progress = average of task progresses
            DoubleBinding combined = t1.progressProperty().add(t2.progressProperty()).divide(2.0);
            bar.progressProperty().bind(combined);
            percent.textProperty().bind(Bindings.createStringBinding(
                    () -> Math.min(100, (int) Math.round(combined.get() * 100)) + "%",
                    combined));

            // When BOTH tasks finish, finalize UI
            Runnable onAllDone = () -> {
                if (t1.isDone() && t2.isDone()) {
                    boolean ok1 = getSafe(t1, false);
                    title.setText(ok1 ? "Container stopped." : "Failed to stop container.");
                    done.set(true);
                    closeBtn.setDisable(false);

                    // Snap to 100% in case rounding left it at 99%
                    bar.progressProperty().unbind();
                    bar.setProgress(1.0);
                    percent.textProperty().unbind();
                    percent.setText("100%");

                    // Auto-close after a short beat (optional). Remove if you want manual close
                    // only.
                    new Timeline(new KeyFrame(javafx.util.Duration.millis(900), e -> alert.close())).play();
                }
            };

            t1.stateProperty().addListener((obs, old, st) -> {
                if (st == Worker.State.SUCCEEDED || st == Worker.State.FAILED || st == Worker.State.CANCELLED) {
                    onAllDone.run();
                }
            });
            t2.stateProperty().addListener((obs, old, st) -> {
                if (st == Worker.State.SUCCEEDED || st == Worker.State.FAILED || st == Worker.State.CANCELLED) {
                    onAllDone.run();
                }
            });

            // Run tasks on a small executor (non-daemon so JVM waits if needed)
            ExecutorService pool = Executors.newFixedThreadPool(2);
            pool.submit(t1);
            pool.submit(t2);

            // Show ONE modal alert and wait until it's closed (which happens when both
            // tasks are done)
            // Because tasks are background, the dialog remains responsive and updates
            // progress.
            alert.showAndWait();

            // Cleanup executor
            pool.shutdownNow();
        } else
            logger.info("No running containers");
    }

    // Helper: safely unwrap Task result without throwing
    private static <T> T getSafe(Future<T> f, T fallback) {
        try {
            return f.get();
        } catch (Exception e) {
            return fallback;
        }
    }

    private boolean showCloseConfirmation() {
        Alert confirmAlert = new Alert(Alert.AlertType.CONFIRMATION);
        confirmAlert.setTitle("Confirm Exit");
        confirmAlert.setHeaderText(null);
        confirmAlert.setContentText("Are you sure you want to close the application?");

        ButtonType yesButton = new ButtonType("Yes", ButtonBar.ButtonData.YES);
        ButtonType noButton = new ButtonType("No", ButtonBar.ButtonData.NO);
        confirmAlert.getButtonTypes().setAll(yesButton, noButton);

        return confirmAlert.showAndWait().filter(response -> response == yesButton).isPresent();
    }

    @Override
    public void stop() {
        this.stopBothContainersWithOneAlert(HomeController.dockerAllToolsContainer,
            HomeController.dockerX3DNAContainer,
            10);
    }

    public static void main(String[] args) {
        launch();
    }

    public void openSetup() {
        try {
            load(stage, "/fxml/setup.fxml");
            stage.setMinWidth(450);
            stage.setMinHeight(350);
            stage.show();
            stage.centerOnScreen();
        } catch (IOException | URISyntaxException e) {
            logger.severe("Failed to open setup: " + e.getMessage());
        }
    }

    public void openHome() {
        try {
            stage = load(stage, "/fxml/home.fxml");
            stage.setMinWidth(800);
            stage.setMinHeight(450);
            sizeAndCenterHomeStage(stage);

            stage.setOnCloseRequest(event -> {
                event.consume();

                if (showCloseConfirmation()) {
                    try {
                        this.stop();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                    logger.info("Closing the app...");
                    Platform.exit();
                }

            });

            stage.show();
        } catch (IOException | URISyntaxException e) {
            logger.severe("Failed to open home: " + e.getMessage());
        }
    }

    private static void sizeAndCenterHomeStage(Stage stage) {
        Screen screen = Screen.getScreensForRectangle(
                        stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight())
                .stream()
                .findFirst()
                .orElse(Screen.getPrimary());
        Rectangle2D bounds = screen.getVisualBounds();

        double width = Math.min(1375, bounds.getWidth() * 0.95);
        double height = Math.min(898, bounds.getHeight() * 0.92);
        stage.setWidth(width);
        stage.setHeight(height);
        stage.setX(bounds.getMinX() + (bounds.getWidth() - width) / 2);
        stage.setY(bounds.getMinY() + (bounds.getHeight() - height) / 2);
    }

    private static Stage load(Stage stage, String path) throws IOException, URISyntaxException {
        FXMLLoader loader = new FXMLLoader(Objects.requireNonNull(Main.class.getResource(path)));
        Parent root = loader.load();
        if (stage == null) {
            stage = new Stage();
        }
        stage.setTitle("EXTRARNAS");
        stage.getIcons().add(new Image(String.valueOf(Objects.requireNonNull(App.class.getResource("/img/EXTRARNAS-logo.png")).toURI())));
        stage.setScene(new Scene(root));
        return stage;
    }
}
