package it.unicam.cs.bdslab.extrarnas.view;

import it.unicam.cs.bdslab.extrarnas.controller.CsvPreprocessingListener;
import it.unicam.cs.bdslab.extrarnas.controller.DockerController;
import it.unicam.cs.bdslab.extrarnas.controller.ExtendedBPSEQExportController;
import it.unicam.cs.bdslab.extrarnas.controller.IOController;
import it.unicam.cs.bdslab.extrarnas.models.CsvPreprocessingResult;
import it.unicam.cs.bdslab.extrarnas.models.CsvRowResult;
import it.unicam.cs.bdslab.extrarnas.models.StructureInfo;
import it.unicam.cs.bdslab.extrarnas.models.StructureStatus;
import it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter;
import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.cell.CheckBoxListCell;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static it.unicam.cs.bdslab.extrarnas.view.utils.TOOL.*;

public class HomeController {
    public static final Logger logger = Logger.getLogger("it.unicam.cs.bdslab.extrarnas.view.HomeController");
    private static final double TOOL_CELL_HEIGHT = 22.0;
    private static final double TOOL_LIST_VERTICAL_PADDING = 4.0;

    public static final String dockerAllToolsImage = "extrarnas-core";
    public static final String dockerAllToolsImageTag = "1.1.0";
    public static final String dockerAllToolsContainer = "extrarnas-core-container";
    public static final String dockerfileAllToolsPath = "./docker/all-tools";
    public static final String dockerX3DNAImage = "x3dna-image";
    public static final String dockerX3DNAImageTag = "latest";
    public static final String dockerX3DNAContainer = "x3dna-container";
    public static final String dockerfileX3DNAPath = "./docker/x3dna-tool/Dockerfile";

    private IOController ioController;
    private DockerController dockerController;
    private ExtendedBPSEQExportController extendedBPSEQExportController;

    @FXML
    private TableView<StructureInfo> filesTable;

    @FXML
    private TableColumn<StructureInfo, String> nameColumn;
    @FXML
    private TableColumn<StructureInfo, String> chainColumn;
    @FXML
    private TableColumn<StructureInfo, String> modelColumn;
    @FXML
    private TableColumn<StructureInfo, Void> deleteColumn;
    @FXML
    private TableColumn<StructureInfo, String> statusColumn;
    @FXML
    private TableColumn<StructureInfo, String> errorColumn;

    @FXML
    public ListView<TOOL> toolListView;

    @FXML
    private Button btn_run;
    @FXML
    private Label runStatus;

    @FXML
    private Button btn_addCsv;
    @FXML
    private TextField csvPathField;
    @FXML
    private Button btn_importCsv;

    @FXML
    private Label label_folder;

    @FXML
    private VBox preprocessingPanel;

    @FXML
    private Label preprocessingStatusLabel;

    @FXML
    private ProgressBar preprocessingProgressBar;

    @FXML
    private CheckBox ck_extractSS;

    @FXML
    private CheckBox ck_extractESS;

    @FXML
    private ChoiceBox<RNASecondaryStructurePrinter.OutputFormat> select_outputSS;

    @FXML
    private ChoiceBox<RNASecondaryStructurePrinter.OutputFormat> select_outputESS;

    @FXML
    private CheckBox ck_All;

    private boolean x3dnaAvailable = true;
    private final Map<TOOL, BooleanProperty> checkedItems = new HashMap<>();

    private final ObservableList<StructureInfo> structures = FXCollections.observableArrayList();
    private boolean preprocessingActive;

