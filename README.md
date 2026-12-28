# 🐱 Neko v2ray

<img src="branding/logo.png" width="160" alt="Neko v2ray">

Neko v2ray là ứng dụng VPN/proxy mã nguồn mở cho Android và Windows, dùng Xray-core v26.12.22. Bản Android
phát triển từ v2rayNG và không cần root. App có giao diện pixel 8-bit và cài sẵn cấu hình hợp lý.

## Tính năng nổi bật

- Tự nối lại: phát hiện lúc VPN báo đã kết nối nhưng không có mạng, rồi khôi phục mà không tắt VPN.
- Đăng nhập Neko (không bắt buộc): tự đồng bộ gói của you.nekovpn.org thành TIKTOK, VNPT và VIETTEL, xem đơn hàng, đổi avatar.
- Báo bản mới: app tự báo khi có phiên bản mới, bấm một nút là trình duyệt tải đúng file cho máy.
- Dùng cùng DNS riêng tư (Android): bật DNS AdGuard hoặc Google vẫn dùng VPN được.
- Tự bật VPN khi dùng dữ liệu di động, tự tắt khi có Wi-Fi (Android). App đo HTTP rồi chọn máy chủ trả lời nhanh nhất.
- Sao lưu theo tài khoản (Android): mỗi tài khoản giữ 2 bản, tự sao lưu mỗi 24 giờ, đổi máy thì khôi phục lại.
- Kiểm tra tài nguyên (Android): tìm tệp thiếu hoặc hỏng rồi bổ sung ngay trong app.
- Nhật ký dễ hiểu: gom dòng giống nhau, chỉ ra lỗi và cách sửa, xuất file `.txt`.
- 🐱 Neko Mux Auto: so sánh hai cách mở kết nối và tự bật Mux nếu nhanh hơn.
- Giữ kết nối lâu dài: hạn chế gián đoạn khi nhắn tin, gọi điện và nhận thông báo.
- Chia sẻ mạng LAN: một nút bật proxy cho máy khác cùng Wi-Fi, có mã QR và hướng dẫn, không cần root.
- Chia sẻ Hotspot: cho thiết bị khác dùng chung VPN qua Wi-Fi, cần ứng dụng Shizuku.
- Chế độ Root: cho máy đã root, đưa cả máy qua proxy mà không dùng VPN của Android.
- Thay Đổi Address: đổi địa chỉ cho nhiều cấu hình cùng lúc.
- Neko hướng dẫn: linh vật pixel chỉ từng chức năng khi mở app lần đầu, bấm **?** để xem lại.
- Giao diện pixel: hiệu ứng âm thanh 8-bit, chế độ sáng/tối, đổi hình nền theo ý thích.

<img src="branding/s0.jpg" width="160" alt="Neko v2ray">

## Cài đặt

