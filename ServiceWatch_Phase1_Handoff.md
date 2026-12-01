# ServiceWatch - Phase 1 Code Handoff

**Audience:** A developer who has not seen this project before  
**Scope:** Phase 1, the central ServiceWatch monitor only  
**Prepared:** 30 November 2026

> Read this together with the project source. Paths in this guide are relative to the project root. The assignment brief is `OOP2_ServiceWatch_Project.pdf`.

## 1. What the project is

ServiceWatch is the central Java desktop program in a larger monitoring project. It registers applications, receives their log messages, saves logs and health-check results in MySQL, and presents them in a JavaFX window.

The intended full project has three processes:

1. **ServiceWatch** - this project; owns the database connection, TCP log collector, health checker, and monitoring UI.
2. **Sales application** - a future separate program that sends logs and answers health checks.
3. **Stock application** - another future separate program that sends logs and answers health checks.

Only ServiceWatch connects directly to MySQL. The other applications are meant to communicate with it over TCP using one JSON object per UTF-8 line.

## 2. Phase 1 status: implemented is not the same as verified

The central-system features described below are present in the source: database access, application registration/editing, log collection and filtering, summary counts, health checks, history display, periodic refresh, and shutdown hooks. The SQL setup script is also present.

**The Phase 1 checkpoint in the PDF is not yet evidenced as passed.** The project still needs independent TCP test programs and recorded end-to-end results. In particular, there is no completed Sales/Stock SDK or responder in this repository. Do not tell the next teammate that Phase 1 was verified until the tests in [Section 12](#12-finish-phase-1-before-starting-phase-2) have been run and their results recorded.

Phase 2 (the reusable SDK and the Sales and Stock apps) is outside the work completed here. The PDF says to start that phase only after the central system passes its checkpoint.

## 3. How the parts fit together

```mermaid
flowchart LR
    UI[JavaFX ServiceWatch UI]
    AR[ApplicationRepository]
    LR[LogRepository]
    HR[HealthCheckRepository]
    DB[DataBaseConnection]
    MYSQL[(MySQL servicewatch database)]
    COL[LogCollector listening on TCP 9000]
    HC[HealthCheckService scheduled worker]
    CLIENT[Future SDK / test sender]
    RESP[Future health responder / test server]

    UI --> AR --> DB --> MYSQL
    UI --> LR --> DB
    UI --> HR --> DB
    CLIENT -->|LOG line| COL
    COL --> AR
    COL --> LR
    COL -->|ACK or ERROR line| CLIENT
    HC --> AR
    HC -->|PING| RESP
    RESP -->|PONG with serviceId| HC
    HC --> HR
```

The TCP roles are opposite for the two features:

- For **logging**, ServiceWatch listens on port `9000`; a sender connects to ServiceWatch.
- For **health checks**, ServiceWatch connects to each registered application's host and health port; that application must listen and answer PING with PONG.

## 4. Build and local setup

### Requirements recorded in the project

- Java and Maven. `pom.xml` currently sets the compiler release to Java 26.
- MySQL, with the MySQL Connector/J dependency declared in Maven.
- JavaFX Controls, used for the desktop interface.
- Gson, used to turn protocol objects into and from JSON.
- TCP port `9000` available for the ServiceWatch log collector.

Dependency versions currently declared in `pom.xml` are MySQL Connector/J `9.1.0`, Gson `2.15.0`, JavaFX Controls `27.0.1`, and the JavaFX Maven plugin `0.0.8`.

### Recreate the database

The repeatable schema is `database/setup.sql`. Run it with a MySQL client or paste it into MySQL Workbench. For a command-line installation, an example is:

```powershell
mysql -u root -p < database/setup.sql
```

This creates the `servicewatch` database and its three tables; it does **not** add application rows. The application database connection is currently configured in `src/main/java/com/mycompany/servicewatch/database/DataBaseConnection.java` and points to `localhost:3306/servicewatch`. Its username and password are currently in source code. Set credentials appropriate for the receiving developer's machine before running, and do not copy local credentials into a handoff or commit them.

The Maven JavaFX plugin is configured for `com.mycompany.servicewatch.ServiceWatch`. A typical launch command from the project root is:

```powershell
mvn javafx:run
```

This command has not been verified as part of the Phase 1 checkpoint. It also requires the selected JDK, Maven, MySQL service, and JavaFX environment to be installed and configured correctly.

### First UI setup

Start ServiceWatch, then use **Add Application** to register a process before it sends logs. The service ID is its stable protocol identity, for example `sales` or `stock`. The health port must be the port where that process will answer PING. Monitoring is enabled by default, but can be switched off in the edit dialog.

The health monitor starts immediately. Until a responder is listening at a registered host and port, a check will normally be saved as DOWN. The Applications table shows UNKNOWN only when no saved health check exists yet.

## 5. Packages and classes

### `model` - data carried between UI, services, and repositories

| Class | Purpose |
|---|---|
| `MoniterApplication` | One registered process: database ID, stable `serviceId`, display name, host, health port, and monitoring-enabled flag. The spelling `Moniter` is the existing class name; keep it consistent unless you intentionally rename all references. |
| `LogRecord` | One stored log: log ID, internal application ID, event time, receipt time, severity, and text. |
| `Severity` | The four accepted log levels: `DEBUG`, `INFO`, `WARN`, and `ERROR`. |
| `HealthCheck` | One saved health result: check ID, application ID, check time, `HealthOutcome`, elapsed milliseconds, and optional failure reason. |
| `HealthOutcome` | Health states `UNKNOWN`, `UP`, and `DOWN`. UNKNOWN is used by the UI before the first result; successful checks save UP and unsuccessful network/protocol checks save DOWN. |

These model classes use fields, constructors, and getter methods. They do not open sockets or access the database.

### `protocol` - JSON message format

| Class | Main methods / role |
|---|---|
| `MessageType` | Enum of `LOG`, `ACK`, `ERROR`, `PING`, and `PONG`. |
| `ProtocolMessage` | Plain object with `type`, `serviceId`, `timestamp`, `severity`, and `message`, plus getters and setters. A field is unused for some message types. |
| `ProtocolJson` | `toJson(ProtocolMessage)` serializes a message; `fromJson(String)` parses one and rejects missing/unknown message types with `JsonSyntaxException`. Gson is configured for strict JSON syntax. |

The protocol is one UTF-8 JSON line per connection. The client sends one request, reads one response, and closes the connection.

Example log request:

```json
{"type":"LOG","serviceId":"sales","timestamp":"2026-11-01T10:00:00Z","severity":"INFO","message":"Sale completed"}
```

Successful log response:

```json
{"type":"ACK"}
```

Error response:

```json
{"type":"ERROR","message":"Unknown serviceId: unknown-app"}
```

Health request and expected response:

```json
{"type":"PING"}
{"type":"PONG","serviceId":"sales"}
```

### `database` - JDBC connection

| Class | Main method / role |
|---|---|
| `DataBaseConnection` | `getConnection()` opens a JDBC connection to the configured local MySQL database. Repositories use this central helper. |
| `DatabaseReadTest` | A small `main` program that selects and prints application rows. It is a database read helper, not an automated test suite and not a TCP integration test. |

### `repository` - SQL operations

Repositories keep SQL out of most UI and protocol code. They use `PreparedStatement`, read rows using `ResultSet`, and close JDBC resources with try-with-resources.

**`ApplicationRepository`**

- `findAll()` loads registered applications ordered by ID.
- `insert(application)` saves a new row and returns its generated ID.
- `findByServiceId(serviceId)` resolves the sender's stable ID to the internal application record; the collector uses this lookup.
- `update(application)` changes name, host, health port, and monitoring flag. The service ID stays fixed on edit.

**`LogRepository`**

- `insert(log)` inserts a log and returns the generated log ID.
- `findAll()` loads all logs, newest event time first. This remains available as an unfiltered query.
- `findFiltered(applicationId, severity, from, toExclusive, messageText)` dynamically adds selected filters and returns matching rows.
- `countBySeverity(...)` applies the same filter parameters and runs a grouped MySQL count. It initializes all severity values to zero, so missing groups display as zero.

Date filtering in the UI converts the chosen end date to midnight at the start of the following day. The SQL uses `< toExclusive`, so the selected end date is included in full. Message matching is a case-insensitive substring search using SQL `LIKE`.

**`HealthCheckRepository`**

- `insert(check)` writes one result and returns its generated ID.
- `findLatestForApplication(applicationId)` loads one app's newest result.
- `findAll()` loads health history newest first; `ServiceWatch` uses this ordering to find the current status.
- The current file also has an `update(MoniterApplication)` method that runs an UPDATE against the `applications` table. It is misplaced in this repository and duplicates `ApplicationRepository.update`; it is not used by the current UI flow and should be moved or removed during cleanup.

### `server` - incoming log connections

**`LogCollector`** listens for log senders and processes accepted connections on a fixed pool of two worker threads.

- `listen(port, readTimeoutMs)` opens a `ServerSocket`, repeatedly accepts clients, and submits each client to a worker.
- `handleClient(client, readTimeoutMs)` sets the socket read timeout; parses the request; requires LOG; validates service ID, timestamp, severity, and nonblank message; looks up the registered app; saves a `LogRecord`; then sends ACK after `insert` returns. Invalid messages and database errors get ERROR responses where the socket can still be used.
- `readMessage(socket)` reads one UTF-8 JSON line and parses it.
- `sendResponse(socket, response)` serializes one response, writes a newline, and flushes it.
- `sendError(socket, reason)` builds an ERROR message and sends it through `sendResponse`.
- `stop()` closes the listening socket so `accept()` unblocks. The listener loop exits and shuts down its worker executor. A stop flag also covers shutdown arriving just before the listener socket is assigned.

The client socket is closed after handling. Closing the listener does not close the database; each repository operation owns and closes its own JDBC resources.

### `service` - outgoing health checks

**`HealthCheckService`** checks applications and persists the result.

- `checkAndSave(application, connectionTimeoutMs, readTimeoutMs)` opens a socket to the app's host/health port; sends PING; reads a JSON line; and requires PONG with the same service ID. A correct reply is UP. A connection/read error, invalid JSON, no reply, wrong message type, or wrong service ID is DOWN with a reason. It measures the network operation in milliseconds and inserts a `HealthCheck`. A database insert failure is still thrown as `SQLException`.
- `startMonitoring(intervalMs, connectionTimeoutMs, readTimeoutMs)` validates that the interval is positive and schedules a single worker using fixed delay, starting immediately. After each completed pass, the worker waits `intervalMs` before its next pass.
- `checkEnabledApplications(...)` loads applications, skips those with monitoring disabled, then checks enabled ones sequentially. SQL failures are written to stderr.
- `stopMonitoring()` calls `shutdownNow()` on the scheduler.

Current values are set in `ServiceWatch.start`: 30,000 ms between passes, 2,000 ms to connect, and 2,000 ms to read. These are constants in the startup code rather than settings in the UI.

### `ServiceWatch` - JavaFX window and coordination

`ServiceWatch` extends JavaFX `Application`. `start(Stage)` creates the Applications, Logs, and Health Checks tabs; wires buttons and filters; displays the window; starts the collector and health monitor; starts the 30-second UI refresh timeline; and triggers initial loads. `main(args)` calls JavaFX `launch(args)`.

Important fields include the three repositories/services, three tables, the maps holding latest health per application, log filter controls, the log summary label, and the last-refresh label.

| Method | What it does |
|---|---|
| `refreshAll()` | Reloads applications, reapplies the current log filters, and reloads health history. Used by manual and timed refresh. |
| `loadApplications()` | Runs `ApplicationRepository.findAll()` in a JavaFX `Task` on a background thread and updates the applications table on success. |
| `loadHealthChecks()` | Runs `HealthCheckRepository.findAll()` in a background task; fills the history table; builds latest-health maps from the newest-first list; refreshes application cells. Apps without a saved result show UNKNOWN. |
| `loadLogs()` | Unfiltered log-loading task using `LogRepository.findAll()`. It remains in the class, but startup and refresh use the current-filter path so chosen filters are preserved. |
| `showApplicationDialog(existing)` | Opens the add/edit form. Existing service IDs are disabled while editing. Required fields are checked, and health port must be an integer from 1 to 65535. |
| `saveApplication(application, adding)` | Inserts or updates in a background task; reenables buttons and reloads applications on success. Duplicate IDs or database errors are shown to the user. |
| `showError(message)` | Displays a JavaFX error alert. |
| `showLogDetails(log)` | Displays the selected log's fields in an information alert. A double-click on a log table row calls it. |
| `configureLogFilters(logsPane, logsTopBar)` | Sets dropdown formatting and prompts, connects Apply Filters, lays out the title bar, filter bar, summary and refresh time, then loads application choices. |
| `applyLogFilters()` | Reads selected controls, validates the date range, converts dates to timestamps, and calls `loadFilteredLogs`. |
| `loadApplicationFilterChoices()` | Loads registered applications for the application filter dropdown in a background task. |
| `loadFilteredLogs(...)` | First loads matching rows. Once that succeeds, starts another background task to ask MySQL for severity counts with identical filters. Updates the summary and last-refresh time when counts succeed. |

All database tasks run outside the JavaFX UI thread. Task success/failure handlers update controls and tables on the JavaFX application thread. The log-filter summary appears below the filters. The Logs refresh button and Applications refresh button both call `refreshAll()`. The timeline calls it every 30 seconds. Closing the window stops the timeline, health scheduler, and log collector.

## 6. Database shape

`database/setup.sql` creates these tables:

| Table | Important fields | Relationship |
|---|---|---|
| `applications` | `id`, unique `service_id`, `name`, `host`, `health_port`, `monitoring_enabled` | Parent table for logs and health checks. |
| `logs` | `id`, `application_id`, `event_timestamp`, `receipt_timestamp`, `severity`, `message` | `application_id` references `applications.id`. Event time is supplied by the sender; receipt time is assigned by ServiceWatch. |
| `health_checks` | `id`, `application_id`, `checked_at`, `outcome`, `elapsed_ms`, `failure_reason` | `application_id` references `applications.id`. |

Primary keys are auto-incrementing BIGINTs. `service_id` is unique and is the external identity shared with senders/responders. The database ID is an internal relationship key. The setup script creates structure only; it is safe to rerun but does not seed applications.

## 7. Feature walkthrough: how the implementation works

### A log goes from sender to table

1. A sender connects to the ServiceWatch collector on port 9000 and writes a UTF-8 JSON LOG line plus newline.
2. `LogCollector.listen` accepts the socket; a worker runs `handleClient`.
3. `ProtocolJson.fromJson` creates a `ProtocolMessage`. The collector checks type, registered `serviceId`, timestamp, severity, and message.
4. `ApplicationRepository.findByServiceId` finds the internal database ID.
5. `LogRepository.insert` stores the event and receipt timestamps and other log fields.
6. After the insert succeeds, the collector writes ACK; errors are returned as ERROR when possible.
7. The Logs tab queries MySQL in a background Task and shows rows, including the matching filtered set.

### Filters and counts stay consistent

The UI translates selected application, severity, date range, and message text into method arguments. Both `findFiltered` and `countBySeverity` build SQL from the same arguments, so the rows and summary refer to the same criteria. The count query groups in MySQL by severity. The UI totals the returned severity counts and shows DEBUG, INFO, WARN, and ERROR counts.

### Health goes from ServiceWatch to an app and back

1. The scheduled worker reloads the application list and skips disabled entries.
2. For each enabled application, `checkAndSave` connects to its host/health port with the configured timeout.
3. It sends PING as one JSON line and waits for one response line with a separate read timeout.
4. A matching PONG produces UP. Missing, malformed, or mismatched replies and socket failures produce DOWN.
5. The result is inserted in `health_checks` with check time, elapsed time, and failure reason.
6. The UI reloads the ordered history; the first saved result for each application is used for current health. If there is no result, the map has no entry and the cell displays UNKNOWN.

### Refresh and shutdown

The UI timeline calls `refreshAll()` every 30 seconds. The current filter control values remain unchanged, and `applyLogFilters()` reads those same values again. Last refresh time is updated after the log rows and counts load successfully. On close, `ServiceWatch` stops the timeline, stops the health scheduler, and closes the collector listening socket.

## 8. Thread and socket responsibilities

| Work | Where it runs |
|---|---|
| JavaFX controls and UI handlers | JavaFX application thread. |
| Application/log/health database table loads | Individual JavaFX `Task`s on daemon threads; UI handlers apply completed results. |
| Log listening | `LogCollector.listen` runs on a daemon thread created in `ServiceWatch.start`. |
| Accepted log connections | Fixed pool of two worker threads in `LogCollector`. |
| Periodic health checks | One `ScheduledExecutorService` worker; enabled applications are checked sequentially. |
| UI auto-refresh | JavaFX `Timeline` every 30 seconds. |

The collector listener is inbound. The health checker is outbound. Each TCP exchange uses a bounded connection/read wait so a silent peer does not block forever.

## 9. What is not included in this Phase 1 code

- The reusable SDK JAR, queue, sender API, and health listener belong to Phase 2 and are not present here.
- The Sales and Stock desktop applications belong to Phase 2 and are not present here.
- No temporary `Socket` log-sender or `ServerSocket` health-responder test program has been completed and recorded in this handoff.
- The current database credentials are stored in `DataBaseConnection.java`; configure them for the new machine and avoid sharing secrets.
- Listener port, health interval, and timeouts are currently selected in `ServiceWatch.start`, not exposed as user-editable settings.
- `HealthCheckRepository` contains the misplaced application `update` method described above.
- Health history is loaded in full, not paged; it will grow as scheduled checks run.

## 10. Suggested way to continue from this codebase

1. Read this handoff and browse the class paths above before changing anything.
2. Install the required JDK/Maven/MySQL setup. Run `database/setup.sql`; configure `DataBaseConnection` for the local MySQL account.
3. Start the UI and register two apps with stable IDs `sales` and `stock`, hosts reachable from ServiceWatch, and health ports the responders will use. The brief suggests `9001` and `9002`; the collector uses `9000`.
4. Complete the independent Phase 1 tests below before coding the SDK. Save exact commands, JSON, and observed results in the project README or another verification note.
5. Only after the central-system checkpoint passes, build Phase 2 as a separate reusable SDK/library and two separate demo applications. Give the next developer the finalized JSON format, IDs, hosts, ports, and timeout values. Both demos should use the same SDK JAR.
6. Phase 3 is the integration demonstration, failure/recovery demonstration, persistence evidence, runnable package, README/integration guide, and short technical report.

## 11. Protocol and settings handoff for the next developer

- Collector: ServiceWatch listens on port `9000` in the current startup code.
- Health check: ServiceWatch initiates a connection to the registered `host` and `health_port`.
- Current health timings: interval 30 seconds; connect timeout 2 seconds; read timeout 2 seconds.
- Current collector socket read timeout: 5 seconds.
- Log request severity must be exactly one of `DEBUG`, `INFO`, `WARN`, `ERROR`.
- Sender `serviceId` must match an application row. Keep it stable; editing the UI intentionally disables that field.
- Every request and response is a JSON object serialized on one UTF-8 line. Write newline and flush; close the client connection after the reply.
- A health responder must return PONG and the same `serviceId` ServiceWatch registered for that process.

## 12. Finish Phase 1 before starting Phase 2

The assignment PDF requires the central system to pass these checks independently of SDK classes:

- [ ] **Valid log:** use a small temporary Java `Socket` sender to send a valid LOG. Confirm the row in MySQL and ACK at the sender.
- [ ] **Invalid log:** test invalid JSON, unsupported type, unknown ID, invalid timestamp/severity, and blank message. Confirm ERROR where a response can be sent and confirm no invalid row was stored.
- [ ] **Health UP:** run a small temporary Java `ServerSocket` responder on a registered health port; answer PING with PONG and the exact registered service ID. Confirm UP appears and persists.
- [ ] **Health DOWN and recovery:** stop the responder; confirm DOWN within the check cycle plus timeouts. Restart it; confirm a new UP record.
- [ ] **UI:** verify application registration/editing, filters combined together, date end-day behavior, log details, and matching totals/severity counts.
- [ ] **Responsiveness:** perform log and health operations while interacting with tabs and refresh controls; confirm the UI remains usable.
- [ ] **Persistence:** restart ServiceWatch and confirm application rows, logs, and health history remain in MySQL and appear again.
- [ ] **Clean shutdown:** close the UI and confirm the collector port is released and scheduled checks stop.
- [ ] **Evidence and handoff:** record the test programs/commands, observed results, and final protocol settings. Confirm the Phase 1 checkpoint before starting SDK development.

## 13. Quiz - check your understanding

Try answering without looking back. Explain the reasoning, not just the class name.

1. What is the difference between an application's external `serviceId` and its internal MySQL `id`? Which one appears in a LOG message?
2. Describe the full path a valid LOG takes from the TCP connection through validation and database insertion to ACK.
3. Why does the collector use a worker pool instead of processing each accepted socket directly in the accept loop?
4. What exact conditions make a log valid, and what does the collector send after invalid data or a database error?
5. Why do `findFiltered` and `countBySeverity` need to receive the same arguments?
6. How does selecting an end date include the entire day while the SQL comparison remains exclusive?
7. Which side starts the health-check TCP connection? What must the other side send back for the status to be UP?
8. What happens when a health reply has the wrong `serviceId`, is malformed, or never arrives?
9. How does the UI decide whether to show UNKNOWN or the latest saved UP/DOWN state?
10. Which work runs on background threads, and which code updates JavaFX controls after a task completes?
11. What does the window-close handler stop, and how does closing the collector's server socket unblock `accept()`?
12. Which Phase 1 tests are still required before the SDK should be started, and what evidence should be handed to the Phase 2 developer?
