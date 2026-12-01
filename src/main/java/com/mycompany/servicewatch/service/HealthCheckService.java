package com.mycompany.servicewatch.service;

import com.google.gson.JsonSyntaxException;
import com.mycompany.servicewatch.model.HealthCheck;
import com.mycompany.servicewatch.model.HealthOutcome;
import com.mycompany.servicewatch.model.MoniterApplication;
import com.mycompany.servicewatch.protocol.MessageType;
import com.mycompany.servicewatch.protocol.ProtocolJson;
import com.mycompany.servicewatch.protocol.ProtocolMessage;
import com.mycompany.servicewatch.repository.ApplicationRepository;
import com.mycompany.servicewatch.repository.HealthCheckRepository;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class HealthCheckService {

    private final HealthCheckRepository healthCheckRepository =
            new HealthCheckRepository();
    private final ApplicationRepository applicationRepository =
            new ApplicationRepository();

    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor();

    public HealthCheck checkAndSave(
            MoniterApplication application,
            int connectionTimeoutMs,
            int readTimeoutMs
    ) throws SQLException {

        long startTime = System.nanoTime();
        HealthOutcome outcome = HealthOutcome.DOWN;
        String failureReason = null;

        try (Socket socket = new Socket()) {
            socket.connect(
                    new InetSocketAddress(
                            application.getHost(),
                            application.getHealthPort()
                    ),
                    connectionTimeoutMs
            );

            socket.setSoTimeout(readTimeoutMs);

            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(
                            socket.getOutputStream(),
                            StandardCharsets.UTF_8
                    )
            );

            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                            socket.getInputStream(),
                            StandardCharsets.UTF_8
                    )
            );

            ProtocolMessage ping = new ProtocolMessage();
            ping.setType(MessageType.PING);

            writer.write(ProtocolJson.toJson(ping));
            writer.newLine();
            writer.flush();

            String responseLine = reader.readLine();

            if (responseLine == null) {
                failureReason = "The application closed without replying";
            } else {
                ProtocolMessage response =
                        ProtocolJson.fromJson(responseLine);

                if (response.getType() != MessageType.PONG) {
                    failureReason = "The application did not reply with PONG";
                } else if (!application.getServiceId().equals(
                        response.getServiceId()
                )) {
                    failureReason = "The reply has the wrong service ID";
                } else {
                    outcome = HealthOutcome.UP;
                }
            }

        } catch (IOException | JsonSyntaxException e) {
            failureReason = e.getMessage();
        }

        long elapsedMs =
                (System.nanoTime() - startTime) / 1_000_000;

        HealthCheck healthCheck = new HealthCheck(
                0,
                application.getId(),
                Timestamp.from(Instant.now()),
                outcome,
                elapsedMs,
                failureReason
        );

        healthCheckRepository.insert(healthCheck);

        return healthCheck;
    }

    public void startMonitoring(
            int intervalMs,
            int connectionTimeoutMs,
            int readTimeoutMs
    ) {
        if (intervalMs <= 0) {
            throw new IllegalArgumentException(
                    "The monitoring interval must be greater than zero"
            );
        }

        scheduler.scheduleWithFixedDelay(
                () -> checkEnabledApplications(
                        connectionTimeoutMs,
                        readTimeoutMs
                ),
                0,
                intervalMs,
                TimeUnit.MILLISECONDS
        );
    }

    private void checkEnabledApplications(
            int connectionTimeoutMs,
            int readTimeoutMs
    ) {
        try {
            List<MoniterApplication> applications =
                    applicationRepository.findAll();

            for (MoniterApplication application : applications) {
                if (application.isMonitoringEnabled()) {
                    try {
                        HealthCheck result = checkAndSave(
                                application,
                                connectionTimeoutMs,
                                readTimeoutMs
                        );

                        System.out.println(
                                application.getName()
                                + " health: " + result.getOutcome()
                        );
                    } catch (SQLException e) {
                        System.err.println(
                                "Could not save health check for "
                                + application.getName()
                                + ": " + e.getMessage()
                        );
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println(
                    "Could not load applications for health checks: "
                    + e.getMessage()
            );
        }
    }

    public void stopMonitoring() {
        scheduler.shutdownNow();
    }
}
