# Remote Tivi

App Android điều khiển tivi qua Wi-Fi nhà, bằng nút bấm (Material You), bàn phím điện thoại, giọng nói tiếng Việt, widget màn hình chính và nút Quick Settings. Điện thoại nói thẳng với tivi, không cần máy tính, máy chủ hay khóa API.

| Tivi | Tình trạng |
|---|---|
| LG webOS | Dùng được trên tivi thật LG 43LK571C ở bản 1.4; bản 1.5 chưa thử lại trên tivi thật |
| Google TV / Android TV | **Thử nghiệm**: mới thử trên tivi ảo Google TV, chưa thử trên tivi thật |

## Cài lên điện thoại
1. Chép `app/build/outputs/apk/release/app-release.apk` sang điện thoại và mở, hoặc cắm USB rồi chạy `adb install -r <file>`.
2. Mở app, bấm **Tìm tivi**, chọn tivi. Mỗi điện thoại làm một lần.
   - **LG:** dùng remote chọn **Đồng ý** trên màn hình tivi.
   - **Google TV / Android TV:** tivi hiện mã 6 ký tự, nhập mã đó vào app.
3. Muốn bật tivi từ app: bật mục cho phép bật tivi bằng Wi-Fi / điện thoại trong Cài đặt của tivi.
4. **Widget & Quick Settings**:
   - Giữ màn hình chính → **Tiện ích (Widgets)** → thêm **Remote Tivi** (có nút Nói, tăng/giảm âm lượng, tắt tivi).
   - Vuốt thanh Cài đặt nhanh (Quick Settings) → bấm sửa (biểu tượng bút) → kéo thêm nút **Nói với tivi** và **Tắt tivi**.
5. **Tự cập nhật trong app**: app tự kiểm tra bản mới trên GitHub Releases khi mở (hoặc bấm menu **⋮ → Kiểm tra cập nhật**), tải APK và mở trình cài đặt ngay trong app.

App nhớ một tivi tại một thời điểm. Muốn chuyển sang tivi khác thì ghép đôi lại.

## Tính năng & Câu lệnh giọng nói
| Nói | Kết quả |
|---|---|
| mở YouTube / Netflix / VTV Go / TV360 / VieON | Mở ứng dụng |
| tìm nhạc bolero trên YouTube | Hiện danh sách video trên điện thoại để chọn phát lên TV |
| mở nhạc bolero trên YouTube, mở YouTube hoạt hình | Tự mở ngay video đầu tiên trên YouTube TV + hiện danh sách để đổi bài |
| gõ nhạc bolero, nhập chữ hoạt hình | Gõ chữ thẳng vào ô tìm kiếm đang mở trên tivi |
| âm lượng 15, tăng âm lượng, nhỏ tiếng lại, tắt tiếng | Chỉnh tiếng |
| chuyển sang HDMI 2 | Đổi ngõ vào (chỉ LG) |
| kênh tiếp theo, kênh trước, quay lại, trang chủ, tạm dừng, phát tiếp | Như nút remote |
| tắt tivi, bật tivi | Nguồn |
| chiếu màn hình, dừng chiếu màn hình | Chiếu màn hình điện thoại lên trình duyệt TV qua Wi-Fi (chỉ LG) |
| tắt tivi sau 30 phút, một tiếng nữa tắt tivi, hủy hẹn giờ | Hẹn giờ |

Ở thanh dưới cùng của màn hình remote còn có nút **Bàn phím** (gõ chữ, gửi & Enter, xóa ký tự trên TV) và nút **Tìm YouTube** (gõ từ khóa và chọn video phát thẳng trên TV).

Không hiểu chắc thì app không làm gì. Hẹn theo giờ đồng hồ ("lúc 11 giờ") chưa hỗ trợ.

## Khác biệt trên Google TV / Android TV
- YouTube và Netflix mở thẳng. VTVGo, TV360, VieON, FPT Play chỉ mở được trang của ứng dụng trên Play Store, bấm **OK** để vào.
- Không chọn thẳng được cổng HDMI; nút **Chọn nguồn vào** mở danh sách trên tivi (tùy hãng tivi).
- Không có nút chiếu màn hình: dùng **Truyền màn hình** có sẵn của điện thoại.
- Gõ chữ chỉ vào được khi tivi đang mở ô nhập chữ.
- Bật tivi từ trạng thái tắt tùy hãng và cài đặt của tivi, có tivi chỉ tắt được mà không bật lại được.

## Phát triển
- `core/`: giao thức, hiểu câu lệnh, dò mạng. Chạy được trên máy tính: `./gradlew :core:test`.
- Thử với tivi LG thật: đặt `LG_HOST` và `LG_KEY_FILE` (file nằm ngoài kho) rồi chạy lệnh trên.
- Thử với Android TV: đặt `ATV_HOST` và `ATV_DIR` (thư mục ngoài kho), xem `RealAndroidTvTest.kt`.
- `app/`: giao diện và phần Android. Build: `./gradlew :app:assembleRelease`.
- Khóa ký nằm ở `~/.android/tvremote.jks`, mật khẩu ở `keystore.properties` (không đưa vào git). Mất khóa thì phải gỡ app rồi cài lại.

## Ghi công
Giao thức Android TV Remote được viết lại bằng Kotlin dựa trên [androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache License 2.0, bản giấy phép ở [third_party/androidtvremote2/LICENSE](third_party/androidtvremote2/LICENSE)).
