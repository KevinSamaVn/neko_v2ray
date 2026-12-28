# Neko v2ray cho Windows

VPN cho toàn bộ máy tính với lõi Xray-core v26.12.22, Spoof SNI (decoy222) và giao diện pixel.
Cần Windows 10 hoặc 11 bản 64-bit (x64) và Microsoft Edge WebView2, Windows 11 có sẵn.

## Tính năng

- VLESS, VMess, Trojan, Shadowsocks qua tcp, ws, grpc, httpupgrade, xhttp; TLS, REALITY và cả cấu hình không mã hóa (N.T/E).
- **Spoof SNI:** đọc `spoof` trong link, tự nhập trong mục Sửa, hoặc bật *Tự động Spoof SNI*. App dùng driver WinDivert.
  Địa chỉ `www.speedtest.net` thì tự bật, tên miền giả `www.speedtest.net`, TTL gói giả là 1.
- **Đăng nhập Neko** (không bắt buộc): xem đơn hàng, đổi avatar, tự đồng bộ gói của you.nekovpn.org thành TIKTOK, VNPT và VIETTEL.
- **Thay Đổi Address** cho nhiều cấu hình cùng lúc, VLESS WS TLS nằm trên cùng.
- **Neko hướng dẫn** khi mở app lần đầu; bấm **?** để xem lại.
- Card mạng riêng (Wintun), chặn rò rỉ DNS và IPv6. Đổi máy chủ hoặc tự nối lại mà không tắt VPN.
- Link đăng ký kèm dung lượng và ngày hết hạn; đo trễ từng máy hoặc tất cả; tự chọn Mux khi nhanh hơn.
- **Gộp tốc độ:** chia đều các kết nối cho nhiều máy chủ, tự bỏ qua máy không trả lời (Cài đặt → Gộp tốc độ).
- Chọn ứng dụng không đi qua VPN; chia sẻ cho máy cùng mạng qua proxy cổng 10808.
- Mở cùng Windows, tự kết nối, chạy ẩn ở khay hệ thống. Tiếng Việt và tiếng Anh, sáng/tối theo Windows.

## Cần biết

- App cần quyền quản trị để tạo card mạng và gửi gói mồi, nên Windows hỏi mỗi khi mở. Bật *Mở cùng Windows* thì lúc đăng nhập không hỏi.
- File cài chưa có chữ ký số, nên SmartScreen có thể cảnh báo. Một số phần mềm diệt virus hoặc chống gian lận trong game
  chặn WinDivert. Khi đó app tự chuyển sang cách gửi mồi không cần driver (`TransmitFile`).
- Nút X chỉ ẩn cửa sổ. Muốn thoát hẳn, bấm chuột phải vào biểu tượng ở khay hệ thống.
- Máy chủ và cài đặt nằm trong `%AppData%\Neko v2ray`, gỡ app không xoá.

## Build

Trên Linux, cần Go 1.27, git, unzip, zip và NSIS:

```bash
VERSION=1.0.10 windows/scripts/build.sh   # ra windows/dist/
cd windows && go test ./internal/...
```

Hai driver được tải từ PyPI và Go proxy, rồi so mã băm trong `drivers.env`. `go run .` trên Linux mở giao diện ở
`http://127.0.0.1:8099`, không có card mạng.

## Giấy phép

MPL-2.0, xem [LICENSE](LICENSE). Thành phần đi kèm: [NOTICE](../NOTICE.md).
