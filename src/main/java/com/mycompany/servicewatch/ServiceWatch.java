package com.mycompany.servicewatch;

import com.mycompany.servicewatch.model.MoniterApplication;
import com.mycompany.servicewatch.model.HealthCheck;
import com.mycompany.servicewatch.model.HealthOutcome;
import com.mycompany.servicewatch.repository.ApplicationRepository;
import com.mycompany.servicewatch.repository.HealthCheckRepository;
import com.mycompany.servicewatch.server.LogCollector;
import com.mycompany.servicewatch.service.HealthCheckService;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import com.mycompany.servicewatch.model.LogRecord;
import com.mycompany.servicewatch.repository.LogRepository;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableRow;
import com.mycompany.servicewatch.model.LogRecord;
import com.mycompany.servicewatch.model.Severity;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import javafx.concurrent.Task;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.util.StringConverter;
import javafx.util.Duration;

public class ServiceWatch extends Application {

    // This object lets this screen call the application database methods.
    private final ApplicationRepository applicationRepository =
            new ApplicationRepository();
    private final HealthCheckService healthCheckService =
            new HealthCheckService();
    private final LogCollector logCollector = new LogCollector();
    private final HealthCheckRepository healthCheckRepository =
            new HealthCheckRepository();
    private final Map<Long, HealthCheck> latestHealthByApplication =
            new HashMap<>();
    private final Map<Long, String> currentHealthByApplicationId =
            new HashMap<>();

    // This table will display the applications loaded from MySQL.
    private final TableView<MoniterApplication> applicationsTable =
            new TableView<>();

    // These are the buttons shown in the window.
    private final Button refreshButton = new Button("Refresh");
    private final Button addButton = new Button("Add Application");
    private final Button editButton = new Button("Edit Selected");
    private final LogRepository logRepository = new LogRepository();
    private final TableView<LogRecord> logsTable = new TableView<>();
    private final TableView<HealthCheck> healthChecksTable =
            new TableView<>();
    private final Button logsRefreshButton = new Button("Refresh Logs");
    //for log filtering
    private final ComboBox<MoniterApplication> applicationFilter =
            new ComboBox<>();

    private final ComboBox<Severity> severityFilter =
            new ComboBox<>();

    private final DatePicker fromDateFilter = new DatePicker();
    private final DatePicker toDateFilter = new DatePicker();

    private final TextField messageFilter = new TextField();
    private final Button applyLogFiltersButton = new Button("Apply Filters");
    private final Label logSummaryLabel =
            new Label("Matching logs: 0 | DEBUG: 0 | INFO: 0 | WARN: 0 | ERROR: 0");
    private final Label lastRefreshLabel =
            new Label("Last refreshed: Not yet");

