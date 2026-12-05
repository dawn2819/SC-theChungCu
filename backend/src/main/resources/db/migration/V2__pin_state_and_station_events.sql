-- Trạng thái PIN trên thẻ do trạm báo về: thẻ khóa PIN sau 3 lần sai, chỉ mở lại bằng lệnh SC1-UNBLOCK.
-- Tách khỏi cards.status (khóa quản trị ACTIVE/LOCKED) vì hai việc này có nguồn và cách mở khác nhau.
ALTER TABLE cards
    ADD COLUMN pin_blocked BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN pin_state_changed_at TIMESTAMPTZ NULL;

-- Lần nhập sai PIN tại trạm cấp phát (đọc/ghi hồ sơ, đổi PIN) không gắn với chiều ra/vào nào.
ALTER TABLE access_events ALTER COLUMN direction DROP NOT NULL;
ALTER TABLE access_events DROP CONSTRAINT IF EXISTS access_events_direction_check;
ALTER TABLE access_events ADD CONSTRAINT access_events_direction_check CHECK (
    direction IN ('IN', 'OUT')
    OR (direction IS NULL AND source = 'GATE' AND reason_code IN ('PIN_INVALID', 'PIN_BLOCKED'))
);
