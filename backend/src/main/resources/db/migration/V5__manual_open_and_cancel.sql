-- Hủy thẻ vĩnh viễn, và ban quản lý mở cửa thay thẻ khi thẻ hỏng hoặc đầu đọc ở cổng gặp sự cố.
ALTER TABLE cards DROP CONSTRAINT cards_status_check;
ALTER TABLE cards ADD CONSTRAINT cards_status_check CHECK (status IN ('ACTIVE', 'LOCKED', 'CANCELLED'));

ALTER TABLE admin_actions DROP CONSTRAINT admin_actions_action_check;
ALTER TABLE admin_actions ADD CONSTRAINT admin_actions_action_check CHECK (
    action IN ('ISSUE_CARD', 'LOCK_CARD', 'UNLOCK_CARD', 'REQUEST_PIN_UNBLOCK', 'CANCEL_CARD', 'MANUAL_OPEN'));
ALTER TABLE admin_actions DROP CONSTRAINT admin_actions_before_status_check;
ALTER TABLE admin_actions DROP CONSTRAINT admin_actions_after_status_check;
ALTER TABLE admin_actions ADD CONSTRAINT admin_actions_before_status_check CHECK (
    before_status IN ('ACTIVE', 'LOCKED', 'CANCELLED'));
ALTER TABLE admin_actions ADD CONSTRAINT admin_actions_after_status_check CHECK (
    after_status IN ('ACTIVE', 'LOCKED', 'CANCELLED'));

ALTER TABLE access_events DROP CONSTRAINT access_events_source_check;
ALTER TABLE access_events ADD CONSTRAINT access_events_source_check CHECK (source IN ('SERVER', 'GATE', 'MANAGER'));
ALTER TABLE access_events DROP CONSTRAINT access_events_reason_code_check;
ALTER TABLE access_events ADD CONSTRAINT access_events_reason_code_check CHECK (reason_code IN (
    'GRANTED', 'MANUAL_OPEN', 'UNKNOWN_CARD', 'CARD_LOCKED', 'CHALLENGE_EXPIRED', 'SIGNATURE_INVALID',
    'CHALLENGE_MISMATCH', 'PIN_INVALID', 'PIN_BLOCKED', 'NETWORK_OFFLINE', 'CARD_REMOVED'));
ALTER TABLE access_events DROP CONSTRAINT chk_access_events_decision;
ALTER TABLE access_events ADD CONSTRAINT chk_access_events_decision CHECK (
    (result = 'ALLOW' AND source = 'SERVER' AND reason_code = 'GRANTED' AND challenge_id IS NOT NULL)
    OR (result = 'ALLOW' AND source = 'MANAGER' AND reason_code = 'MANUAL_OPEN')
    OR (result = 'DENY' AND reason_code NOT IN ('GRANTED', 'MANUAL_OPEN')));
ALTER TABLE access_events DROP CONSTRAINT chk_access_events_source;
ALTER TABLE access_events ADD CONSTRAINT chk_access_events_source CHECK (
    source = 'SERVER'
    OR (source = 'MANAGER' AND result = 'ALLOW')
    OR (source = 'GATE' AND result = 'DENY'
        AND reason_code IN ('PIN_INVALID', 'PIN_BLOCKED', 'NETWORK_OFFLINE', 'CARD_REMOVED')));

-- Lệnh mở cửa chờ cổng nhận; quá hạn thì bỏ. Nhật ký ra vào chỉ ghi khi cổng đã nhận.
CREATE TABLE manual_opens (
    request_id   UUID PRIMARY KEY,
    card_id      VARCHAR(32) NOT NULL REFERENCES cards (card_id),
    gate_id      VARCHAR(32) NOT NULL REFERENCES gates (gate_id),
    direction    TEXT NOT NULL CHECK (direction IN ('IN', 'OUT')),
    reason       VARCHAR(200) NOT NULL,
    requested_by UUID NOT NULL REFERENCES admins (admin_id),
    requested_at TIMESTAMPTZ NOT NULL,
    expires_at   TIMESTAMPTZ NOT NULL,
    opened_at    TIMESTAMPTZ NULL
);