    // JavaFX calls this method when it opens the application window.
    @Override
    public void start(Stage stage) {
        // Create a column that displays each application's service ID.
        TableColumn<MoniterApplication, String> serviceIdColumn =
                new TableColumn<>("Service ID");
        serviceIdColumn.setCellValueFactory(
                new PropertyValueFactory<>("serviceId")
        );

        // Create a column that displays each application's name.
        TableColumn<MoniterApplication, String> nameColumn =
                new TableColumn<>("Name");
        nameColumn.setCellValueFactory(
                new PropertyValueFactory<>("name")
        );

        // Create a column that displays each application's host.
        TableColumn<MoniterApplication, String> hostColumn =
                new TableColumn<>("Host");
        hostColumn.setCellValueFactory(
                new PropertyValueFactory<>("host")
        );

        // Create a column that displays the port used for health checks.
        TableColumn<MoniterApplication, Integer> healthPortColumn =
                new TableColumn<>("Health Port");
        healthPortColumn.setCellValueFactory(
                new PropertyValueFactory<>("healthPort")
        );

        // Create a column that displays whether monitoring is enabled.
        TableColumn<MoniterApplication, Boolean> monitoringColumn =
                new TableColumn<>("Monitoring Enabled");
        monitoringColumn.setCellValueFactory(
                new PropertyValueFactory<>("monitoringEnabled")
        );

        TableColumn<MoniterApplication, String> currentHealthColumn =
                new TableColumn<>("Current Health");
        currentHealthColumn.setCellValueFactory(cell -> {
            String value = currentHealthByApplicationId.getOrDefault(
                    cell.getValue().getId(),
                    "UNKNOWN"
            );
            return new ReadOnlyStringWrapper(value);
        });

        TableColumn<MoniterApplication, String> lastHealthCheckColumn =
                new TableColumn<>("Last Checked");
        lastHealthCheckColumn.setCellValueFactory(cell -> {
            HealthCheck latest = latestHealthByApplication.get(
                    cell.getValue().getId()
            );
            String value = latest == null
                    ? "—"
                    : latest.getCheckedAt().toString();
            return new ReadOnlyStringWrapper(value);
        });
        
        
        //log columns

                TableColumn<LogRecord, Number> logIdColumn =
                new TableColumn<>("Log ID");
        logIdColumn.setCellValueFactory(
                new PropertyValueFactory<>("id")
        );

        TableColumn<LogRecord, Number> appIdColumn =
                new TableColumn<>("Application ID");
        appIdColumn.setCellValueFactory(
                new PropertyValueFactory<>("applicationId")
        );

        TableColumn<LogRecord, String> eventTimeColumn =
                new TableColumn<>("Event Time");
        eventTimeColumn.setCellValueFactory(
                new PropertyValueFactory<>("eventTimestamp")
        );

        TableColumn<LogRecord, String> receiptTimeColumn =
                new TableColumn<>("Received Time");
        receiptTimeColumn.setCellValueFactory(
                new PropertyValueFactory<>("receiptTimestamp")
        );

        TableColumn<LogRecord, String> severityColumn =
                new TableColumn<>("Severity");
        severityColumn.setCellValueFactory(
                new PropertyValueFactory<>("severity")
        );

        TableColumn<LogRecord, String> messageColumn =
                new TableColumn<>("Message");
        messageColumn.setCellValueFactory(
                new PropertyValueFactory<>("message")
        );

        logsTable.getColumns().addAll(
                logIdColumn,
                appIdColumn,
                eventTimeColumn,
                receiptTimeColumn,
                severityColumn,
                messageColumn
        );

        TableColumn<HealthCheck, Number> healthAppIdColumn =
                new TableColumn<>("Application ID");
        healthAppIdColumn.setCellValueFactory(
                new PropertyValueFactory<>("applicationId")
        );

        TableColumn<HealthCheck, Timestamp> checkedAtColumn =
                new TableColumn<>("Checked At");
        checkedAtColumn.setCellValueFactory(
                new PropertyValueFactory<>("checkedAt")
        );

        TableColumn<HealthCheck, HealthOutcome> outcomeColumn =
                new TableColumn<>("Outcome");
        outcomeColumn.setCellValueFactory(
                new PropertyValueFactory<>("outcome")
        );

        TableColumn<HealthCheck, Long> elapsedColumn =
                new TableColumn<>("Elapsed Ms");
        elapsedColumn.setCellValueFactory(
                new PropertyValueFactory<>("elapsedMs")
        );

        TableColumn<HealthCheck, String> failureReasonColumn =
                new TableColumn<>("Failure Reason");
        failureReasonColumn.setCellValueFactory(
                new PropertyValueFactory<>("failureReason")
        );

        healthChecksTable.getColumns().addAll(
                healthAppIdColumn,
                checkedAtColumn,
                outcomeColumn,
                elapsedColumn,
                failureReasonColumn
        );
        //setRowFactory tells the table how to create each row
        logsTable.setRowFactory(table -> {
    TableRow<LogRecord> row = new TableRow<>();

    row.setOnMouseClicked(event -> {
        if (event.getClickCount() == 2 && !row.isEmpty()) {
            //row.getItem() gets that row’s LogRecord
            showLogDetails(row.getItem());
        }
    });

    return row;
});

        // Add all five columns to the applications table.
        applicationsTable.getColumns().addAll(
                serviceIdColumn,
                nameColumn,
                hostColumn,
                healthPortColumn,
                monitoringColumn,
                currentHealthColumn,
                lastHealthCheckColumn
        );

        Label title = new Label("Registered Applications");

        // When clicked, the Refresh button loads the rows again from MySQL.
        refreshButton.setOnAction(event -> refreshAll());

        // When clicked, open the form with empty fields for a new application.
        addButton.setOnAction(event -> showApplicationDialog(null));

        // When clicked, get the row currently selected in the table.
        editButton.setOnAction(event -> {
            MoniterApplication selected =
                    applicationsTable.getSelectionModel().getSelectedItem();

            // If no row is selected, show an error message.
            if (selected == null) {
                showError("Select an application to edit.");
                return;
            }

            // Open the form with this application's current values.
            showApplicationDialog(selected);
        });

        // HBox places its children next to each other in one horizontal row.
        HBox topBar = new HBox(
                12,
                title,
                refreshButton,
                addButton,
                editButton
        );
        topBar.setPadding(new Insets(15));

            BorderPane applicationsScreen = new BorderPane();
            applicationsScreen.setTop(topBar);
            applicationsScreen.setCenter(applicationsTable);

            Label logsTitle = new Label("Stored Logs");
            logsRefreshButton.setOnAction(event -> refreshAll());

            HBox logsTopBar = new HBox(12, logsTitle, logsRefreshButton);
            logsTopBar.setPadding(new Insets(15));

            BorderPane logsScreen = new BorderPane();
            logsScreen.setTop(logsTopBar);
            logsScreen.setCenter(logsTable);

            Tab applicationsTab = new Tab("Applications", applicationsScreen);
            Tab logsTab = new Tab("Logs", logsScreen);
            Tab healthChecksTab = new Tab(
                    "Health Checks",
                    healthChecksTable
            );
            
            configureLogFilters(logsScreen, logsTopBar);

            applicationsTab.setClosable(false);
            logsTab.setClosable(false);
            healthChecksTab.setClosable(false);

            TabPane tabs = new TabPane(
                    applicationsTab,
                    logsTab,
                    healthChecksTab
            );

            stage.setTitle("ServiceWatch");
            stage.setScene(new Scene(tabs, 1000, 500));
            stage.show();

            Thread collectorThread = new Thread(() -> {
                try {
                    logCollector.listen(9000, 5000);
                } catch (IOException e) {
                    Platform.runLater(() ->
                            showError("Could not start the log collector: "
                                    + e.getMessage())
                    );
                }
            });
            collectorThread.setDaemon(true);
            collectorThread.start();

            healthCheckService.startMonitoring(
                    30_000,
                    2_000,
                    2_000
            );

            Timeline autoRefresh = new Timeline(
                    new KeyFrame(Duration.seconds(30), event -> refreshAll())
            );
            autoRefresh.setCycleCount(Timeline.INDEFINITE);
            stage.setOnHidden(event -> {
                autoRefresh.stop();
                healthCheckService.stopMonitoring();
                try {
                    logCollector.stop();
                } catch (IOException e) {
                    System.err.println("Could not stop the log collector: "
                            + e.getMessage());
                }
            });
            autoRefresh.play();

            loadApplications();
            applyLogFilters();
            loadHealthChecks();
    }

