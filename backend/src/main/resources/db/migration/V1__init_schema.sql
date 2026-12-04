CREATE TABLE admins (
    admin_id UUID PRIMARY KEY,
    username TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX uq_admins_username_lower ON admins (LOWER(username));

CREATE TABLE admin_sessions (
    token_hash BYTEA PRIMARY KEY,
    admin_id UUID NOT NULL REFERENCES admins (admin_id),
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NULL,
    CONSTRAINT chk_admin_sessions_expiry CHECK (expires_at > issued_at)
);

CREATE INDEX idx_admin_sessions_admin_id ON admin_sessions (admin_id);

CREATE TABLE gates (
    gate_id VARCHAR(32) PRIMARY KEY,
    display_name TEXT NOT NULL,
    api_key_hash BYTEA NOT NULL UNIQUE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE cards (
    card_id VARCHAR(32) PRIMARY KEY,
    algorithm TEXT NOT NULL CHECK (algorithm = 'ECDSA_P256_SHA256'),
    public_key_spki BYTEA NOT NULL,
    key_fingerprint BYTEA NOT NULL UNIQUE,
    status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'LOCKED')),
    issued_by UUID NOT NULL REFERENCES admins (admin_id),
    issued_at TIMESTAMPTZ NOT NULL,
    status_changed_at TIMESTAMPTZ NOT NULL,
    last_unblock_seq BIGINT NOT NULL DEFAULT 0 CHECK (last_unblock_seq >= 0 AND last_unblock_seq <= 4294967295)
);

CREATE TABLE challenges (
    challenge_id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    card_id VARCHAR(32) NOT NULL REFERENCES cards (card_id),
    gate_id VARCHAR(32) NOT NULL REFERENCES gates (gate_id),
    direction TEXT NOT NULL CHECK (direction IN ('IN', 'OUT')),
    nonce BYTEA NOT NULL UNIQUE,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ NULL,
    CONSTRAINT chk_challenges_expiry CHECK (expires_at > issued_at),
    CONSTRAINT uq_challenges_challenge_event UNIQUE (challenge_id, event_id)
);

CREATE TABLE access_events (
    event_id UUID PRIMARY KEY,
    presented_card_id VARCHAR(32) NOT NULL,
    gate_id VARCHAR(32) NOT NULL REFERENCES gates (gate_id),
    direction TEXT NOT NULL CHECK (direction IN ('IN', 'OUT')),
    challenge_id UUID NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    source TEXT NOT NULL CHECK (source IN ('SERVER', 'GATE')),
    result TEXT NOT NULL CHECK (result IN ('ALLOW', 'DENY')),
    reason_code TEXT NOT NULL CHECK (reason_code IN (
        'GRANTED',
        'UNKNOWN_CARD',
        'CARD_LOCKED',
        'CHALLENGE_EXPIRED',
        'SIGNATURE_INVALID',
        'CHALLENGE_MISMATCH',
        'PIN_INVALID',
        'PIN_BLOCKED',
        'NETWORK_OFFLINE',
        'CARD_REMOVED'
    )),
    request_hash BYTEA NOT NULL,
    CONSTRAINT fk_access_events_challenge FOREIGN KEY (challenge_id, event_id)
        REFERENCES challenges (challenge_id, event_id),
    CONSTRAINT chk_access_events_decision CHECK (
        (result = 'ALLOW' AND source = 'SERVER' AND reason_code = 'GRANTED' AND challenge_id IS NOT NULL)
        OR (result = 'DENY' AND reason_code <> 'GRANTED')
    ),
    CONSTRAINT chk_access_events_source CHECK (
        source = 'SERVER'
        OR (source = 'GATE' AND result = 'DENY' AND reason_code IN (
            'PIN_INVALID',
            'PIN_BLOCKED',
            'NETWORK_OFFLINE',
            'CARD_REMOVED'
        ))
    )
);

CREATE INDEX idx_access_events_occurred_event ON access_events (occurred_at DESC, event_id DESC);
CREATE INDEX idx_access_events_card_occurred ON access_events (presented_card_id, occurred_at DESC);
CREATE INDEX idx_access_events_gate_occurred ON access_events (gate_id, occurred_at DESC);

CREATE TABLE pin_unblock_requests (
    request_id UUID PRIMARY KEY,
    card_id VARCHAR(32) NOT NULL REFERENCES cards (card_id),
    target_gate_id VARCHAR(32) NOT NULL REFERENCES gates (gate_id),
    requested_by UUID NOT NULL REFERENCES admins (admin_id),
    sequence BIGINT NOT NULL CHECK (sequence >= 1 AND sequence <= 4294967295),
    status TEXT NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    command_signature BYTEA NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    receipt_signature BYTEA NULL,
    completed_at TIMESTAMPTZ NULL,
    CONSTRAINT uq_pin_unblock_card_seq UNIQUE (card_id, sequence),
    CONSTRAINT chk_pin_unblock_completion CHECK (
        (status = 'PENDING' AND receipt_signature IS NULL AND completed_at IS NULL)
        OR (status IN ('SUCCEEDED', 'FAILED') AND receipt_signature IS NOT NULL AND completed_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_pin_unblock_pending_card
    ON pin_unblock_requests (card_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_pin_unblock_gate_status_req
    ON pin_unblock_requests (target_gate_id, status, requested_at);

CREATE INDEX idx_pin_unblock_card_seq_desc
    ON pin_unblock_requests (card_id, sequence DESC);

CREATE TABLE admin_actions (
    action_id UUID PRIMARY KEY,
    admin_id UUID NOT NULL REFERENCES admins (admin_id),
    card_id VARCHAR(32) NOT NULL REFERENCES cards (card_id),
    action TEXT NOT NULL CHECK (action IN ('ISSUE_CARD', 'LOCK_CARD', 'UNLOCK_CARD', 'REQUEST_PIN_UNBLOCK')),
    before_status TEXT NULL CHECK (before_status IS NULL OR before_status IN ('ACTIVE', 'LOCKED')),
    after_status TEXT NULL CHECK (after_status IS NULL OR after_status IN ('ACTIVE', 'LOCKED')),
    unblock_request_id UUID NULL REFERENCES pin_unblock_requests (request_id),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_admin_actions_card_created ON admin_actions (card_id, created_at DESC);
