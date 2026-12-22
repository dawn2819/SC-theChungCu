-- Họ tên và số phòng để trang quản lý biết thẻ của ai. Hồ sơ đầy đủ vẫn chỉ nằm mã hóa trên thẻ.
ALTER TABLE cards ADD COLUMN resident_name VARCHAR(96);
ALTER TABLE cards ADD COLUMN room VARCHAR(16);
