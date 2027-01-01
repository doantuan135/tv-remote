package vn.giadinh.tvremote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import vn.giadinh.tvremote.core.Command.*

class CommandParserTest {
    private fun check(vararg cases: Pair<String, Command>) =
        cases.forEach { (said, expected) -> assertEquals(expected, CommandParser.parse(said), "\"$said\"") }

    @Test fun `power`() = check(
        "Tắt tivi" to PowerOff, "tắt TV đi" to PowerOff, "Tắt ti vi giúp tôi" to PowerOff, "tắt" to PowerOff,
        "bật tivi lên" to PowerOn, "mở TV" to PowerOn,
    )

    @Test fun `anything unclear never turns the tv off`() = check(
        "đừng tắt tivi" to Unknown, "không tắt tivi" to Unknown, "tắt màn hình" to Unknown, "tắt tivi sau" to Unknown,
        "tắt tivi lúc 11 giờ" to Unknown, "hẹn giờ tắt 11 giờ" to Unknown, "tắt tiếng sau 5 phút" to Unknown,
        "tắt tivi sau 20 tiếng" to Unknown, "hôm nay trời đẹp" to Unknown, "" to Unknown, "tắt đèn" to Unknown,
        "tắt máy lạnh" to Unknown, "tắt máy giặt" to Unknown, "tắt tivi 10:30" to Unknown, "tắt tivi 11 rưỡi" to Unknown,
        "hẹn giờ bật tivi sau 30 phút" to Unknown, "hẹn giờ nấu cơm 30 phút" to Unknown, "tắt tất cả" to Unknown,
    )

    @Test fun `mute is not confused with power or hours`() = check(
        "tắt tiếng" to Mute(true), "Tắt tiếng tivi" to Mute(true), "tắt âm thanh" to Mute(true),
        "bật tiếng" to Mute(false), "mở tiếng" to Mute(false), "bỏ tắt tiếng" to Mute(false),
    )

    @Test fun `sleep timer`() = check(
        "tắt tivi sau 30 phút" to SleepTimer(30), "30 phút nữa tắt tivi" to SleepTimer(30),
        "tắt tivi sau 1 tiếng" to SleepTimer(60), "một tiếng nữa tắt tivi" to SleepTimer(60),
        "hẹn giờ tắt sau nửa tiếng" to SleepTimer(30), "tắt tivi sau một tiếng rưỡi" to SleepTimer(90),
        "tắt tivi sau 1 giờ 15 phút" to SleepTimer(75), "tắt tivi sau bốn mươi lăm phút" to SleepTimer(45),
        "tắt tivi sau sáu phút" to SleepTimer(6), "hẹn giờ tắt 2 tiếng" to SleepTimer(120),
        "tắt tivi sau mười phút" to SleepTimer(10), "tắt tivi sau mười lăm phút" to SleepTimer(15),
        "tắt tivi sau sáu mươi phút" to SleepTimer(60), "tắt tivi sau sáu mươi lăm phút" to SleepTimer(65),
        "tắt tivi sau 1h" to SleepTimer(60), "tắt tivi sau 1h30" to SleepTimer(90), "tắt tivi sau 1,5 tiếng" to SleepTimer(90),
        "tắt tivi sau 1 tiếng 30" to SleepTimer(90), "tắt tivi sau một trăm hai mươi phút" to SleepTimer(120),
        "nửa tiếng nữa tắt tivi" to SleepTimer(30), "hẹn giờ tắt tivi sau 45 phút nhé" to SleepTimer(45),
        "tắt tivi sau 1,25 tiếng" to Unknown,
        "hủy hẹn giờ" to CancelTimer, "bỏ hẹn giờ tắt" to CancelTimer,
    )

    @Test fun `volume`() = check(
        "âm lượng 15" to SetVolume(15), "chỉnh âm lượng mười lăm" to SetVolume(15), "âm lượng hai mươi" to SetVolume(20),
        "tăng âm lượng lên 20" to SetVolume(20), "giảm âm lượng xuống 5" to SetVolume(5),
        "âm lượng 150" to Unknown, "âm lượng năm" to SetVolume(5), "tăng âm lượng" to ChangeVolume(3), "giảm âm lượng 5" to ChangeVolume(-5),
        "nhỏ tiếng lại" to ChangeVolume(-3), "vặn nhỏ lại" to ChangeVolume(-3), "to lên" to ChangeVolume(3),
        "mở tiếng to lên" to ChangeVolume(3), "cho nhỏ xuống một chút" to ChangeVolume(-3),
    )

    @Test fun `asking for content does not touch the volume`() {
        listOf("mở phim tiếng Anh cho bé", "mở phim lồng tiếng tập 2", "xem phim lớn").forEach {
            assertEquals(true, CommandParser.parse(it) is Launch, it)
        }
    }

