# Gia sư TFT (Android)
- Mở app > nhập TÊN TRONG GAME (phần trước dấu #) > Bắt đầu > cấp quyền hiển thị trên ứng dụng khác + ghi màn hình > mở TFT.
- Bảng nổi tự hiện khi vào ván. Kéo tiêu đề để di chuyển, chạm tiêu đề để thu gọn.
- Hiện vàng, cấp, máu đọc được. Bấm "Gỡ lỗi" để xem app đọc gì ở từng vùng.
- Chạm tên tướng trong cửa hàng để đánh dấu đã mua / bỏ đánh dấu.
- "Vòng +1" chỉnh tay vòng, "Ván mới" xóa dữ liệu, "Tắt" dừng app.
- Đọc sai: chỉnh các hằng số vùng đọc ở đầu CaptureService.kt.

# Cập nhật đội hình mà không build lại
1. Tạo Gist trên gist.github.com, tên file comps.json, dán nội dung file comps.json mẫu. Chọn "Create secret gist".
2. Bấm Raw, copy link, XÓA đoạn mã commit giữa link để luôn lấy bản mới nhất
   (dạng .../raw/comps.json thay vì .../raw/<mã>/comps.json).
3. Dán link vào ô "Link danh sách đội hình" trong app. Mỗi lần bấm Bắt đầu app tự tải bản mới.
Định dạng: {"set":"...","comps":[{"name":"Tên (lên 8)","tier":"S","champs":["Tướng 1","Tướng 2"]}]}
Tên có "(reroll N)" hoặc "(lên N)" để app biết kiểu chơi.
