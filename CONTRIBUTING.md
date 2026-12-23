# Đóng góp cho Neko v2ray

Cảm ơn bạn đã quan tâm. Bạn có thể báo lỗi, đề xuất tính năng, sửa bản dịch hoặc gửi mã.

## Báo lỗi

Tạo issue theo mẫu **Báo lỗi**. Giờ xảy ra lỗi và nhật ký (menu > **Logcat**) giúp ích nhiều nhất.

**Trước khi đăng nhật ký, ảnh chụp hoặc cấu hình, hãy xoá** địa chỉ máy chủ, UUID, mật khẩu, link đăng ký
và tên miền riêng. Ai có link đăng ký đều dùng được gói của bạn.

Lỗ hổng bảo mật thì làm theo [SECURITY.md](SECURITY.md), đừng tạo issue.

## Gửi mã

1. Với thay đổi lớn, tạo issue trao đổi trước.
2. Fork repo và tạo nhánh mới từ `main`.
3. Build theo phần **Build** trong [README.md](README.md). Cần chạy hai script build thư viện trước.
4. Chạy kiểm thử:

   ```bash
   cd android
   ./gradlew :app:testDebugUnitTest
   ```

5. Mở pull request, ghi rõ vấn đề, cách sửa và máy đã thử.

### Quy ước

- Mỗi pull request chỉ giải quyết một việc.
- Chuỗi hiển thị đặt trong `values/strings.xml` (tiếng Anh) và `values-vi/strings.xml` (tiếng Việt).
- Giao diện giữ phong cách pixel và đọc được ở cả chế độ sáng lẫn tối.
- Thay đổi Xray-core phải là bản vá mới trong `core/patches/`, đánh số tiếp theo. Bản vá áp lên đúng phiên
  bản ghi trong `core/versions.env`.
- Thêm thư viện, phông chữ, ảnh hoặc mã của người khác thì ghi nguồn vào [NOTICE.md](NOTICE.md), và chỉ
  dùng giấy phép tương thích với GPL-3.0.
- Không commit khoá ký, mật khẩu, máy chủ thật, APK hoặc AAR.

## Giấy phép của phần đóng góp

Khi gửi mã, bạn đồng ý phát hành phần đó theo giấy phép của thư mục chứa nó: GPL-3.0 cho ứng dụng,
LGPL-3.0 cho `core/libv2ray/`, MPL-2.0 cho `core/patches/`, MIT cho mã Shizzi. Bạn cũng xác nhận mình có
quyền làm vậy.
