# Nhóm dự án thẻ ra vào chung cư

**Trưởng nhóm: Vũ Văn Đằng.** Mỗi thành viên làm việc trên một nhánh riêng và mở pull request để ghép phần đã hoàn thành vào `main`. [Kho GitHub của nhóm](https://github.com/dawn2819/SC-theChungCu) · [Kế hoạch và phân công](./phanCong.md)

| Họ và tên | Mã sinh viên | Vai trò | Nhánh cá nhân |
| --- | --- | --- | --- |
| Vũ Văn Đằng | Chưa cung cấp | Trưởng nhóm, backend và CSDL | `tv/vu-van-dang` |
| Nguyễn Đình Tấn | Chưa cung cấp | Smart Card và mật mã | `tv/nguyen-dinh-tan` |
| Hà Phương Duy | Chưa cung cấp | Desktop và đầu đọc | `tv/ha-phuong-duy` |
| Tạ Đức Phúc | Chưa cung cấp | Web Portal và kiểm thử tích hợp | `tv/ta-duc-phuc` |

## 1. Đằng khởi tạo kho một lần

Kho GitHub đang trống tại thời điểm lập kế hoạch. Nếu kho vẫn trống, Đằng mở PowerShell **trong thư mục chứa hai tệp** `phanCong.md` và `group.md`, rồi chạy các lệnh sau để tạo commit đầu tiên trên `main`. Khi GitHub đã có nhánh `main`, các thành viên bắt đầu từ mục 2.

```powershell
git init -b main
git add -- phanCong.md group.md
git commit -m "Them ke hoach va danh sach thanh vien"
git remote add origin https://github.com/dawn2819/SC-theChungCu.git
git push -u origin main
```

Chủ kho mời các thành viên trong **Settings → Collaborators**. Mỗi người chấp nhận lời mời bằng tài khoản GitHub mình dùng để đẩy nhánh. Nếu Git yêu cầu tên và email khi commit lần đầu, đặt hai giá trị bằng `git config user.name "Họ và tên"` và `git config user.email "email-cua-ban"`, rồi chạy lại lệnh commit.

## 2. Tạo nhánh cá nhân

Sau khi Đằng đã đẩy `main`, mỗi thành viên mở PowerShell ở thư mục muốn lưu dự án rồi chạy hai lệnh dưới đây. Đằng có thể dùng ngay thư mục đã khởi tạo ở mục 1. Ai đã clone kho thì mở thư mục đó và chuyển sang bước chọn nhánh.

```powershell
git clone https://github.com/dawn2819/SC-theChungCu.git
cd SC-theChungCu
```

Nhập đúng tên nhánh của mình từ bảng thành viên khi PowerShell hỏi. Chạy khối sau **một lần** để tạo nhánh cá nhân từ phiên bản mới nhất của `main`.

```powershell
$nhanh = Read-Host "Nhap ten nhanh ca nhan trong bang thanh vien"
git switch main
git pull --ff-only origin main
git switch -c $nhanh
git branch --show-current
```

## 3. Đăng bài lên nhánh

Kiểm tra tên nhánh bằng `git branch --show-current`. Sau khi hoàn thành một phần việc, chọn các tệp thuộc thay đổi đó, xem lại nội dung và tạo commit. Ví dụ, khi đã có mã sinh viên, mỗi người sửa đúng dòng tên mình trong `group.md` rồi chạy:

```powershell
git status
git add -- group.md
git diff --cached
git commit -m "Bo sung ma sinh vien"
git push -u origin HEAD
```

Khi nộp mã nguồn, thay `group.md` bằng đường dẫn tệp thực tế và viết thông điệp mô tả chức năng vừa hoàn thành. Sau lần đẩy đầu tiên, các commit tiếp theo trên cùng nhánh chỉ cần `git push`.

## 4. Mở pull request và nhận góp ý

1. Mở **Pull requests → New pull request** trên GitHub. Chọn **base** là `main`, **compare** là nhánh cá nhân ở bảng trên.
2. Ghi chức năng đã làm và cách kiểm thử, rồi chọn **Create pull request**. Ví dụ, với chức năng đổi PIN, mô tả kết quả thử PIN cũ, PIN mới và việc đọc lại hồ sơ.
3. Nhờ Đằng hoặc thành viên phụ trách phần liên quan xem lại. Nếu cần sửa, tiếp tục commit và push vào cùng nhánh. Pull request sẽ tự cập nhật. Khi đã kiểm tra xong, người có quyền ghép chọn **Create a merge commit** để nhóm tiếp tục dùng các nhánh cá nhân. [Hướng dẫn pull request của GitHub](https://docs.github.com/en/pull-requests/how-tos/create-pull-requests/creating-a-pull-request)

Trước phần việc tiếp theo, commit xong các thay đổi đang làm, đứng trên nhánh cá nhân rồi đưa các cập nhật từ `main` vào nhánh của mình:

```powershell
git branch --show-current
git fetch origin
git merge origin/main
git push
```