    @FXML
    public void initialize() {
        logger.info("Initializing...");
        this.ioController = IOController.getInstance();
        this.dockerController = DockerController.getInstance();
        this.extendedBPSEQExportController = ExtendedBPSEQExportController.getInstance();

        if (this.ioController.getSharedDirectory() != null) {
            String folderText = "Folder: " + this.ioController.getSharedDirectory();
            label_folder.setText(folderText);
            label_folder.setTooltip(new Tooltip(folderText));
        }

        refreshToolListAvailability();

        toolListView
                .setCellFactory(CheckBoxListCell
                    .forListView(this::getToolSelectionProperty));
        toolListView.setFixedCellSize(TOOL_CELL_HEIGHT);

        this.filesTable.setItems(this.structures);

        nameColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getName()));

        chainColumn.setCellValueFactory(x -> new ReadOnlyStringWrapper(x.getValue().getChain()));
        modelColumn.setCellValueFactory(x -> new ReadOnlyStringWrapper(x.getValue().getModel()));

        statusColumn.setCellValueFactory(x -> new ReadOnlyStringWrapper(x.getValue().getStatus().translate()));
        errorColumn.setCellValueFactory(x -> new ReadOnlyStringWrapper(x.getValue().getError()));
        errorColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String message, boolean empty) {
                super.updateItem(message, empty);
                setText(empty ? null : message);
                setTooltip(empty || message == null || message.isBlank() ? null : new Tooltip(message));
            }
        });

        loadExistingPreprocessedStructures();

        deleteColumn.setCellFactory(col -> new TableCell<StructureInfo, Void>() {
            private final Button btn = new Button();

            {
                Image trashImage = new Image(Objects.requireNonNull(getClass().getResourceAsStream("/img/trash.png")));
                ImageView trashIcon = new ImageView(trashImage);
                trashIcon.setFitWidth(16);
                trashIcon.setFitHeight(16);
                trashIcon.setPreserveRatio(true);

                btn.setGraphic(trashIcon);
                btn.setText("Delete");
                btn.setContentDisplay(ContentDisplay.LEFT);
                btn.setOnAction(e -> {
                    StructureInfo item = getTableView().getItems().get(getIndex());
                    deleteStructure(item);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    int rowIndex = getIndex();
                    boolean processing = rowIndex >= 0
                            && rowIndex < getTableView().getItems().size()
                            && (getTableView().getItems().get(rowIndex).getStatus() == StructureStatus.PROCESSING
                            || getTableView().getItems().get(rowIndex).getStatus() == StructureStatus.QUEUED);
                    btn.setDisable(preprocessingActive || processing);
                    setGraphic(btn);
                }
            }
        });

        handleExtractSelected(ck_extractESS);

        handleExtractSelected(ck_extractSS);
        ck_All.setAllowIndeterminate(true);
        ck_All.setOnAction(event -> {
            boolean allToolsSelected = !toolListView.getItems().isEmpty()
                    && toolListView.getItems().stream()
                    .allMatch(tool -> getToolSelectionProperty(tool).get());
            boolean selectAll = !allToolsSelected;
            toolListView.getItems().forEach(tool -> getToolSelectionProperty(tool).set(selectAll));
            updateRunButtonState();
        });
        updateRunButtonState();

        btn_addCsv.setOnAction((actionEvent) -> handleAddMoleculesList());

        select_outputSS.setItems(FXCollections.observableArrayList(
                RNASecondaryStructurePrinter.OutputFormat.getNonExtendedFormats()));

        select_outputESS.setItems(FXCollections.observableArrayList(
                RNASecondaryStructurePrinter.OutputFormat.getExtendedFormats()));

        select_outputSS.setValue(RNASecondaryStructurePrinter.OutputFormat.BPSEQ);
        select_outputESS.setValue(RNASecondaryStructurePrinter.OutputFormat.EXTENDED_BPSEQ);

        logger.info("Initialization done");
    }

    private void loadExistingPreprocessedStructures() {
        Path sharedDirectory = ioController.getSharedDirectory();
        if (sharedDirectory == null) {
            return;
        }

        try {
            List<StructureInfo> existingStructures =
                    dockerController.listPreprocessedStructures(sharedDirectory);
            structures.setAll(existingStructures);
            logger.info("Loaded " + existingStructures.size()
                    + " existing structures from the preprocessed workspace " + sharedDirectory);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to load existing preprocessed structures from "
                    + sharedDirectory, e);
        }
    }

    private void markStructuresAsQueued(List<StructureInfo> requestedStructures, Path csvPath) {
        for (StructureInfo requested : requestedStructures) {
            for (String chain : expandChainFilter(requested.getChain())) {
                for (String model : expandModelFilter(requested.getModel())) {
                    upsertStructure(new StructureInfo(requested.getName(), chain, model,
                            csvPath.toString(), StructureStatus.QUEUED));
                }
            }
        }
        sortStructures();
        filesTable.refresh();
    }

    private void markRowAsProcessing(String pdbId, String chainFilter, String modelFilter, Path csvPath) {
        for (String chain : expandChainFilter(chainFilter)) {
            for (String model : expandModelFilter(modelFilter)) {
                upsertStructure(new StructureInfo(pdbId, chain, model, csvPath.toString(),
                        StructureStatus.PROCESSING));
            }
        }
        sortStructures();
        filesTable.refresh();
    }

    private void applyRowCompletion(CsvRowResult rowResult, List<StructureInfo> workspaceStructures,
                                    Path csvPath) {
        Set<String> rowKeys = expandChainFilter(rowResult.chainFilter()).stream()
                .map(chain -> rowResult.pdbId().toUpperCase(Locale.ROOT) + "|" + chain)
                .collect(Collectors.toSet());
        Set<String> requestedModels = new HashSet<>(expandModelFilter(rowResult.modelFilter()));
        structures.removeIf(structure -> rowKeys.contains(structure.getName().toUpperCase(Locale.ROOT)
                        + "|" + structure.getChain())
                && (requestedModels.contains("*") || requestedModels.contains(structure.getModel()))
                && (structure.getStatus() == StructureStatus.QUEUED
                || structure.getStatus() == StructureStatus.PROCESSING));

        for (StructureInfo workspaceStructure : workspaceStructures) {
            upsertStructure(workspaceStructure);
        }

        if (!rowResult.successful()) {
            for (String chain : expandChainFilter(rowResult.chainFilter())) {
                for (String model : expandModelFilter(rowResult.modelFilter())) {
                    upsertStructure(new StructureInfo(rowResult.pdbId(), chain, model,
                            csvPath.toString(), StructureStatus.ERROR, rowResult.error()));
                }
            }
        }

        sortStructures();
        filesTable.refresh();
    }

    private void setPreprocessingActive(boolean active) {
        preprocessingActive = active;
        preprocessingPanel.setManaged(active);
        preprocessingPanel.setVisible(active);
        btn_addCsv.setDisable(active);
        csvPathField.setDisable(active);
        btn_importCsv.setDisable(active);
        filesTable.refresh();
        updateRunButtonState();
    }

    private void markStructuresAsFailed(List<StructureInfo> requestedStructures, Path csvPath, String error) {
        for (StructureInfo requested : requestedStructures) {
            for (String chain : expandChainFilter(requested.getChain())) {
                for (String model : expandModelFilter(requested.getModel())) {
                    StructureInfo current = findStructure(requested.getName(), chain, model);
                if (current != null
                        && current.getStatus() != StructureStatus.QUEUED
                        && current.getStatus() != StructureStatus.PROCESSING) {
                    continue;
                }
                    upsertStructure(new StructureInfo(requested.getName(), chain, model,
                            csvPath.toString(), StructureStatus.ERROR, error));
                }
            }
        }
        sortStructures();
        filesTable.refresh();
    }

    private void applyPreprocessingResult(CsvPreprocessingResult result) {
        Map<String, StructureInfo> merged = new LinkedHashMap<>();
        for (StructureInfo structure : result.workspaceStructures()) {
            merged.put(structureKey(structure.getName(), structure.getChain(), structure.getModel()), structure);
        }

        long failedRows = 0;
        for (CsvRowResult rowResult : result.rowResults()) {
            if (rowResult.successful()) {
                continue;
            }
            failedRows++;
            for (String chain : expandChainFilter(rowResult.chainFilter())) {
                for (String model : expandModelFilter(rowResult.modelFilter())) {
                    StructureInfo failedStructure = new StructureInfo(rowResult.pdbId(), chain, model,
                            ioController.getSharedDirectory().resolve("preprocessed").toString(),
                            StructureStatus.ERROR, rowResult.error());
                    merged.put(structureKey(rowResult.pdbId(), chain, model), failedStructure);
                }
            }
        }

        structures.setAll(merged.values());
        sortStructures();
        filesTable.refresh();
        logger.info("Workspace refresh completed: " + result.workspaceStructures().size()
                + " preprocessed structures available, " + failedRows + " CSV rows failed");
    }

    private void upsertStructure(StructureInfo updated) {
        String key = structureKey(updated.getName(), updated.getChain(), updated.getModel());
        for (int index = 0; index < structures.size(); index++) {
            StructureInfo current = structures.get(index);
            if (structureKey(current.getName(), current.getChain(), current.getModel()).equals(key)) {
                structures.set(index, updated);
                return;
            }
        }
        structures.add(updated);
    }

    private StructureInfo findStructure(String pdbId, String chain, String model) {
        String key = structureKey(pdbId, chain, model);
        return structures.stream()
                .filter(structure -> structureKey(structure.getName(), structure.getChain(),
                        structure.getModel()).equals(key))
                .findFirst()
                .orElse(null);
    }

    private List<String> expandChainFilter(String chainFilter) {
        if (chainFilter == null || chainFilter.isBlank() || chainFilter.equals("*")) {
            return List.of(chainFilter == null || chainFilter.isBlank() ? "*" : chainFilter);
        }
        return Arrays.stream(chainFilter.split(";"))
                .map(String::trim)
                .filter(chain -> !chain.isEmpty())
                .distinct()
                .toList();
    }

    private List<String> expandModelFilter(String modelFilter) {
        if (modelFilter == null || modelFilter.isBlank() || modelFilter.equals("*")) {
            return List.of(modelFilter == null || modelFilter.isBlank() ? "1" : modelFilter);
        }
        return Arrays.stream(modelFilter.split(";"))
                .map(String::trim)
                .filter(model -> !model.isEmpty())
                .distinct()
                .toList();
    }

    private String structureKey(String pdbId, String chain, String model) {
        return pdbId.toUpperCase(Locale.ROOT) + "|" + chain + "|" + model;
    }

    private void sortStructures() {
        structures.sort(Comparator.comparing(StructureInfo::getName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(StructureInfo::getChain)
                .thenComparing(StructureInfo::getModel));
    }

    private void deleteStructure(StructureInfo structure) {
        if (preprocessingActive || structure.getStatus() == StructureStatus.PROCESSING
                || structure.getStatus() == StructureStatus.QUEUED) {
            showAlert(Alert.AlertType.WARNING, "Structure is processing", "",
                    "Wait for preprocessing to finish before deleting this structure.");
            return;
        }

        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.initOwner(getPrimaryStage());
        confirmation.setTitle("Delete preprocessed structure");
        confirmation.setHeaderText(null);
        confirmation.setContentText("Delete " + structure.getName() + " chain "
                + structure.getChain() + " from the workspace?");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        try {
            dockerController.deletePreprocessedStructure(ioController.getSharedDirectory(), structure);
            structures.remove(structure);
            logger.info("Removed structure " + structure.getName() + " chain "
                    + structure.getChain() + " from the table and workspace");
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to delete preprocessed structure "
                    + structure.getName() + " chain " + structure.getChain(), e);
            showAlert(Alert.AlertType.ERROR, "Delete error", "", e.getMessage());
        }
    }

    private void handleExtractSelected(CheckBox ckExtractX) {
        ckExtractX.selectedProperty().addListener((observable, oldValue, newValue) ->
                updateRunButtonState());
    }

    private BooleanProperty getToolSelectionProperty(TOOL tool) {
        return checkedItems.computeIfAbsent(tool, selected -> {
            BooleanProperty property = new SimpleBooleanProperty(false);
            property.addListener((observable, oldValue, newValue) -> {
                updateSelectAllState();
                updateRunButtonState();
            });
            return property;
        });
    }

    private void updateSelectAllState() {
        List<TOOL> tools = toolListView.getItems();
        long selectedTools = tools.stream()
                .filter(tool -> getToolSelectionProperty(tool).get())
                .count();
        boolean allSelected = !tools.isEmpty() && selectedTools == tools.size();
        boolean someSelected = selectedTools > 0;

        ck_All.setIndeterminate(someSelected && !allSelected);
        ck_All.setSelected(allSelected);
    }

    private void updateRunButtonState() {
        boolean extractionSelected = ck_extractSS.isSelected() || ck_extractESS.isSelected();
        boolean toolSelected = toolListView.getItems().stream()
                .anyMatch(tool -> getToolSelectionProperty(tool).get());
        btn_run.setDisable(preprocessingActive || !extractionSelected || !toolSelected);
        if (preprocessingActive) {
            runStatus.setText("Wait for CSV preprocessing to finish.");
        } else if (!extractionSelected && !toolSelected) {
            runStatus.setText("Select at least one tool and one extraction option.");
        } else if (!toolSelected) {
            runStatus.setText("Select at least one tool.");
        } else if (!extractionSelected) {
            runStatus.setText("Select at least one extraction option.");
        } else {
            runStatus.setText("");
        }
    }

    @FXML
    public void handleAddMoleculesList() {
        if (preprocessingActive) {
            return;
        }
        logger.info("ADD CSV MOLECULES LIST button clicked");

        if (ioController.getSharedDirectory() == null) {
            showAlert(Alert.AlertType.WARNING, "No Folder Selected", "", "Complete setup first to initialize Docker containers.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select CSV molecules list");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV files", "*.csv"));

        Path currentDirectory = ioController.getSharedDirectory();
        if (currentDirectory != null && currentDirectory.toFile().isDirectory()) {
            fileChooser.setInitialDirectory(currentDirectory.toFile());
        }

        File selectedCsv = fileChooser.showOpenDialog(this.getPrimaryStage());
        if (selectedCsv == null) {
            logger.info("No CSV selected");
            return;
        }
        csvPathField.setText(selectedCsv.getAbsolutePath());
        handleImportCsvPath();
    }

    @FXML
    private void handleImportCsvPath() {
        if (preprocessingActive) {
            return;
        }
        Path sharedDirectory = ioController.getSharedDirectory();
        if (sharedDirectory == null) {
            showAlert(Alert.AlertType.WARNING, "No Folder Selected", "", "Complete setup first to initialize Docker containers.");
            return;
        }
        try {
            Path csvPath = Path.of(csvPathField.getText().strip()).toAbsolutePath().normalize();
            if (!Files.isRegularFile(csvPath)) {
                showAlert(Alert.AlertType.ERROR, "Invalid CSV file", "", "Enter the path to an existing CSV file.");
                return;
            }
            List<StructureInfo> requestedStructures = ioController.loadMoleculesFromCsv(csvPath);
            if (requestedStructures.isEmpty()) {
                showAlert(Alert.AlertType.WARNING, "Empty CSV", "",
                        "The selected CSV does not contain any valid molecule rows.");
                return;
            }

            markStructuresAsQueued(requestedStructures, csvPath);
            logger.info("Selected CSV " + csvPath + " for workspace " + sharedDirectory
                    + "; queued " + requestedStructures.size() + " molecule rows");

            String folderText = "Folder: " + sharedDirectory;
            label_folder.setText(folderText);
            label_folder.setTooltip(new Tooltip(folderText));

            preprocessingStatusLabel.setText("Preparing CSV preprocessing...");
            preprocessingProgressBar.setProgress(0);
            setPreprocessingActive(true);

            Task<CsvPreprocessingResult> preprocessTask = new Task<>() {
                @Override
                protected CsvPreprocessingResult call() throws Exception {
                    CsvPreprocessingListener listener = new CsvPreprocessingListener() {
                        @Override
                        public void onRowStarted(String pdbId, String chainFilter, String modelFilter,
                                                 int rowNumber, int totalRows) {
                            Platform.runLater(() -> {
                                markRowAsProcessing(pdbId, chainFilter, modelFilter, csvPath);
                                preprocessingStatusLabel.setText("Preprocessing " + rowNumber + " of "
                                        + totalRows + ": " + pdbId + ", auth chain " + chainFilter
                                        + ", model " + modelFilter);
                                preprocessingProgressBar.setProgress((double) (rowNumber - 1) / totalRows);
                            });
                        }

                        @Override
                        public void onRowCompleted(CsvRowResult result, int completedRows, int totalRows,
                                                   List<StructureInfo> workspaceStructures) {
                            Platform.runLater(() -> {
                                applyRowCompletion(result, workspaceStructures, csvPath);
                                preprocessingProgressBar.setProgress((double) completedRows / totalRows);
                                preprocessingStatusLabel.setText("Preprocessed " + completedRows + " of "
                                        + totalRows + ": " + result.pdbId() + ", auth chain "
                                        + result.chainFilter() + " — "
                                        + "model " + result.modelFilter() + " — "
                                        + (result.successful() ? "loaded" : "error"));
                            });
                        }
                    };
                    return dockerController.preprocessCsvAndCollectStructures(
                            sharedDirectory, csvPath, listener);
                }
            };

            preprocessTask.setOnSucceeded(ev -> {
                applyPreprocessingResult(preprocessTask.getValue());
                setPreprocessingActive(false);
            });

            preprocessTask.setOnFailed(ev -> {
                String error = Optional.ofNullable(preprocessTask.getException())
                        .map(Throwable::getMessage)
                        .orElse("Unknown preprocessing error");
                markStructuresAsFailed(requestedStructures, csvPath, error);
                setPreprocessingActive(false);
                preprocessTask.getException().printStackTrace();
                showAlert(Alert.AlertType.ERROR, "CSV preprocessing error", "",
                        error);
            });

            new Thread(preprocessTask, "csv-preprocess").start();
        } catch (IOException | InvalidPathException e) {
            showAlert(Alert.AlertType.ERROR, "CSV load error", "", e.getMessage());
        }

        logger.info("Exit add molecules list");
    }

    @FXML
    public void handleRun() {
        logger.info("RUN button clicked");
        refreshToolListAvailability();

        List<TOOL> selectedTools = checkedItems.entrySet()
                .stream()
                .filter(e -> e.getValue().get())
                .map(Map.Entry::getKey)
                .toList();

        if (!x3dnaAvailable) {
            selectedTools = selectedTools.stream().filter(t -> t != X3DNA).toList();
        }

        logger.info("Selected tools: " + selectedTools);
        if (selectedTools.isEmpty()) {
            showAlert(Alert.AlertType.WARNING, "No Tool Selected", "", "Please select at least one tool to run.");
            logger.warning("No tool selected to run.");
            return;
        }

        if (this.ioController.getSharedDirectory() == null) {
            showAlert(Alert.AlertType.WARNING, "No Folder Selected", "", "Please select a folder to run the tools.");
            logger.warning("No folder selected to run the tools.");
            return;
        }

        this.executeCommand(new HashSet<>(selectedTools));
    }

    private Stage getPrimaryStage() {
        return (Stage) this.filesTable.getScene().getWindow();
    }

    public void showAlert(Alert.AlertType alertType, String title, String header, String content) {
        Alert alert = new Alert(alertType);
        alert.initOwner(getPrimaryStage());
        alert.initModality(Modality.APPLICATION_MODAL);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(content);
        alert.showAndWait();
    }

    /**
     * This method can be used to execute the pipeline:
     * 1. Execute the selected tools (e.g., RNAPolis Annotator, RNAView...)
     * 2. Generate extended BPSEQ or normal BPSEQ files based on the output of the
     * tools and the user's choice.
     *
     * @param selectedTools the set of tools selected by the user to run
     */
    private void executeCommand(Set<TOOL> selectedTools) {

        Alert loadingAlert = new Alert(Alert.AlertType.INFORMATION);
        loadingAlert.initOwner(getPrimaryStage());
        loadingAlert.setTitle("Processing");
        loadingAlert.setHeaderText(null);

        Label title = new Label("Running selected tools…");
        ProgressBar bar = new ProgressBar();
        bar.setPrefWidth(380);
        Label percent = new Label("0%");

        VBox box = new VBox(10, title, bar, percent);
        loadingAlert.getDialogPane().setContent(box);
        loadingAlert.getDialogPane().setPrefWidth(460);
        loadingAlert.getDialogPane().getButtonTypes().clear();
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                // Intialize a timer for counting the execution time of the selected tools
                Instant start = Instant.now();
                updateProgress(0, selectedTools.size());
                int total = selectedTools.size();
                int count = 0;

                for (TOOL tool : selectedTools) {

                    updateMessage(tool.getName());

                    Runnable action = actionsMap.get(tool);
                    if (action != null) {
                        action.run();
                    }

                    extendedBPSEQExportController.exportForTool(
                            tool,
                            ioController.getSharedDirectory(),
                            ck_extractSS.isSelected()
                                    ? select_outputSS.getValue()
                                    : null,
                            ck_extractESS.isSelected()
                                    ? select_outputESS.getValue()
                                    : null
                            );
                    count++;
                    updateProgress(count, total);
                }
                Instant end = Instant.now();
                updateMessage("Completed");
                logger.info("Execution completed for selected tools: " + selectedTools);
                ioController.createMetadata(selectedTools,
                        ck_extractSS.isSelected() ? select_outputSS.getValue() : null,
                        ck_extractESS.isSelected() ? select_outputESS.getValue() : null,
                        structures);
                logger.info("Execution completed for selected tools: " + selectedTools);
                logger.info("Execution time: " + java.time.Duration.between(start, end).toMillis() + " ms");
                return null;
            }
        };

        // Bind UI
        bar.progressProperty().bind(task.progressProperty());
        percent.textProperty().bind(
                task.progressProperty().multiply(100).asString("%.0f%%"));

        title.textProperty().bind(task.messageProperty());

        task.setOnSucceeded(e -> {
            this.filesTable.getItems()
                            .stream()
                            .filter(s -> s.getStatus() != StructureStatus.ERROR)
                            .forEach(s -> s.setStatus(StructureStatus.PROCESSED));
            this.filesTable.refresh();
            loadingAlert.setResult(ButtonType.OK);
            loadingAlert.close();

            javafx.application.Platform.runLater(() ->
                showAlert(
                        Alert.AlertType.INFORMATION,
                        "Process Completed",
                        "",
                        "Selected tools have been executed and output files are saved in: "
                                + ioController.getSharedDirectory())
            );
        });

        task.setOnFailed(e -> {
            loadingAlert.setResult(ButtonType.OK);
            loadingAlert.close();
            javafx.application.Platform.runLater(() ->
                showAlert(Alert.AlertType.ERROR, "Process Error", "",
                    "An error occurred during execution: " + task.getException().getMessage())
            );
            task.getException().printStackTrace();
        });

        loadingAlert.show();
        new Thread(task).start();
    }

   private final Map<TOOL, Runnable> actionsMap = Map.of(
            RNAPOLIS_ANNOTATOR, () -> {
                try {
                    this.dockerController.rnapolisAnnotator();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            },
            RNAVIEW, () -> {
                try {
                    this.dockerController.rnaView();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            },
            BARNABA, () -> {
                try {
                    this.dockerController.baRNAba();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            },
            BPNET, () -> {
                try {
                    this.dockerController.bpnet();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            },
            FR3D, () -> {
                try {
                    this.dockerController.fr3d();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            },
            X3DNA, () -> {
                try {
                    this.dockerController.x3dnaBy(dockerX3DNAContainer);
                } catch (InterruptedException | IOException e) {
                    throw new RuntimeException(e);
                }
            },
            MC_ANNOTATE, () -> {
                try {
                    this.dockerController.mcAnnotate();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            });

    private void refreshToolListAvailability() {
        boolean imageAvailable = dockerController.dockerImageExists(dockerX3DNAImage);
        boolean zipAvailable = dockerController.isX3DNABuildContextAvailable(new File(dockerfileX3DNAPath));
        this.x3dnaAvailable = imageAvailable || zipAvailable;
        
        ObservableList<TOOL> tools = FXCollections.observableArrayList(Arrays.stream(values()).filter(TOOL::visible).toList());
        
        if (!x3dnaAvailable) {
            tools.remove(X3DNA);
            BooleanProperty selected = checkedItems.get(X3DNA);
            if (selected != null) {
                selected.set(false);
            }
            logger.warning("X3DNA hidden: missing image and required archive dssr-basic-linux-v2.8.1.zip in docker/x3dna-tool.");
        }
        
        toolListView.setItems(tools);
        resizeToolList(tools.size());
    }

    private void resizeToolList(int toolCount) {
        double height = Math.max(TOOL_CELL_HEIGHT,
                toolCount * TOOL_CELL_HEIGHT + TOOL_LIST_VERTICAL_PADDING);
        toolListView.setMinHeight(height);
        toolListView.setPrefHeight(height);
        toolListView.setMaxHeight(height);
    }

    /**
     * Loads an HTML file from the application resources.
     *
     * @param resourcePath absolute classpath path, e.g. /html/help.html
     * @return the HTML content as a String
     */
    private String loadHtmlResource(String resourcePath) {
        try (InputStream inputStream = getClass().getResourceAsStream(resourcePath)) {
            if (inputStream == null) {
                throw new IllegalArgumentException("HTML resource not found: " + resourcePath);
            }

            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Unable to load HTML resource: " + resourcePath, e);
        }
    }

    /**
     * 
     * General method to display a resizable Alert dialog with HTML content.
     *
     * @param title       The title of the Alert dialog.
     * @param header      The header text of the Alert dialog.
     * @param htmlContent The HTML content to display inside the WebView.
     */
    private void showAlertWithContent(String title, String header, String htmlContent) {
        Alert alertDialog = new Alert(Alert.AlertType.INFORMATION);
        alertDialog.setTitle(title);
        alertDialog.setHeaderText(header);

        WebView webView = new WebView();
        WebEngine webEngine = webView.getEngine();
        webEngine.loadContent(htmlContent);

        // Set initial size for the WebView
        webView.setPrefSize(1000, 600);

        // Allow resizing of the alert dialog
        alertDialog.setResizable(true);

        // Adjust WebView size when the dialog is resized
        alertDialog.widthProperty().addListener((obs, oldVal, newVal) -> {
            webView.setPrefWidth(newVal.doubleValue() - 50); // Adjust width
        });

        alertDialog.heightProperty().addListener((obs, oldVal, newVal) -> {
            webView.setPrefHeight(newVal.doubleValue() - 100); // Adjust height
        });

        // Intercept navigation requests and open them in the system's default browser
        webEngine.locationProperty().addListener((obs, oldLocation, newLocation) -> {
            if (newLocation != null && newLocation.startsWith("http")) {
                try {
                    if (Desktop.isDesktopSupported()) {
                        Desktop.getDesktop().browse(new URI(newLocation)); // Open the URL in the default system browser
                    }
                } catch (Exception e) {
                    logger.log(Level.WARNING, "Unable to open URL: " + newLocation, e);
                }
                webEngine.loadContent(htmlContent); // Prevent navigation in the WebView by reloading the original
                                                    // content
            }
        });

        // Set the WebView as the content of the dialog
        alertDialog.getDialogPane().setContent(webView);

        // Show the dialog
        alertDialog.showAndWait();
    }

    @FXML
    public void handleHelp() {
        String helpContent = loadHtmlResource("/html/help.html");
        showAlertWithContent(
                "Help",
                "How to Use This Application",
                helpContent
        );
    }

    @FXML
    public void handleAbout() {
        String aboutContent = loadHtmlResource("/html/about.html");
        showAlertWithContent(
                "About EXTRARNAS",
                "About This Application",
                aboutContent
        );
    }

    @FXML
    public void handleContactUs() {
        String contactUsContent = loadHtmlResource("/html/contact.html");
        showAlertWithContent(
                "Contact EXTRARNAS",
                "Contact Us",
                contactUsContent
        );
    }
}