    // Read the application rows from MySQL and put them in the table.
    private void refreshAll() {
        loadApplications();
        applyLogFilters();
        loadHealthChecks();
    }

    private void loadApplications() {
        refreshButton.setDisable(true);

        // Task runs the database query in a background thread.
        Task<List<MoniterApplication>> loadTask =
                new Task<>() {
                    @Override
                    protected List<MoniterApplication> call()
                            throws SQLException {
                        return applicationRepository.findAll();
                    }
                };

        // JavaFX runs this after the task succeeds.
        loadTask.setOnSucceeded(event -> {
            applicationsTable.getItems().setAll(loadTask.getValue());
            refreshButton.setDisable(false);
        });

        // JavaFX runs this if the database query fails.
        loadTask.setOnFailed(event -> {
            refreshButton.setDisable(false);

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Database Error");
            alert.setHeaderText("Could not load applications");
            alert.setContentText(loadTask.getException().getMessage());
            alert.showAndWait();
        });

        // Start the task on a background thread so the window stays responsive.
        Thread loadThread = new Thread(loadTask);
        loadThread.setDaemon(true);
        loadThread.start();
    }

    private void loadHealthChecks() {
        Task<List<HealthCheck>> loadTask = new Task<>() {
            @Override
            protected List<HealthCheck> call() throws SQLException {
                return healthCheckRepository.findAll();
            }
        };

        loadTask.setOnSucceeded(event -> {
            List<HealthCheck> healthChecks = loadTask.getValue();
            healthChecksTable.getItems().setAll(healthChecks);

            latestHealthByApplication.clear();
            currentHealthByApplicationId.clear();
            for (HealthCheck healthCheck : healthChecks) {
                latestHealthByApplication.putIfAbsent(
                        healthCheck.getApplicationId(),
                        healthCheck
                );
                currentHealthByApplicationId.putIfAbsent(
                        healthCheck.getApplicationId(),
                        healthCheck.getOutcome().name()
                );
            }

            applicationsTable.refresh();
        });

        loadTask.setOnFailed(event -> showError(
                "Could not load health checks: "
                + loadTask.getException().getMessage()
        ));

        Thread loadThread = new Thread(loadTask);
        loadThread.setDaemon(true);
        loadThread.start();
    }
    
    
   //load logs
    
    
    private void loadLogs() {
    logsRefreshButton.setDisable(true);

    Task<List<LogRecord>> loadTask = new Task<>() {
        @Override
        protected List<LogRecord> call() throws SQLException {
            return logRepository.findAll();
        }
    };

    loadTask.setOnSucceeded(event -> {
        logsTable.getItems().setAll(loadTask.getValue());
        logsRefreshButton.setDisable(false);
    });

    loadTask.setOnFailed(event -> {
        logsRefreshButton.setDisable(false);
        showError(
                "Could not load logs: "
                + loadTask.getException().getMessage()
        );
    });

    Thread loadThread = new Thread(loadTask);
    loadThread.setDaemon(true);
    loadThread.start();
}