    @Test fun `inputs channels and navigation`() = check(
        "chuyển sang HDMI 2" to SwitchInput("HDMI_2"), "mở HDMI một" to SwitchInput("HDMI_1"), "hdmi1" to SwitchInput("HDMI_1"),
        "kênh tiếp theo" to Press("CHANNELUP"), "chuyển kênh" to Press("CHANNELUP"), "kênh trước" to Press("CHANNELDOWN"),
        "về trang chủ" to Press("HOME"), "quay lại" to Press("BACK"),
        "tạm dừng" to Press("PAUSE"), "dừng lại" to Press("PAUSE"), "phát tiếp" to Press("PLAY"), "xem tiếp" to Press("PLAY"),
    )

    @Test fun `launch apps`() {
        val apps = listOf(
            TvApp("youtube.leanback.v4", "YouTube"), TvApp("netflix", "Netflix"),
            TvApp("com.vtvgotv.app", "VTVGo cho TV Thông minh"), TvApp("com.viettel.media.tv360", "TV360"),
            TvApp("vieplay.vn", "VieON"), TvApp("com.webos.app.photovideo", "Ảnh & Video"),
        )
        mapOf(
            "mở YouTube" to "youtube.leanback.v4", "mở Netflix giúp tôi" to "netflix", "mở VTV Go" to "com.vtvgotv.app",
            "mở TV360" to "com.viettel.media.tv360", "mở TV 360" to "com.viettel.media.tv360",
            "vào ứng dụng VieON" to "vieplay.vn", "mở ảnh" to null, "mở ảnh và video" to null, "mở Spotify" to null,
        ).forEach { (said, id) ->
            val cmd = CommandParser.parse(said) as Launch
            assertEquals(id, AppMatcher.find(cmd.query, apps)?.id, said)
        }
    }

    @Test fun `youtube search preserves Vietnamese accents`() = check(
        "tìm nhạc bolero trên YouTube" to SearchYouTube("nhạc bolero", autoPlay = false),
        "tìm kiếm hoạt hình Doremon trên YouTube giúp tôi" to SearchYouTube("hoạt hình Doremon", autoPlay = false),
        "mở nhạc bolero trên YouTube" to SearchYouTube("nhạc bolero", autoPlay = true),
        "xem phim hoạt hình trên YouTube nhé" to SearchYouTube("phim hoạt hình", autoPlay = true),
        "phát bài hát thiếu nhi trên YouTube" to SearchYouTube("bài hát thiếu nhi", autoPlay = true),
        "mở YouTube nhạc bolero" to SearchYouTube("nhạc bolero", autoPlay = true),
        "mở YouTube xem hoạt hình" to SearchYouTube("hoạt hình", autoPlay = true),
        "mở YouTube tìm nhạc trẻ" to SearchYouTube("nhạc trẻ", autoPlay = false),
        "tìm trên YouTube tin tức hôm nay" to SearchYouTube("tin tức hôm nay", autoPlay = false),
        "đừng tìm nhạc bolero trên YouTube" to Unknown,
        "không mở YouTube nhạc trẻ" to Unknown,
        "mở YouTube giúp tôi" to Launch("youtube"),
        "mở YouTube đi nhé" to Launch("youtube"),
        "mở YouTube lên" to Launch("youtube"),
        "mở tiếng trên YouTube" to Mute(false),
    )

    @Test fun `voice typing`() = check(
        "gõ nhạc bolero" to TypeText("nhạc bolero"),
        "nhập chữ hoạt hình Doremon" to TypeText("hoạt hình Doremon"),
        "đừng gõ gì cả" to Unknown,
    )

    @Test fun `screen cast voice commands`() = check(
        "chiếu màn hình" to StartCast,
        "cast màn hình lên tivi" to StartCast,
        "chia sẻ màn hình" to StartCast,
        "dừng chiếu màn hình" to StopCast,
        "tắt cast màn hình" to StopCast,
        "đừng chiếu màn hình" to Unknown,
    )

    @Test fun `picks the best hearing but never powers off from a lower guess`() {
        val can = { q: String -> q == "youtube" }
        assertEquals(Launch("youtube"), CommandParser.parseBest(listOf("mở giu túp", "mở youtube"), can))
        assertEquals(Unknown, CommandParser.parseBest(listOf("tất tivi nhé bạn", "tắt tivi sau").reversed(), can))
        assertEquals(Unknown, CommandParser.parseBest(listOf("hát tivi", "tắt tivi"), can))
        assertEquals(PowerOff, CommandParser.parseBest(listOf("tắt tivi", "tắt tiếng"), can))
        assertEquals(Unknown, CommandParser.parseBest(emptyList(), can))
    }
}
