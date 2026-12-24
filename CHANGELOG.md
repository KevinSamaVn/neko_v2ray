# Nhật ký thay đổi

Các thay đổi đáng chú ý của Neko v2ray, bản mới nhất ở trên.

## 1.0.5 - 2026-12-24

### Android

- **Thay Đổi Address** trong menu: chọn nhiều cấu hình rồi đổi địa chỉ một lần. VLESS WS TLS nằm trên cùng.
- **Spoof SNI** tự bật cho cấu hình có địa chỉ `www.speedtest.net`, tên miền giả `www.speedtest.net`, TTL gói giả
  là 1. Có thể tắt riêng cho từng cấu hình.
- **Neko hướng dẫn** khi mở app lần đầu: chỗ đang nói sáng lên, chữ chạy kèm tiếng pip. Bấm **?** để xem lại.
- Khung dung lượng và hạn dùng có nền trắng trong suốt, viền vàng.
- Độ trễ (ms) chữ nhỏ hơn trên nền sáng, bo góc nhẹ.
- Tên các mục khi sửa cấu hình là chữ đen trên nền trắng, bo góc nhẹ.

### Windows

- Có đủ các tính năng trên: **Thay Đổi Address**, **Spoof SNI** tự bật cho `www.speedtest.net`, **Neko hướng dẫn**.
- Khung dung lượng và hạn dùng của gói hiện ngay ở trang Máy chủ.
- Độ trễ (ms) và tên mục khi sửa máy chủ theo kiểu mới. Spoof SNI có công tắc bật tắt riêng cho từng máy chủ.

## 1.0.3 - 2026-12-24

### Android

- Hiện tốc độ tải xuống và tải lên ngay trong app khi đã kết nối.
- Nút **Đo Ping** đổi thành **Kiểm Tra HTTP**: chưa kết nối thì đo tất cả máy chủ trong danh sách đang mở, đã
  kết nối thì chỉ đo cấu hình đang dùng.
- Độ trễ (ms) hiện chữ to trên nền tối: xanh là nhanh, vàng là chậm, đỏ là rất chậm hoặc lỗi.
- Khung dung lượng và hạn dùng có nền tối viền vàng, khác hẳn với khung cấu hình.
- Tên các mục khi sửa cấu hình là chữ trắng trên nền đen, dễ đọc khi dùng hình nền.
- Biểu tượng của gói lấy theo trang web trong link đăng ký, nhận cả ảnh lớn và ảnh đặt ở trang khác.

### Windows

- **Gộp tốc độ:** chia đều các kết nối cho nhiều máy chủ, tự bỏ qua máy không trả lời.

## 1.0.2 - 2026-12-23

### Đã sửa

- VPN báo đã kết nối nhưng không có mạng: app tự phát hiện và nối lại, VPN vẫn bật.
- VPN tự tắt khi Android gửi lệnh khởi động lần hai trong lúc đang chạy.
- Không nhận ra địa chỉ IP đã đổi trên cùng một mạng.
- Nối lại thất bại thì dừng luôn; giờ app thử lại.
- Spoof SNI: bỏ sớm hơn kết nối không được trả lời để mở lại.

### Đã thêm

- Nhóm cài đặt **Tốc độ và ổn định**: Đo và giảm độ trễ, Tự nối lại, Giữ kết nối lâu dài, Tăng tốc tải và
  DNS, Chặn QUIC.

## 1.0.1 - 2026-12-23

### Đã thêm

- Chia sẻ VPN qua Hotspot bằng Shizuku.
- Hiệu ứng chuyển động pixel và âm thanh 8-bit, có nút bật/tắt ở màn hình chính.
- Hình nền ứng dụng từ thư viện hoặc link ảnh.
- Hijack DNS, mặc định bật.
- Biểu tượng, dung lượng, ngày hết hạn và trang web của gói đăng ký.
- Hỏi quyền chạy nền khi mở app lần đầu.

### Đã thay đổi

- Tên máy chủ dài chạy trên một dòng.

## 1.0.0 - 2026-12-23

- Bản đầu tiên, dựa trên v2rayNG 2.4.8 và Xray-core v26.12.22.
- Spoof SNI (decoy222) cho từng máy chủ, kèm chế độ tự động.
- Giao diện pixel 8-bit và bộ cài đặt sẵn.