    // Show the form for adding or editing an application.
    // existing is null when adding, and contains the row when editing.
    
    
    //two ways to trigger showApplicationDialog(null)-> add button passes null(open a white form to add since no application ) or showApplicationDialog(selected);->edit button passes the selected app(opens an edit form)
    //when we click save the function makes monitorapplication object and call the save method
    private void showApplicationDialog(MoniterApplication existing) {
        //if existing  parameter is null then the add button is selected so true
        boolean adding = existing == null;
//create a small dialog window and the ButtonType means which button is selected
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(adding ? "Register Application" : "Edit Application");
        dialog.setHeaderText(
                adding ? "Enter the application details"
                       : "Update the application details"
        );

        // Add Save and Cancel buttons to the dialog.
        //saveButton stores the identity to know if clicked
        ButtonType saveButton =
                new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(
                saveButton,
                ButtonType.CANCEL
        );

        // For a new application, fields start empty.
        // For editing, fields start with the selected application's values.
        TextField serviceIdField = new TextField(
                adding ? "" : existing.getServiceId()
        );
        TextField nameField = new TextField(
                adding ? "" : existing.getName()
        );
        TextField hostField = new TextField(
                adding ? "localhost" : existing.getHost()
        );
        //health port is stored as number so parse to string to display
        TextField healthPortField = new TextField(
                adding ? "" : String.valueOf(existing.getHealthPort())
        );

        CheckBox monitoringEnabledBox =
                new CheckBox("Monitoring enabled");

        // New applications start with monitoring enabled.
        // Editing uses the saved setting.
        monitoringEnabledBox.setSelected(
                adding || existing.isMonitoringEnabled()
        );

        // Do not let the user change an application's ID while editing it.
        serviceIdField.setDisable(!adding);

        // GridPane places labels and fields into rows and columns.
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(10);
        form.setPadding(new Insets(15));

        form.addRow(0, new Label("Service ID:"), serviceIdField);
        form.addRow(1, new Label("Name:"), nameField);
        form.addRow(2, new Label("Host:"), hostField);
        form.addRow(3, new Label("Health port:"), healthPortField);
        form.add(monitoringEnabledBox, 1, 4);

        dialog.getDialogPane().setContent(form);

        // showAndWait displays the form and waits for Save or Cancel.
        dialog.showAndWait().ifPresent(button -> {
            // If the user clicked Cancel, stop here either save or cancel
            if (button != saveButton) {
                return;
            }

            // trim() removes spaces from the beginning and end of the input.
            String serviceId = serviceIdField.getText().trim();
            String name = nameField.getText().trim();
            String host = hostField.getText().trim();
            String healthPortText = healthPortField.getText().trim();

            // Required text fields cannot be blank.
            if (serviceId.isEmpty() || name.isEmpty() || host.isEmpty()
                    || healthPortText.isEmpty()) {
                showError(
                        "Fill in the service ID, name, host, and health port."
                );
                return;
            }

            // Convert the health port from text to an integer.
            int healthPort;
            try {
                //if user entered string parse to integer
                healthPort = Integer.parseInt(healthPortText);

                if (healthPort < 1 || healthPort > 65535) {
                    showError("The health port must be between 1 and 65535.");
                    return;
                }
            } catch (NumberFormatException e) {
                showError("The health port must be a whole number.");
                return;
            }

            // MySQL creates the ID for a new row.
            // When editing, keep the existing database ID.
            long id = adding ? 0 : existing.getId();

            // Create the object that will be inserted or used to update the row.
            MoniterApplication application = new MoniterApplication(
                    id,
                    serviceId,
                    name,
                    host,
                    healthPort,
                    //isSelected get checkbox if checked
                    monitoringEnabledBox.isSelected()
            );

            saveApplication(application, adding);
        });
    }

