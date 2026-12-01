package com.mycompany.servicewatch.server;

import com.mycompany.servicewatch.protocol.ProtocolJson;
import com.mycompany.servicewatch.protocol.ProtocolMessage;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.net.ServerSocket;
import com.google.gson.JsonSyntaxException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.mycompany.servicewatch.model.MoniterApplication;
import com.mycompany.servicewatch.protocol.MessageType;
import com.mycompany.servicewatch.repository.ApplicationRepository;
import java.time.Instant;
import com.mycompany.servicewatch.model.Severity;
import java.sql.SQLException;
import java.sql.Timestamp;
import com.mycompany.servicewatch.model.LogRecord;
import com.mycompany.servicewatch.repository.LogRepository;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;

public class LogCollector {

    private final ApplicationRepository applicationRepository =
            new ApplicationRepository();
    private final LogRepository logRepository =
            new LogRepository();
    private volatile ServerSocket serverSocket;
    private volatile boolean stopRequested;

    public void listen(int port, int readTimeoutMs) throws IOException {
        //create a pool where 2 jobs(connections) can run at the same time
        ExecutorService workers = Executors.newFixedThreadPool(2);

        try (ServerSocket listener = new ServerSocket(port)) {
            serverSocket = listener;
            if (stopRequested) {
                listener.close();
            }
            System.out.println("ServiceWatch is listening on port " + port);

            while (!listener.isClosed()) {
                try {
                    Socket client = listener.accept();
                    workers.execute(() -> handleClient(client, readTimeoutMs));
                } catch (SocketException e) {
                    if (listener.isClosed()) {
                        break;
                    }

                    throw e;
                }
            }
        } finally {
            serverSocket = null;
            workers.shutdown();
        }
    }

    public void stop() throws IOException {
        stopRequested = true;
        ServerSocket currentServer = serverSocket;

        if (currentServer != null) {
            currentServer.close();
        }
    }

    //job to handle one connection
    private void handleClient(Socket client, int readTimeoutMs) {
        //try closes the connection when the try block ends
        try (Socket connection = client) {
            //is the stock or the sales didnt send message for a readTimeoutMs time wait it readTimeoutMs
            connection.setSoTimeout(readTimeoutMs);

            try {
                ProtocolMessage message = readMessage(connection);

                if (message.getType() != MessageType.LOG) {
                    sendError(connection, "Expected a LOG message");
                    return;
                }

                String serviceId = message.getServiceId();
                if (serviceId == null || serviceId.trim().isEmpty()) {
                    sendError(connection, "The log is missing its serviceId");
                    return;
                }

                MoniterApplication application =
                        applicationRepository.findByServiceId(serviceId);

                if (application == null) {
                    sendError(connection, "Unknown serviceId: " + serviceId);
                    return;
                }

                Instant eventTime;

                try {
                    //timesamp is text need to parse its it.
                    eventTime = Instant.parse(message.getTimestamp());
                } catch (RuntimeException e) {
                    sendError(connection, "Invalid log timestamp");
                    return;
                }

                if (message.getSeverity() == null
                        || message.getSeverity().trim().isEmpty()) {
                    sendError(connection, "Log is missing its severity");
                    return;
                }

                if (message.getMessage() == null
                        || message.getMessage().trim().isEmpty()) {
                    sendError(connection, "Log is missing its message");
                    return;
                }

                Severity severity;

                try {
                    //coverts the message like "INFO" to matching enum value and if didnt match throws IllegalArgumentException
                    severity = Severity.valueOf(message.getSeverity().trim());
                } catch (IllegalArgumentException e) {
                    sendError(connection, "Unknown severity: "
                            + message.getSeverity());
                    return;
                }

                //service watch time recieved with the messgae/log
                Timestamp receiptTimestamp = Timestamp.from(Instant.now());

                //message time sent by the application
                Timestamp eventTimestamp = Timestamp.from(eventTime);

                LogRecord log = new LogRecord(
                        0, // MySQL generates the real log ID
                        application.getId(),
                        eventTimestamp,
                        receiptTimestamp,
                        severity,
                        message.getMessage()
                );

                //insert returns the id mysql created so we know which log was saved
                long savedLogId = logRepository.insert(log);

                ProtocolMessage response = new ProtocolMessage();
                response.setType(MessageType.ACK);
                sendResponse(connection, response);

                System.out.println("Saved log " + savedLogId
                        + " from " + serviceId);

            } catch (SQLException e) {
                System.err.println("Could not look up the application or save the log: "
                        + e.getMessage());
                sendError(connection, "Could not save the log");

            } catch (JsonSyntaxException e) {
                System.err.println("Could not parse the JSON message: "
                        + e.getMessage());
                sendError(connection, "Invalid JSON message");

            } catch (IOException e) {
                System.err.println("Could not read the message or send the reply: "
                        + e.getMessage());

                try {
                    sendError(connection, "Could not read the message");
                } catch (IOException replyError) {
                    System.err.println("Could not send the ERROR reply: "
                            + replyError.getMessage());
                }
            }

        } catch (IOException e) {
            System.err.println("Could not handle the client connection: "
                    + e.getMessage());
        }
    }

    private ProtocolMessage readMessage(Socket socket) throws IOException {
        //take the incoming bytes message and convert to readable character
        InputStreamReader textReader = new InputStreamReader(
                socket.getInputStream(),
                StandardCharsets.UTF_8
        );

        //gives us the readline method so we can read a whole line
        BufferedReader reader = new BufferedReader(textReader);
        String line = reader.readLine();

        if (line == null) {
            throw new EOFException(
                    "The client disconnected before sending a message"
            );
        }

        return ProtocolJson.fromJson(line);
    }

    //It converts the response object to JSON, writes one line, and flushes it so it is sent immediately.
    private void sendResponse(Socket socket, ProtocolMessage response)
            throws IOException {

        OutputStreamWriter textWriter = new OutputStreamWriter(
                socket.getOutputStream(),
                StandardCharsets.UTF_8
        );

        BufferedWriter writer = new BufferedWriter(textWriter);
        writer.write(ProtocolJson.toJson(response));
        writer.newLine();
        writer.flush();
    }

    //let invalid logs recieve error replies
    private void sendError(Socket socket, String reason) throws IOException {
        ProtocolMessage response = new ProtocolMessage();
        response.setType(MessageType.ERROR);
        response.setMessage(reason);
        sendResponse(socket, response);
    }
}
//One of your comments in readMessage says the collector still needs to save and reply. It now does both, so that comment is outdated, but I kept it as you requested.
