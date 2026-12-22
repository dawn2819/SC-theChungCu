-- Thẻ mới tự sinh cặp khóa RSA và ký lượt quẹt bằng RSA-SHA256. Thẻ ECDSA P-256 cấp trước đó vẫn hợp lệ.
-- Ràng buộc cũ được đặt tên tự động, nên tìm theo nội dung rồi bỏ.
DO $$
DECLARE c record;
BEGIN
    FOR c IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'cards'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%algorithm%'
    LOOP
        EXECUTE format('ALTER TABLE cards DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;

ALTER TABLE cards ADD CONSTRAINT cards_algorithm_check
    CHECK (algorithm IN ('RSA_SHA256', 'ECDSA_P256_SHA256'));
