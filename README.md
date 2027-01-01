# Remote Tivi

App Android điều khiển tivi LG webOS qua Wi-Fi nhà, bằng nút bấm (Material You), bàn phím điện thoại, giọng nói tiếng Việt, widget màn hình chính và nút Quick Settings. Điện thoại nói thẳng với tivi, không cần máy tính, máy chủ hay khóa API.

## Cài lên điện thoại
1. Chép `app/build/outputs/apk/release/app-release.apk` sang điện thoại và mở, hoặc cắm USB rồi chạy `adb install -r <file>`.
2. Mở app, bấm **Tìm tivi**, chọn tivi, rồi dùng remote chọn **Đồng ý** trên màn hình tivi. Mỗi điện thoại làm một lần.
3. Muốn bật tivi từ app: bật mục cho phép bật tivi bằng Wi-Fi / điện thoại trong Cài đặt của tivi.
4. **Widget & Quick Settings**:
   - Giữ màn hình chính → **Tiện ích (Widgets)** → thêm **Remote Tivi** (có nút Nói, tăng/giảm âm lượng, tắt tivi).
   - Vuốt thanh Cài đặt nhanh (Quick Settings) → bấm sửa (biểu tượng bút) → kéo thêm nút **Nói với tivi** và **Tắt tivi**.
5. **Tự cập nhật trong app**: app tự kiểm tra bản mới trên GitHub Releases khi mở (hoặc bấm menu **⋮ → Kiểm tra cập nhật**), tải APK và mở trình cài đặt ngay trong app.

## Tính năng & Câu lệnh giọng nói
| Nói | Kết quả |
|---|---|
| mở YouTube / Netflix / VTV Go / TV360 / VieON | Mở ứng dụng |
| tìm nhạc bolero trên YouTube | Hiện danh sách video trên điện thoại để chọn phát lên TV |
| mở nhạc bolero trên YouTube, mở YouTube hoạt hình | Tự mở ngay video đầu tiên trên YouTube TV + hiện danh sách để đổi bài |
| gõ nhạc bolero, nhập chữ hoạt hình | Gõ chữ thẳng vào ô tìm kiếm đang mở trên tivi |
| âm lượng 15, tăng âm lượng, nhỏ tiếng lại, tắt tiếng | Chỉnh tiếng |
| chuyển sang HDMI 2 | Đổi ngõ vào |
| kênh tiếp theo, kênh trước, quay lại, trang chủ, tạm dừng, phát tiếp | Như nút remote |
| tắt tivi, bật tivi | Nguồn |
| chiếu màn hình, dừng chiếu màn hình | Chiếu màn hình điện thoại lên trình duyệt TV qua Wi-Fi |
| tắt tivi sau 30 phút, một tiếng nữa tắt tivi, hủy hẹn giờ | Hẹn giờ |

Ở thanh dưới cùng của màn hình remote còn có nút **Bàn phím** (gõ chữ, gửi & Enter, xóa ký tự trên TV) và nút **Tìm YouTube** (gõ từ khóa và chọn video phát thẳng trên TV).

Không hiểu chắc thì app không làm gì. Hẹn theo giờ đồng hồ ("lúc 11 giờ") chưa hỗ trợ.

## Phát triển
- `core/`: giao thức, hiểu câu lệnh, dò mạng. Chạy được trên máy tính: `./gradlew :core:test`.
- Thử với tivi thật: đặt `LG_HOST` và `LG_KEY_FILE` (file nằm ngoài kho) rồi chạy lệnh trên.
- `app/`: giao diện và phần Android. Build: `./gradlew :app:assembleRelease`.
- Khóa ký nằm ở `~/.android/tvremote.jks`, mật khẩu ở `keystore.properties` (không đưa vào git). Mất khóa thì phải gỡ app rồi cài lại.