Tải ở mục [Releases](https://github.com/KevinSamaVn/neko_v2ray/releases).

**Android Neko v2ray** (Android 7.0 trở lên)

- `Android_…_arm64-v8a.apk`: dành cho hầu hết điện thoại hiện nay.
- `Android_…_universal.apk`: dùng khi không biết máy thuộc loại nào.

**Windows Neko v2ray** (Windows 10 hoặc 11, 64-bit)

- `Windows_…_setup.exe`: bộ cài, nên dùng.
- `Windows_…_portable.zip`: giải nén rồi chạy, không cần cài.

Cài đặt, thêm máy chủ hoặc link đăng ký của bạn rồi bấm Kết nối.

> Neko v2ray là ứng dụng kết nối, không kèm máy chủ. Hãy sử dụng theo đúng pháp luật nơi bạn sống.

Các mục dưới đây nói về bản Android. Bản Windows có hướng dẫn riêng ở [windows/README.md](windows/README.md).

## Cài đặt sẵn

| Mục | Giá trị |
| --- | --- |
| Sniffing | Tắt |
| Quy tắc định tuyến | Có sẵn bộ quy tắc cho Việt Nam, tất cả đều tắt |
| Hijack DNS | Bật: mọi truy vấn DNS qua DNS module của Xray, rồi đi qua proxy |
| Hiệu ứng âm thanh | Bật |
| Cấp độ nhật ký | Debug, UUID và link đăng ký được che |
| Hiển thị tốc độ mạng | Bật (trên thông báo) |
| DNS từ xa | `1.1.1.1` |
| DNS kết nối trực tiếp | `203.162.4.190` |

DNS kết nối trực tiếp chỉ được dùng khi có quy tắc định tuyến "direct" theo tên miền đang bật.

## Đăng nhập Neko

Không bắt buộc. Menu 3 gạch > **Tài khoản Neko**, nhập tài khoản của you.nekovpn.org (có hỗ trợ mã 2FA). App tự
thêm mỗi phân loại cấu hình thành một gói đăng ký, tên TIKTOK, VNPT và VIETTEL, rồi tự cập nhật: UUID mới, dung lượng,
hạn dùng. Bấm vào đơn hàng để xem UUID và link. Avatar đổi ở đây thì trên web cũng đổi.

App chỉ gửi mật khẩu tới you.nekovpn.org lúc đăng nhập và không lưu lại. Phiên đăng nhập được mã hóa bằng khóa của
riêng máy đó (Android Keystore, Windows DPAPI). Đăng xuất sẽ bỏ các gói của tài khoản, máy chủ bạn tự thêm vẫn còn.

**Sao lưu theo tài khoản** nằm ở cuối màn này. Bản sao lưu gồm máy chủ và cài đặt, không có phiên đăng nhập.

## Spoof SNI

Mở server > phần TLS > bật **SNI giả (Spoof SNI)** > nhập tên miền giả > lưu. Server đang dùng Spoof
có nhãn `SPOOF` trong danh sách.

- Chỉ dùng với **TLS** trên TCP: tcp, ws, httpupgrade, xhttp, grpc. Không dùng được với REALITY, kcp,
  hysteria hay h3.
- SNI thật phải là tên miền và khác tên miền giả.
- Để trống TTL thì lõi tự đo số hop.
- Địa chỉ `www.speedtest.net` thì Spoof SNI tự bật, tên miền giả `www.speedtest.net`, TTL gói giả là 1.
  Đổi nhanh địa chỉ cho nhiều cấu hình ở Menu > **Thay Đổi Address**.
- Fragment bị bỏ qua với server đang bật Spoof.
- **Tự động Spoof SNI** (Cài đặt > Phân mảnh và Spoof SNI, mặc định tắt): server TLS có địa chỉ là một
  tên miền khác SNI sẽ dùng địa chỉ đó làm tên miền giả.
- Link chia sẻ có thêm `spoof`, `spoofMethod`, `spoofCount`, `spoofTTL`. App luôn dùng `decoy222`, vì
  các phương thức khác cần root.

## Chia sẻ Hotspot

Menu > **Chia sẻ Hotspot**. Thiết bị bắt Wi-Fi từ điện thoại sẽ dùng chung VPN, không cần root.

- Cần ứng dụng [Shizuku](https://shizuku.rikka.app/) đang chạy. Shizuku ghép nối không dây ngay trên
  máy (Android 11 trở lên) và phải bật lại sau mỗi lần khởi động lại máy.
- Nên dùng Android 13 trở lên. Trên Android 11 và 12, một số máy thiếu thành phần hệ thống cần thiết.
- Bật VPN trước rồi mới chia sẻ. Tên và mật khẩu Wi-Fi lấy theo cài đặt hotspot của máy.

<img src="branding/s3.jpg" width="160" alt="Neko v2ray">

## Chia sẻ mạng LAN

Menu > **Chia sẻ mạng LAN** rồi bật công tắc. Máy khác cùng Wi-Fi nhập địa chỉ và cổng đang hiện (proxy HTTP hoặc
SOCKS), hoặc quét mã QR bằng Neko v2ray. App có sẵn hướng dẫn cho Android, iPhone và Windows. Không cần root hay Shizuku.

## Chế độ Root

Với máy đã root, Cài đặt > **Chế độ Root** đưa cả máy qua proxy mà không dùng VPN của Android. Một tiến trình canh
gác dựng lại đường hầm và quy tắc mạng khi hệ thống xóa chúng, và tự dọn khi app bị tắt.

## Máy báo không xác minh được ứng dụng

Từ 30/9/2026 Google yêu cầu nhà phát triển ngoài Play Store đăng ký danh tính, bắt đầu ở Brazil, Indonesia, Singapore
và Thái Lan. Máy có thể cảnh báo hoặc chặn ứng dụng chưa đăng ký. Trong lúc đó:

1. Chỉ tải APK từ trang Releases của dự án và kiểm tra chữ ký như trong [SECURITY.md](SECURITY.md).
2. Nếu có nút tiếp tục cài đặt, bấm tiếp tục. Một số máy Xiaomi hỏi hai lần.
3. Nếu bị chặn hẳn, dùng quy trình cài nâng cao của Android (bật tùy chọn nhà phát triển, chờ 24 giờ) hoặc cài qua
   máy tính: `adb install Android_Neko_v2ray_1.0.10_arm64-v8a.apk`.

## Tốc độ và ổn định

Cài đặt > **Tốc độ và ổn định**:

- **Tự nối lại** (bật): khi ứng dụng gửi dữ liệu mà khoảng 9 giây không nhận được gì, app thử vào mạng qua
  VPN. Nếu không được, app phân giải lại tên máy chủ và khởi động lại lõi, còn VPN vẫn bật. Mỗi lần thất
  bại thì giãn thời gian thử, tối đa 2 phút.
- **Giữ kết nối lâu dài** (bật): keep-alive 30 giây, bỏ kết nối chết sau 30 giây, giữ kết nối im lặng tới 30 phút.
- **Tăng tốc tải và DNS** (bật): bộ đệm 128 KB mỗi kết nối, trả lời DNS từ bộ nhớ đệm trong lúc hỏi lại.
- **🐱 Neko Mux Auto**: đo thời gian mở kết nối mới khi có và không có Mux, rồi bật Mux cho riêng máy chủ
  đó nếu nhanh hơn ít nhất 15%. Máy chủ phải hỗ trợ Mux (VLESS, VMess qua tcp, ws, httpupgrade, grpc).
- **Dùng cùng DNS riêng tư** (bật): VPN vẫn chạy khi máy đang bật DNS riêng tư. App tự tìm máy chủ bằng DNS của mạng, và
  chuyển DNS riêng tư (cổng 853) đi qua VPN. Máy chủ VPN phải cho cổng 853 đi ra.
- **Tự bật VPN khi dùng dữ liệu di động** (bật): chuyển từ Wi-Fi sang 4G/5G thì VPN tự bật, có Wi-Fi thì tự tắt. Cần cấp
  quyền VPN một lần. Máy vivo, Xiaomi, Oppo cần cho app tự khởi chạy và chạy nền.

Ping thấp nhất vẫn do khoảng cách tới máy chủ quyết định. Mux chỉ bỏ thời gian bắt tay của mỗi kết nối mới.

## Hình nền

Cài đặt > **Hình nền ứng dụng**: chọn ảnh trong thư viện hoặc dán link `https://….png/.jpg/.gif/.webp`
(tối đa 25 MB), chỉnh độ phủ nền và màu chủ đề theo ảnh.

<img src="branding/s1.jpg" width="160" alt="Neko v2ray">

## Cấu trúc

| Thư mục | Nội dung |
| --- | --- |
| `android/` | Ứng dụng Android (Kotlin, Jetpack Compose) |
| `windows/` | Ứng dụng Windows (Go, WebView2) |
| `core/libv2ray/` | Lớp bọc Xray-core cho Android |
| `core/libv2ray/datapath/` | Đường truyền cho chia sẻ hotspot |
| `core/patches/` | Các bản vá Spoof SNI và tự phục hồi áp lên Xray-core gốc |
| `core/versions.env` | Phiên bản và mã băm của các nguồn được dùng |
| `scripts/` | Script build lõi, hev-socks5-tunnel, tạo icon và âm thanh |

## Build

Bản Windows: xem [windows/README.md](windows/README.md). Bản Android cần JDK 21, Go 1.27, Android SDK (`platforms;android-37.1`, `build-tools;37.0.0`) và NDK
`30.0.16248370`.

```bash
export ANDROID_HOME=/đường/dẫn/sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/30.0.16248370
export NDK_HOME=$ANDROID_NDK_HOME
scripts/build-core.sh      # android/app/libs/libv2ray.aar
scripts/build-hevtun.sh    # android/app/libs/<abi>/
cd android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

APK tạo ra chưa ký; ký bằng `apksigner` với khoá của bạn. Mọi bản cập nhật phải dùng cùng một khoá.

## Đóng góp

Xem [CONTRIBUTING.md](CONTRIBUTING.md) để báo lỗi hoặc gửi mã, và [SECURITY.md](SECURITY.md) để báo lỗ hổng.
Thay đổi của từng bản ở [CHANGELOG.md](CHANGELOG.md).

## Ghi công

Made by Tnvan & Opus · [nekovpn.org](https://nekovpn.org)

Cảm ơn Husky (Spoof SNI, Magic V2ray), carlelieser (Hotspot, Shizzi), 2dust (Xray Core, V2rayNG), 40hara (Artist) và dự
án hev-socks5-tunnel.

## Giấy phép

GPL-3.0, xem [LICENSE](LICENSE). Khi phát hành APK phải cung cấp mã nguồn tương ứng. Nguồn gốc của
từng phần ở [NOTICE.md](NOTICE.md).
