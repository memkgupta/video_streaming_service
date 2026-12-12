CREATE TABLE dashboard_playback_session (
    session_id UUID PRIMARY KEY,
    org_id TEXT NOT NULL,
    media_id UUID NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    last_sequence BIGINT NOT NULL,
    last_event_at TIMESTAMPTZ NOT NULL,
    last_position_seconds DOUBLE PRECISION NOT NULL,
    is_playing BOOLEAN NOT NULL,
    ended_at TIMESTAMPTZ,
    device_class TEXT NOT NULL
);

CREATE INDEX dashboard_playback_session_org_started_idx
    ON dashboard_playback_session (org_id, started_at);

CREATE TABLE dashboard_playback_event (
    event_id UUID PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES dashboard_playback_session(session_id),
    org_id TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    sequence BIGINT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('START', 'PROGRESS', 'PAUSE', 'END')),
    watch_seconds BIGINT NOT NULL DEFAULT 0 CHECK (watch_seconds >= 0),
    rendition TEXT,
    throughput_bps BIGINT
);

CREATE UNIQUE INDEX dashboard_playback_event_session_sequence_idx
    ON dashboard_playback_event (session_id, sequence);
CREATE INDEX dashboard_playback_event_org_occurred_idx
    ON dashboard_playback_event (org_id, occurred_at);
