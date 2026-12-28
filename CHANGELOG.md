# Nhật ký thay đổi

Các thay đổi đáng chú ý của Neko v2ray, bản mới nhất ở trên.

## 1.0.10 - 2026-12-28

### Android và Windows

- **Spoof SNI (Decoy222)** nhận các cải tiến mới từ Magic V2ray: chia nhỏ gói mở đầu để tên máy chủ thật không nằm trọn
  trong một gói, và cách gửi lại khi mất gói. Các phần riêng của Neko được giữ: nhân Linux cũ, nhiều kiểu gói giả, tự đo
  đường đi.
- TTL đặt sẵn không hợp với mạng đang dùng thì app tự chuyển sang TTL đo được, thay vì hỏng mãi. Nhắm vào lỗi Spoof SNI
  trên 4G Viettel.
- Kết nối đã đóng một chiều được bỏ sau 1 giây.
- Nhật ký mặc định ở mức Debug. UUID và link đăng ký được che trong nhật ký, nên gửi cho người khác không lộ gói.
- Ghi công: Husky (Spoof SNI, Magic V2ray), carlelieser (Hotspot, Shizzi), 2dust (Xray Core, V2rayNG), 40hara (Artist).

### Android

- **Tùy biến khi mở app lần đầu**: ngôn ngữ, quốc gia, các quyền chạy nền, hình nền, màu chủ đề, font và cỡ chữ, có hình
  minh họa. Mở lại trong Cài đặt.
- **Chính sách và điều khoản**: đọc hết mới chọn được. Không đồng ý thì Spoof SNI và cấu hình có địa chỉ TikTok, VNPT,
  Speedtest không bật được.
- **Sao lưu theo tài khoản**: mỗi tài khoản giữ 2 bản, tự sao lưu mỗi 24 giờ, khôi phục hoặc xóa từng bản. Bản của máy khác
  không tự bị thay. Cần cập nhật API trên web.
- **Kiểm tra tài nguyên**: tìm tệp thiếu hoặc hỏng và bổ sung ngay trong app.
- **Tự bật tắt VPN theo Wi-Fi và 4G** nhanh hơn: app theo dõi mạng liên tục, đo HTTP mọi cấu hình rồi chọn máy chủ trả lời
  nhanh nhất.
- **Thông báo có âm thanh riêng** khi app sắp tự kết nối, khi có lại Wi-Fi, và khi gói có máy chủ mới cần đồng bộ. Máy tắt
  tiếng thông báo của app mới theo mặc định thì app tự phát. Thông báo tự biến mất sau 30 giây.
- Màn hình chính: số phiên bản dưới tên app, khung điều khiển kính mờ, ô thời gian và lưu lượng bo góc theo màu chủ đề,
  bảng dung lượng mờ dần khi cuộn và hiện lại bên trên danh sách, không đẩy cấu hình nào.
- Chạm vào khung dung lượng hoặc khung trạng thái không còn chọn nhầm cấu hình nằm phía sau.
- Có Wi-Fi đúng lúc VPN đang đổi mạng thì VPN vẫn được tự tắt.
- Chặn hai lỗi có thể làm văng app trên Android 7 và 8.
- Máy tự tắt tiến trình VPN thì màn hình chính báo đúng là đã ngắt, không còn kẹt ở "Đã kết nối".
- App cho biết máy dùng nhân Linux nào và kiểu Decoy222 nào hợp với nó.
- Màn hình chính không còn vẽ liên tục khi có một gói trống bên cạnh, đỡ tốn pin và mượt hơn.

## 1.0.9 - 2026-12-27

### Android và Windows

- **Nhập link đăng ký** từ nhiều trang web hơn: link `http://`, link nằm giữa câu chữ, link dành cho app khác
  (`clash://`, `hiddify://`, `sing-box://`, `sub://`...), tên gói có ký tự lạ. Dán link đã có thì gói được cập nhật thay vì
  báo lỗi. Trang web từ chối hoặc trả về định dạng khác thì app hỏi lại dưới tên v2rayN và Shadowrocket.

### Android

- Nhập link thất bại thì app nói rõ lý do: trang web từ chối, không kết nối được, hay không có máy chủ nào.
- **Mạng di động hay chập chờn** (như Vinaphone): nối lại nhanh hơn sau khi mất sóng, nhớ địa chỉ máy chủ lần trước khi
  chưa tra được tên miền, đổi sang địa chỉ khác của máy chủ khi địa chỉ đang dùng không trả lời, và không khởi động lại
  lõi khi vẫn còn dữ liệu về.
- **DNS riêng tư**: ở chế độ Tự động, tên miền do lõi trả lời trực tiếp thay vì dồn vào một kết nối riêng dễ đứt. Khi có
  nhà cung cấp riêng, app hỏi mọi máy chủ DNS của mạng cùng lúc và hỏi lại nếu mất gói. Đổi cài đặt này khi đang bật VPN
  cũng được nhận ngay.
- **Spoof SNI trên máy có nhân Linux dưới 4.17**: nhân cũ sao chép dữ liệu nên cách làm trước đây hỏng kết nối. App tự nhận
  ra và dùng cách khác, không cần root.
- Bỏ quyền cài ứng dụng, có thể là lý do một số máy Android 17 chặn bản 1.0.8. Nút "Cập nhật ngay" tải file bằng trình duyệt.
- Nhật ký trống khi mới mở app, chỉ ghi từ lúc bật VPN.
- Nút "Tải Shizuku" mở được trang tải.

