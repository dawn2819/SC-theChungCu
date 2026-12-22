-- Mỗi người một thẻ. Mã cư dân = số phòng + số thứ tự trong hộ, không dùng lại. Mỗi phòng một chủ hộ.
-- Họ tên không còn lưu ở máy chủ: hồ sơ chỉ đọc được từ thẻ bằng PIN của cư dân.
ALTER TABLE cards DROP COLUMN resident_name;
ALTER TABLE cards ADD COLUMN floor SMALLINT;
ALTER TABLE cards ADD COLUMN member_no SMALLINT;
ALTER TABLE cards ADD COLUMN household_head BOOLEAN NOT NULL DEFAULT FALSE;
-- Số phòng nhập tự do trước đây không có số thứ tự nên bỏ.
UPDATE cards SET room = NULL;
ALTER TABLE cards ADD CONSTRAINT cards_household_complete
    CHECK ((room IS NULL) = (member_no IS NULL) AND (room IS NULL) = (floor IS NULL));
ALTER TABLE cards ADD CONSTRAINT cards_member_unique UNIQUE (room, member_no);
CREATE UNIQUE INDEX cards_one_head_per_room ON cards (room) WHERE household_head;

CREATE TABLE household_challenges (
    challenge_id   UUID PRIMARY KEY,
    head_card_id   VARCHAR(32) NOT NULL REFERENCES cards (card_id),
    action         VARCHAR(16) NOT NULL CHECK (action IN ('ADD_MEMBER', 'LOCK_MEMBER')),
    target_card_id VARCHAR(32) REFERENCES cards (card_id),
    payload        TEXT NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    used_at        TIMESTAMPTZ
);