    // Save a new application or update an existing one in MySQL.
    private void saveApplication(
            MoniterApplication application,
            boolean adding
    ) {
        addButton.setDisable(true);
        editButton.setDisable(true);

        // The database operation runs in a background task.
        Task<Void> saveTask = new Task<>() {
            @Override
            protected Void call() throws SQLException {
                if (adding) {
                    applicationRepository.insert(application);
                } else {
                    applicationRepository.update(application);
                }

                // Void means this task does not need to return a value.
                return null;
            }
        };

        // After saving, enable the buttons and reload the table.
        saveTask.setOnSucceeded(event -> {
            addButton.setDisable(false);
            editButton.setDisable(false);
            loadApplications();
        });

        // If the save fails, show the error and enable the buttons again.
        saveTask.setOnFailed(event -> {
            addButton.setDisable(false);
            editButton.setDisable(false);
            showError(saveTask.getException().getMessage());
        });

        Thread saveThread = new Thread(saveTask);
        saveThread.setDaemon(true);
        saveThread.start();
    }

    // Show an error dialog with the supplied message.
    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("ServiceWatch");
        alert.setHeaderText("Could not complete the action");
        alert.setContentText(message);
        alert.showAndWait();
    }
    
    
    private void showLogDetails(LogRecord log) {
    Alert alert = new Alert(Alert.AlertType.INFORMATION);
    alert.setTitle("Log Details");
    alert.setHeaderText("Log ID: " + log.getId());

    String details =
            "Application ID: " + log.getApplicationId()
            + "\nEvent time: " + log.getEventTimestamp()
            + "\nReceived time: " + log.getReceiptTimestamp()
            + "\nSeverity: " + log.getSeverity()
            + "\nMessage: " + log.getMessage();

    alert.setContentText(details);
    alert.showAndWait();
}
    
    //parameter area that holds the filter and log table 
    private void configureLogFilters(BorderPane logsPane, HBox logsTopBar) {
   //applictaionFilter is a comboBox and the application dropdown contains application objects 
   //so this  converter tells javafx how to use each object
    applicationFilter.setConverter(new StringConverter<>() {
        @Override
        //turns application object into text for dropdown
        public String toString(MoniterApplication application) {
            if (application == null) {
                return "";
            }

            return application.getName()
                    + " (" + application.getServiceId() + ")";
        }

        @Override
        //javafx require it but we are not using it so return null
        public MoniterApplication fromString(String text) {
            return null;
        }
    });
    //if not filter selected then search for all applications
    applicationFilter.setPromptText("All applications");
//add all severity enums to dropdown
    severityFilter.getItems().setAll(Severity.values());
    //if no severity included search will include all
    severityFilter.setPromptText("All severities");
    fromDateFilter.setPromptText("From date");
    toDateFilter.setPromptText("To date");
    messageFilter.setPromptText("Message contains...");

    //when user click apply filter
    applyLogFiltersButton.setOnAction(event -> applyLogFilters());

    //create horizontal row containing all filters
    HBox filterBar = new HBox(
            10,
            applicationFilter,
            severityFilter,
            fromDateFilter,
            toDateFilter,
            messageFilter,
            applyLogFiltersButton
    );

    filterBar.setPadding(new Insets(10));
    VBox topArea = new VBox(
            8,
            logsTopBar,
            filterBar,
            logSummaryLabel,
            lastRefreshLabel
    );
    logsPane.setTop(topArea);
    //at the center the log table
    logsPane.setCenter(logsTable);

    //load from database to appear in application dropdown
    loadApplicationFilterChoices();
}

