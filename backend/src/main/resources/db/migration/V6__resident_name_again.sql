-- Ban quản lý cần biết thẻ của ai khi tra cứu và xử lý sự cố, nên lưu lại họ tên chủ thẻ.
ALTER TABLE cards ADD COLUMN resident_name VARCHAR(96);
