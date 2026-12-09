CREATE TABLE workers (
    id                VARCHAR(100) PRIMARY KEY,
    host              VARCHAR(255) NOT NULL,
    threads           INTEGER      NOT NULL,
    status            VARCHAR(20)  NOT NULL,
    started_at        TIMESTAMPTZ  NOT NULL,
    last_heartbeat_at TIMESTAMPTZ  NOT NULL
);