//method to read the choices the user made
private void applyLogFilters() {
   //start with searching all applications since nothing selected
    Long applicationId = null;
   //get the selected application in the dropdown
    MoniterApplication selectedApplication =
            applicationFilter.getValue();

    if (selectedApplication != null) {
        //if application selected get its id so repository uses it to search logs related to specific application
        applicationId = selectedApplication.getId();
    }
   //get severity selected if no one then search for all
    Severity selectedSeverity = severityFilter.getValue();
    //select dates 
    LocalDate fromDate = fromDateFilter.getValue();
    LocalDate toDate = toDateFilter.getValue();

    // check that the to date is after the from date and not empty 
    //if faile then show alert and stop 
    if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setHeaderText("Invalid date range");
        alert.setContentText(
                "The From date must be before or equal to the To date."
        );
        alert.showAndWait();
        return;
    }
//start with  no timestamp 
    Timestamp from = null;
//if user choosed then convert to timestamp
    if (fromDate != null) {
        from = Timestamp.valueOf(fromDate.atStartOfDay());
    }

    Timestamp toExclusive = null;
//if user choosed ending date choose the begining of day as limit 
//if the ending date is November 30, the limit becomes December 1 at midnight
    if (toDate != null) {
        toExclusive = Timestamp.valueOf(
                toDate.plusDays(1).atStartOfDay()
        );
    }
//get what user enterd in message then create the object
    String messageText = messageFilter.getText();

    loadFilteredLogs(
            applicationId,
            selectedSeverity,
            from,
            toExclusive,
            messageText
    );
}

//method to load applications for the application dropdown 
private void loadApplicationFilterChoices() {

    Task<List<MoniterApplication>> loadTask = new Task<>() {
        @Override
        protected List<MoniterApplication> call()
                throws SQLException {
            return applicationRepository.findAll();
        }
    };
    //put the returned applications  into the dropdown 
    loadTask.setOnSucceeded(event ->
            applicationFilter.getItems().setAll(loadTask.getValue())
    );

    loadTask.setOnFailed(event -> {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText("Could not load applications");
        alert.setContentText(loadTask.getException().getMessage());
        alert.showAndWait();
    });
//Create a thread for the task, mark it as a background thread, and start it.
    Thread loadThread = new Thread(loadTask);
    loadThread.setDaemon(true);
    loadThread.start();
}

// Load matching rows, then ask MySQL for counts using the same filters.
private void loadFilteredLogs(
        Long applicationId,
        Severity severity,
        Timestamp from,
        Timestamp toExclusive,
        String messageText
) {
    applyLogFiltersButton.setDisable(true);

    Task<List<LogRecord>> logsTask = new Task<>() {
        @Override
        protected List<LogRecord> call() throws SQLException {
            return logRepository.findFiltered(
                    applicationId,
                    severity,
                    from,
                    toExclusive,
                    messageText
            );
        }
    };

    logsTask.setOnSucceeded(event -> {
        List<LogRecord> matchingLogs = logsTask.getValue();
        logsTable.getItems().setAll(matchingLogs);

        Task<Map<Severity, Long>> countsTask = new Task<>() {
            @Override
            protected Map<Severity, Long> call() throws SQLException {
                return logRepository.countBySeverity(
                        applicationId,
                        severity,
                        from,
                        toExclusive,
                        messageText
                );
            }
        };

        countsTask.setOnSucceeded(countEvent -> {
            Map<Severity, Long> counts = countsTask.getValue();
            long total = 0;
            for (Long count : counts.values()) {
                total += count;
            }

            logSummaryLabel.setText(
                    "Matching logs: " + total
                    + " | DEBUG: " + counts.get(Severity.DEBUG)
                    + " | INFO: " + counts.get(Severity.INFO)
                    + " | WARN: " + counts.get(Severity.WARN)
                    + " | ERROR: " + counts.get(Severity.ERROR)
            );
            String refreshTime = LocalDateTime.now().format(
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            );
            lastRefreshLabel.setText("Last refreshed: " + refreshTime);
            applyLogFiltersButton.setDisable(false);
        });

        countsTask.setOnFailed(countEvent -> {
            applyLogFiltersButton.setDisable(false);
            showError(
                    "Could not load summary counts: "
                    + countsTask.getException().getMessage()
            );
        });

        Thread countsThread = new Thread(countsTask);
        countsThread.setDaemon(true);
        countsThread.start();
    });

    logsTask.setOnFailed(event -> {
        applyLogFiltersButton.setDisable(false);
        showError(
                "Could not filter logs: "
                + logsTask.getException().getMessage()
        );
    });

    Thread loadThread = new Thread(logsTask);
    loadThread.setDaemon(true);
    loadThread.start();
}

    // Java calls main first, and launch opens the JavaFX application.
    public static void main(String[] args) {
        launch(args);
    }
}
