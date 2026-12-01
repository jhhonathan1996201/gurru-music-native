CREATE TABLE IF NOT EXISTS feedback_reports (
    ticket_id TEXT PRIMARY KEY,
    client_ref TEXT,
    category TEXT NOT NULL,
    rating INTEGER NOT NULL,
    message TEXT NOT NULL,
    contact_email TEXT,
    include_diagnostics INTEGER NOT NULL DEFAULT 1,
    app_version TEXT,
    device_info TEXT,
    context_summary TEXT,
    crash_log TEXT,
    screenshot_base64 TEXT,
    screenshot_mime TEXT,
    ip_hash TEXT,
    status TEXT NOT NULL DEFAULT 'open',
    created_at INTEGER NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_feedback_client_ref
    ON feedback_reports(client_ref)
    WHERE client_ref IS NOT NULL AND client_ref != '';

CREATE INDEX IF NOT EXISTS idx_feedback_ip_time
    ON feedback_reports(ip_hash, created_at);
