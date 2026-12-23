# Nhật ký thay đổi

Các thay đổi đáng chú ý của Neko v2ray, bản mới nhất ở trên.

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
