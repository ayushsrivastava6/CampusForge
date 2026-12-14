CREATE TABLE schema_baseline (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    initialized_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO schema_baseline (id) VALUES (1);