## 1.0.8 - 2026-12-26

### Android và Windows

- **Báo bản mới**: app tự xem trang phát hành trên GitHub, hiện những thay đổi chính rồi cho chọn "Cập nhật ngay" hoặc
  "Để sau". File tải về được đối chiếu mã SHA-256 trước khi cài.
- **Đơn hàng trong app**: xem đơn, gia hạn, UUID và link như trên web.
- **Đồng bộ theo phân loại**: mỗi loại cấu hình của tài khoản tự thành một gói đăng ký riêng, tên TIKTOK, VNPT và VIETTEL.
- **Avatar**: chạm vào ảnh để phóng to, lưu về máy hoặc chép link. Nút Đổi avatar mở cửa sổ giống trên web: mèo ngẫu nhiên,
  mèo mặc định hoặc link ảnh có xem thử. Trên web cũng đổi theo.
- **Cấu hình không mã hóa** (như VLESS WebSocket cổng 80) dùng được trở lại, có nhãn N.T/E.
- **Nhật ký** gom các dòng giống nhau, đưa lỗi lên đầu kèm nguyên nhân và cách sửa, giữ lại lỗi sau khi mở lại app, xuất
  file `.txt` để lưu hoặc chia sẻ. Chuyện bình thường (máy chủ không trả lời khi đo, chưa bật
  VPN) không còn bị ghi là lỗi. Nút Nhật ký nằm cạnh nút âm thanh ở màn hình chính.
- **Thời gian kết nối** nằm chung một khung với tốc độ tải xuống và tải lên.
- Link chưa kích hoạt hiện "Chưa kích hoạt" thay vì "Không giới hạn". Không đọc được thông tin thì hiện "Hem biết nữa".
- Bỏ tùy chọn Chặn QUIC. Cần chặn thì thêm quy tắc định tuyến cho UDP 443 (Android).
- Âm thanh 8-bit của bản trước, nghe êm và đều hơn. Hiệu ứng bấm nút, cuộn, menu, cửa sổ và logo mượt hơn.
- Mục Ghi công trong phần Giới thiệu.

### Android

- **Dùng cùng DNS riêng tư**: không cần tắt DNS riêng tư (AdGuard, Google...) của máy khi bật VPN. Mặc định bật.
- **Tự bật VPN khi dùng dữ liệu di động**, tự tắt khi có Wi-Fi. Mặc định bật, tắt được trong Cài đặt.
- Biểu tượng mới cho mục Gói đăng ký.

### Windows

- Thử lại lần hai trước khi khôi phục kết nối, nên một gói tin bị mất không còn làm ngắt mọi ứng dụng.
- Đo nhiều máy chủ cùng lúc không còn làm giao diện giật.

## 1.0.7 - 2026-12-25

### Android và Windows

- **Đồng bộ gói**: gói mà bạn đã dán link vào app từ trước nay cũng được nhận là gói của tài khoản. Gói không dùng
  được (hết hạn, bị khóa, hết dung lượng) hiện kèm lý do.
- **Avatar** của tài khoản giống trên web, kể cả ảnh tự tải lên.
- "Đo và giảm độ trễ" đổi tên thành **🐱 Neko Mux Auto**.
- Dùng ít RAM và pin hơn khi chạy nền.

### Android

- **Chia sẻ mạng LAN** làm lại: một công tắc tự mở proxy, hiện sẵn địa chỉ, cổng, mã QR và cách cài trên từng loại máy.
- **Hotspot**: đổi máy chủ hoặc đổi mạng không còn làm tắt chia sẻ, thiết bị khách nối lại ngay, tự khôi phục khi lỗi,
  không ngủ khi có khách đang dùng.
- **Chế độ Root**: kết nối chờ không còn bị cắt sau 5 phút, tự dựng lại khi hệ thống tắt tiến trình hoặc xóa quy tắc
  mạng, tự dọn khi app bị tắt đột ngột nên máy không mất mạng.
- **Màu động** (Android 12 trở lên) đổi màu app theo hình nền điện thoại, kể cả các nút và khung pixel.
- Dịch lại phần Cài đặt và các mục còn tiếng Anh.

### Windows

- Giao diện ngủ khi app thu xuống khay hệ thống, VPN vẫn chạy.
- **Chia sẻ mạng LAN** có nút chép địa chỉ, cổng và hướng dẫn.

## 1.0.6 - 2026-12-24

### Android và Windows

- **Đăng nhập Neko** bằng tài khoản của you.nekovpn.org: app tự thêm mọi gói còn hạn của tài khoản. Không bắt buộc,
  dán Link máy chủ như trước vẫn dùng được.
- **Tự đồng bộ** khi mở app: gói mới tự thêm vào, gói hết hạn tự bỏ ra, đổi UUID trên web thì app tự lấy link mới.
  Dung lượng và hạn dùng cũng được cập nhật. Máy chủ bạn tự thêm không bị đụng tới.
- Hỗ trợ mã 2FA. App không lưu mật khẩu, phiên đăng nhập được mã hóa trong máy và không nằm trong bản sao lưu.
- **Đăng xuất mọi máy** khi mất máy hoặc cho người khác mượn tài khoản.

### Android

- Mục **Tài khoản Neko** trong menu 3 gạch, nút **Đăng nhập Neko** khi chưa có máy chủ nào.

### Windows

- Mục **TÀI KHOẢN NEKO** trong Cài đặt, nút **Đăng nhập Neko** ở trang Máy chủ và khung Thêm.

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
