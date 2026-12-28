# Chính sách bảo mật

## Phiên bản được hỗ trợ

Chỉ bản phát hành mới nhất nhận bản sửa bảo mật.

## Báo lỗ hổng

Đừng đăng lỗ hổng trong issue công khai. Hãy mở tab **Security** của repo và chọn
**Report a vulnerability** để gửi báo cáo riêng.

Nên có trong báo cáo:

- Phiên bản app và phiên bản Android
- Các bước tái hiện
- Hậu quả có thể xảy ra

Hãy bỏ thông tin máy chủ và link đăng ký thật khỏi báo cáo.

Lỗi nằm trong Xray-core hoặc v2rayNG gốc nên được báo cho chính dự án đó.

## Kiểm tra APK

Mọi bản do dự án phát hành đều ký bằng cùng một khoá. SHA-256 của chứng chỉ:

```text
0af219218d56791e400998234b9846ca10e6f8d0d3598f44451048da52914d24
```

Kiểm tra bằng Android SDK:

```bash
apksigner verify --print-certs Android_Neko_v2ray_1.0.10_arm64-v8a.apk
```

Nếu mã khác, APK đó không phải do dự án phát hành.
