# Nguồn gốc các thành phần

Neko v2ray là phiên bản sửa đổi của v2rayNG, phát hành theo GPL-3.0. Dự án không liên kết với tác giả
của các dự án dưới đây.

| Thành phần | Nguồn | Giấy phép | Thay đổi |
| --- | --- | --- | --- |
| Ứng dụng (`android/`) | [2dust/v2rayNG](https://github.com/2dust/v2rayNG) 2.4.8 | GPL-3.0 | Tên, icon, giao diện, cài đặt sẵn, Spoof SNI, mux theo định dạng mới của Xray, bỏ kiểm tra cập nhật và quảng bá |
| Lớp bọc lõi (`core/libv2ray/`) | [2dust/AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite) | LGPL-3.0 (`core/libv2ray/LICENSE`) | Từ 1.0.2 (2026-12-23): thêm hàm kiểm tra kết nối và đo thời gian mở kết nối trong `libv2ray_utils.go`; build chung với `datapath/` |
| Lõi | [XTLS/Xray-core](https://github.com/XTLS/Xray-core) v26.12.22 | MPL-2.0 (`licenses/xray-core-MPL-2.0.txt`) | `core/patches/` |
| Bản vá Spoof SNI (`core/patches/`) | [vincentng295/Magic_V2Ray](https://github.com/vincentng295/Magic_V2Ray) và nhánh Xray-core đi kèm; tác giả ghi trong từng bản vá | MPL-2.0 | Bỏ tệp nhị phân WinDivert, bản Windows tải lại lúc build; `0009` và `0010` do Neko v2ray thêm |
| Bản Windows (`windows/`) | Viết mới cho Neko v2ray, không dùng mã của v2rayNG | MPL-2.0 | |
| WinDivert 2.2.2 (chỉ bản Windows) | [basil00/WinDivert](https://github.com/basil00/WinDivert) | LGPL-3.0 hoặc GPL-2.0 | Không, dùng driver đã ký |
| Wintun 0.14.1 (chỉ bản Windows) | [WireGuard LLC](https://www.wintun.net) | Giấy phép bản nhị phân của Wintun | Không, dùng DLL đã ký |
| Cửa sổ và khay hệ thống (chỉ bản Windows) | [jchv/go-webview2](https://github.com/jchv/go-webview2), [fyne-io/systray](https://github.com/fyne-io/systray) | MIT, Apache-2.0 (`windows/licenses/`) | Không |
| VPN tunnel | [heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel), gồm yaml và hev-task-system | MIT (`licenses/hev-socks5-tunnel-MIT.txt`) | Không |
| Ngăn xếp TCP/IP lwIP | Đi kèm hev-socks5-tunnel | BSD-3-Clause (`licenses/lwip-BSD-3-Clause.txt`) | Không |
| Phông chữ VT323 | Google Fonts | OFL-1.1 (`licenses/VT323-OFL.txt`) | Không |
| Icon | [pixelarticons](https://github.com/halfmage/pixelarticons) | MIT (`licenses/pixelarticons-MIT.txt`) | Chuyển sang vector Android |
| Chia sẻ hotspot (`core/libv2ray/datapath/`, `android/app/src/main/java/dev/shizzi/`, `aidl/dev/shizzi/`) | [carlelieser/shizzi](https://github.com/carlelieser/shizzi) | MIT (`licenses/shizzi-MIT.txt`) | Bỏ phần cài mô-đun hệ thống, giao diện viết lại, gộp vào thư viện lõi |
| Kết nối Shizuku | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API) 13.1.5 | MIT (`licenses/shizuku-api-MIT.txt`) | Không |

Âm thanh trong `res/raw/sfx_*.wav` do `scripts/gen_sounds.py` và `branding/make_sounds.py` tạo ra.

Ảnh logo do chủ dự án cung cấp.
