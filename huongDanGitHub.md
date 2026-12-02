# Hướng dẫn làm việc nhóm trên GitHub

Kho dự án của nhóm là [SC-theChungCu](https://github.com/dawn2819/SC-theChungCu). Nhánh `main` chứa phiên bản đã tích hợp. Thành viên đẩy công việc lên nhánh cá nhân, trao đổi bằng Issue và Pull Request (PR), sau đó ghép phần đã kiểm tra vào `main`.

## 1. Chuẩn bị

Cài Git, có tài khoản GitHub và chấp nhận lời mời cộng tác từ chủ kho. Đằng phụ trách điều phối và mời thành viên qua Settings → Collaborators. Khi Git yêu cầu đăng nhập lúc push, sử dụng quy trình đăng nhập GitHub của Git Credential Manager.

| Thành viên | Phần việc | Nhánh cá nhân |
| --- | --- | --- |
| Vũ Văn Đằng | Trưởng nhóm, backend và CSDL | `tv/vu-van-dang` |
| Nguyễn Đình Tấn | Smart Card và mật mã | `tv/nguyen-dinh-tan` |
| Hà Phương Duy | Desktop và đầu đọc | `tv/ha-phuong-duy` |
| Tạ Đức Phúc | Web Portal và kiểm thử | `tv/ta-duc-phuc` |

Các lệnh dưới đây chạy trong PowerShell. Thay tên, email và đường dẫn mẫu bằng thông tin thực tế của mình. Sau mỗi lệnh, xử lý lỗi nếu có rồi mới chạy tiếp.

## 2. Lấy dự án và tạo nhánh lần đầu

Mở PowerShell ở thư mục muốn lưu dự án và chạy:

```powershell
git clone https://github.com/dawn2819/SC-theChungCu.git
cd SC-theChungCu
git config user.name "Ho va ten cua ban"
git config user.email "email-cua-ban"
```

Nếu đã có bản clone, mở thư mục đó. Kiểm tra bằng `git status` và `git remote -v`.

Nhập tên nhánh của mình từ bảng trên khi được hỏi:

```powershell
$nhanh = Read-Host "Nhap ten nhanh ca nhan"
git switch main
git pull --ff-only origin main
git switch -c $nhanh
git push -u origin HEAD
```

Lệnh `git switch -c` dùng để tạo nhánh mới. Những lần sau dùng `git switch tv/ho-ten` với tên nhánh thực tế. Nếu nhánh đã tồn tại trên GitHub nhưng máy mới chưa có, chạy `git fetch origin`, sau đó `git switch --track origin/tv/ho-ten`.

## 3. Cập nhật trước khi làm việc

Đứng trên nhánh cá nhân và kiểm tra `git status`. Commit phần đang làm trước khi cập nhật, rồi chạy:

```powershell
git branch --show-current
git pull --ff-only
git fetch origin
git merge origin/main
```

`git pull --ff-only` lấy cập nhật của chính nhánh cá nhân. `git merge origin/main` đưa phần đã ghép của cả nhóm vào nhánh đang làm. Nếu có xung đột, làm theo mục 6 trước khi tiếp tục.

## 4. Lưu thay đổi và push lên nhánh

Sau khi sửa mã và chạy thử chức năng, kiểm tra thay đổi:

```powershell
git status
git diff
```

Chọn các tệp thuộc công việc vừa hoàn thành. Ví dụ sau dùng khi bổ sung mã sinh viên trong `group.md`. Với mã nguồn, thay đường dẫn và thông điệp commit cho phù hợp:

```powershell
git add -- group.md
git diff --cached
git commit -m "Bo sung ma sinh vien vao danh sach nhom"
git push
```

Một commit nên mô tả một phần việc rõ ràng, chẳng hạn `Them API xac minh chu ky the` hoặc `Hien thi lich su ra vao tren portal`. Mở GitHub, chọn nhánh cá nhân và kiểm tra commit vừa đẩy.

## 5. Trao đổi và ghép công việc

1. Tạo Issue cho chức năng hoặc lỗi cần làm, ghi người phụ trách, kết quả mong đợi và phần việc phụ thuộc. Ví dụ, Issue đổi PIN cần Tấn cung cấp APDU, Duy gọi lệnh từ desktop và Phúc chạy ca nghiệm thu.
2. Khi có thay đổi cần review, mở Pull requests → New pull request. Chọn base là `main`, compare là nhánh cá nhân. Ghi phần đã làm, các bước chạy thử và kết quả. Có thể mở Draft PR khi công việc đang tiến hành.
3. Gắn Issue bằng `Closes #so-issue` khi PR hoàn thành toàn bộ Issue. Nhắc đúng tài khoản GitHub bằng `@username` và yêu cầu Đằng hoặc người làm phần liên quan review. Tài khoản GitHub của từng người cần được xác nhận khi mời vào kho.
4. Người review đọc Files changed, chạy thử nếu cần và ghi nhận xét ngay tại dòng liên quan. Tác giả sửa trên cùng nhánh, commit và push. PR tự cập nhật, sau đó tác giả phản hồi cách đã xử lý góp ý.
5. Khi chức năng đạt tiêu chí nghiệm thu, Đằng ghép bằng **Create a merge commit**. PR của Đằng nhờ một thành viên liên quan review. Nhóm giữ nhánh cá nhân để làm các phần tiếp theo.
6. Sau khi PR được ghép, tất cả thành viên cập nhật theo mục 3. Chạy thử phần của mình với phiên bản đã tích hợp trước khi làm tiếp.

Ví dụ nội dung PR:

```text
Thêm chức năng đổi PIN trên thẻ

Đã thực hiện
- Xác thực PIN cũ và cập nhật PIN mới.
- Mã hóa lại hồ sơ để đọc được bằng PIN mới.

Đã kiểm tra
- PIN cũ bị từ chối sau khi đổi.
- PIN mới đọc đủ 5 trường thông tin.
- Rút/cắm thẻ vẫn đọc đúng hồ sơ.

Cần review bởi người phụ trách desktop để xác nhận APDU tương thích.
```

## 6. Xử lý xung đột khi ghép mã

Khi `git merge origin/main` báo conflict, chạy `git status` để xem các tệp cần xử lý. Mở từng tệp và trao đổi với người sửa phần liên quan để chọn nội dung đúng. Hoàn thiện đoạn mã và xóa các dấu `<<<<<<<`, `=======`, `>>>>>>>`.

Chạy thử chức năng, sau đó thay đường dẫn mẫu dưới đây bằng tệp vừa giải quyết:

```powershell
git add -- duong-dan-tep-da-sua
git commit -m "Giai quyet xung dot khi cap nhat main"
git push
```

Nếu cần quay về trạng thái trước lần merge để trao đổi thêm, dùng `git merge --abort` trong khi merge đang bị xung đột.

## 7. Lỗi thường gặp

| Thông báo hoặc tình huống | Cách xử lý |
| --- | --- |
| `Permission denied` hoặc HTTP 403 khi push | Kiểm tra `git remote -v`, chấp nhận lời mời cộng tác và đăng nhập đúng tài khoản được cấp quyền. |
| `non-fast-forward` khi push | Khi các thay đổi đã commit, chạy `git fetch origin`, rồi `git merge origin/tv/ho-ten` với nhánh của mình. Giải quyết conflict nếu có, chạy thử rồi push lại. |
| `nothing to commit` | Xem `git status` để xác nhận tệp đã lưu, hoặc thay đổi đã nằm trong commit trước. |
| Nhánh cá nhân đã tồn tại | Dùng `git switch` với tên nhánh để tiếp tục làm việc. |
| Sửa nhầm trên `main`, chưa commit | Chạy `git switch tv/ho-ten`. Nếu Git báo thay đổi sẽ bị ghi đè, chạy `git stash push -u -m "Chuyen viec sang nhanh ca nhan"`, chuyển nhánh rồi `git stash pop` và kiểm tra lại các tệp. |

Khi một thành viên cần giao diện mới từ người khác, ghi yêu cầu trong Issue, thống nhất định dạng và cung cấp dữ liệu mẫu để hai bên làm song song. Đưa thay đổi đã hoàn thành qua PR vào `main` rồi cập nhật theo mục 3 để cả nhóm dùng cùng phiên bản.

Tham khảo quy trình tạo và cập nhật PR tại [tài liệu GitHub](https://docs.github.com/en/pull-requests/how-tos/create-pull-requests/creating-a-pull-request).
