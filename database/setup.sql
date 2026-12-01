CREATE DATABASE IF NOT EXISTS servicewatch;
USE servicewatch;

CREATE TABLE IF NOT EXISTS applications (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    service_id VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    host VARCHAR(255) NOT NULL,
    health_port INT NOT NULL,
    monitoring_enabled BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS logs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    application_id BIGINT NOT NULL,
    event_timestamp TIMESTAMP NOT NULL,
    receipt_timestamp TIMESTAMP NOT NULL,
    severity VARCHAR(10) NOT NULL,
    message TEXT NOT NULL,

    CONSTRAINT fk_logs_application
        FOREIGN KEY (application_id)
        REFERENCES applications(id)
);

CREATE TABLE IF NOT EXISTS health_checks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    application_id BIGINT NOT NULL,
    checked_at TIMESTAMP NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    elapsed_ms BIGINT NULL,
    failure_reason TEXT NULL,

    CONSTRAINT fk_health_checks_application
        FOREIGN KEY (application_id)
        REFERENCES applications(id)
);
