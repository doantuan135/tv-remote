package vn.giadinh.tvremote.core

private const val VOLUME_STEP = 3
private const val MAX_TIMER_MINUTES = 12 * 60
private const val NUM = "(\\d{1,3})"
private const val OFF = "(?:hen (?:gio )?)?tat(?: cai)?(?: tivi| may)?(?: luon)?"
private const val DURATION = "(?:$NUM (gio|tieng)(?: (ruoi)| (\\d{1,2})(?: phut)?)?|$NUM phut|(nua) (?:tieng|gio))"

/** Hieu cau lenh tieng Viet thong dung. Khong chac thi tra ve Unknown, khong doan. */
object CommandParser {
    private val timerForms = listOf(
        Regex("^$OFF(?: (?:sau|trong))?(?: khoang)? $DURATION(?: nua)?$"),
        Regex("^(?:hen gio )?(?:sau )?(?:khoang )?$DURATION(?: nua)?(?: thi)? $OFF$"),
    )
    private val cancelTimer = Regex("^(huy|bo|xoa)( cai)? hen( gio)?( tat)?( tivi)?$")
    private val powerOff = Regex("^tat( cai)?( tivi| may)?( phong (khach|ngu))?( luon)?$")
    private val powerOn = Regex("^(bat|mo)( cai)? tivi( len)?$")
    private val negated = Regex("\\b(dung|khong|chua) (co )?(tat|bat|mo|tim|phat|xem|go|nhap|chieu|cast)\\b")
    private val volumeTopic = Regex("\\b(am luong|volume|tieng|am thanh|loa)\\b")
    private val louder = Regex("\\b(tang|to|lon|len)\\b")
    private val quieter = Regex("\\b(giam|nho|xuong|bot|be (lai|xuong|tieng))\\b")
    private val unmute = Regex("\\b((bo|huy) (tat|cau) (tieng|am)|(bat|mo) (lai )?(tieng|am thanh|am))\\b")
    private val mute = Regex("\\b(tat (am|tieng)|cau tieng|im lang|mute)\\b")
    private val opensContent = Regex("^(mo|xem|bat|vao|chay|tim)\\b(?! (lai )?(tieng( (to|nho|lon|len|lai|tivi|tren)\\b|$)|am luong|am thanh|loa|volume|to|nho|lon)\\b)")
    private val launch = Regex("^(?:mo|bat|vao|chay|xem)(?: (?:app|ung dung|chuong trinh|kenh))? (.+?)(?: len)?$")
    private val fillers = Regex("\\b(lam on|giup (toi|minh|em|anh|con)?|cho (toi|minh|em|anh|con)|hay|nhe|nha|di|ngay|voi|a|oi)\\b")
    private val ytName = "(?:youtube|you tube|yutup|diutup|iutup|utube|du túp|giu túp)"
    private val ytFillerWord = "(?:làm ơn|giúp(?:\\s+(?:tôi|mình|em|anh|con))?|cho\\s+(?:tôi|mình|em|anh|con)|nhé|nha|đi|lên|ngay|với|ạ|ơi)"
    private val ytFillerTail = Regex("(?:(?:^|\\s+)$ytFillerWord)+$", RegexOption.IGNORE_CASE)
    private val ytFillerHead = Regex("^(?:làm ơn|hãy|giúp(?:\\s+(?:tôi|mình|em|anh|con))?|cho\\s+(?:tôi|mình|em|anh|con))\\s+", RegexOption.IGNORE_CASE)
    private val ytAfter = Regex(
        "^(tìm(?:\\s+kiếm)?|mở|xem|phát|bật)\\s+(?:(?:giúp|cho)\\s+(?:tôi|mình|em|anh|con)\\s+)?(.+?)\\s+(?:trên|ở|trong)\\s+$ytName(?:\\s+.*)?$",
        RegexOption.IGNORE_CASE,
    )
    private val ytBefore = Regex(
        "^(tìm(?:\\s+kiếm)?|mở|xem|phát|bật|vào)\\s+(?:(?:trên|ở|trong)\\s+)?(?:(?:app|ứng dụng)\\s+)?$ytName\\s+(?:(tìm(?:\\s+kiếm)?|xem|mở|phát)\\s+)?(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val typeVoice = Regex("^(?:gõ|nhập)(?:\\s+(?:chữ|từ|văn bản))?\\s+(.+)$", RegexOption.IGNORE_CASE)

    fun parse(text: String): Command {
        val t = clean(text)
        if (t.isEmpty() || negated.containsMatchIn(t)) return Command.Unknown
        return parseTimer(t)
            ?: parseCast(t)
            ?: parseYouTubeSearch(text)
            ?: parseTypeText(text)
            ?: parseInputOrChannel(t)
            ?: parseSound(t)
            ?: parsePower(t)
            ?: parseNavigation(t)
            ?: launch.find(t)?.let { Command.Launch(it.groupValues[1]) }
            ?: Command.Unknown
    }

    private fun parseCast(t: String): Command? = when {
        Regex("^(tat|dung|ngung|ngat|huy|bo) (chieu|cast|chia se|phan chieu) man hinh$").matches(t) -> Command.StopCast
        Regex("^(bat |mo )?(chieu|cast|chia se|phan chieu) man hinh( len tivi)?$").matches(t) -> Command.StartCast
        else -> null
    }

    /** Giu nguyen dau tieng Viet khi tim YouTube de ket qua chinh xac hon. */
    private fun parseYouTubeSearch(raw: String): Command? {
        val s = java.text.Normalizer.normalize(raw.trim(), java.text.Normalizer.Form.NFC)
            .replace(Regex("\\s+"), " ")
            .replace(ytFillerHead, "")
            .trim()
        ytAfter.find(s)?.let { m ->
            val verb = m.groupValues[1].lowercase()
            val query = cleanQuery(m.groupValues[2])
            if (query.isNotEmpty() && !isAudioWord(query)) return Command.SearchYouTube(query, autoPlay = !verb.startsWith("tìm"))
        }
        ytBefore.find(s)?.let { m ->
            val verb = m.groupValues[1].lowercase()
            val inner = m.groupValues[2].lowercase()
            val query = cleanQuery(m.groupValues[3])
            if (query.isNotEmpty() && !isAudioWord(query)) {
                val isSearch = verb.startsWith("tìm") || inner.startsWith("tìm")
                return Command.SearchYouTube(query, autoPlay = !isSearch)
            }
        }
        return null
    }

    private fun isAudioWord(query: String): Boolean =
        normalizeVietnamese(query) in setOf("tieng", "am thanh", "am luong", "loa", "lai tieng", "lai am thanh")

    private fun parseTypeText(raw: String): Command? {
        val s = java.text.Normalizer.normalize(raw.trim(), java.text.Normalizer.Form.NFC).replace(Regex("\\s+"), " ")
        val match = typeVoice.find(s) ?: return null
        val content = match.groupValues[1].trim()
        return if (content.isEmpty()) null else Command.TypeText(content)
    }

    private fun cleanQuery(raw: String): String = raw.trim()
        .replace(ytFillerTail, "")
        .trim()
        .replace(ytFillerHead, "")
        .trim()

    /** Chon trong cac cach nghe may dua ra. Lenh tat may chi nhan tu cach nghe dau tien. */
    fun parseBest(candidates: List<String>, canLaunch: (String) -> Boolean): Command {
        val parsed = candidates.map(::parse)
        val first = parsed.firstOrNull() ?: return Command.Unknown
        if (first is Command.PowerOff || first is Command.SleepTimer) return first
        return parsed.firstOrNull { it.isSafeMatch(canLaunch) } ?: first
    }

    private fun Command.isSafeMatch(canLaunch: (String) -> Boolean): Boolean = when (this) {
        Command.Unknown, Command.PowerOff, is Command.SleepTimer -> false
        is Command.Launch -> canLaunch(query)
        else -> true
    }

    private fun clean(text: String): String {
        val marked = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFC)
            .replace(Regex("(?<!\\p{L})sáu(?!\\p{L})"), SIX)
            .replace(Regex("(?<!\\p{L})dừng(?=\\s+(?:chiếu|cast|chia sẻ|phản chiếu))"), "ngừng")
            .replace(Regex("(\\d+)[.,]5 ?(tiếng|giờ)"), "$1 $2 rưỡi")
        return normalizeVietnamese(marked)
            .replace(Regex("\\b(\\d+) ?h(?: ?(\\d+))?\\b")) { "${it.groupValues[1]} gio ${it.groupValues[2]}".trim() }
            .replace(Regex("\\b(tv|ti vi|tivi) ?360\\b"), "tv360")
            .replace(Regex("\\b(tv|ti vi|te vi)\\b"), "tivi")
            .replace(fillers, " ")
            .replace(Regex(" +"), " ")
            .trim()
            .let(::replaceNumberWords)
    }

    /** Cau hen gio phai khop tron ven; con thua tu nao thi coi nhu chua hieu. */
    private fun parseTimer(t: String): Command? {
        if (cancelTimer.matches(t)) return Command.CancelTimer
        val match = timerForms.firstNotNullOfOrNull { it.find(t) }
        if (match != null) {
            // "tat luc 11 gio" la gio dong ho, khac "sau 11 gio".
            val isAmbiguousClock = match.groupValues[2] == "gio" && !Regex("\\b(sau|trong|nua)\\b").containsMatchIn(t)
            val total = totalMinutes(match.groupValues)
            return if (isAmbiguousClock || total !in 1..MAX_TIMER_MINUTES) Command.Unknown else Command.SleepTimer(total)
        }
        val mentionsTime = Regex("\\b(hen|luc|phut|gio)\\b|\\btat\\b.*\\b(sau|nua)\\b").containsMatchIn(t)
        return if (mentionsTime) Command.Unknown else null
    }

    private fun totalMinutes(g: List<String>): Int = when {
        g[6].isNotEmpty() -> 30
        g[5].isNotEmpty() -> g[5].toInt()
        else -> g[1].toInt() * 60 + (if (g[3].isNotEmpty()) 30 else 0) + (g[4].toIntOrNull() ?: 0)
    }

    private fun parseInputOrChannel(t: String): Command? {
        Regex("\\bhdmi ?(\\d|mot|hai|ba|bon)\\b").find(t)?.let { m ->
            val spoken = mapOf("mot" to "1", "hai" to "2", "ba" to "3", "bon" to "4")
            return Command.SwitchInput("HDMI_" + (spoken[m.groupValues[1]] ?: m.groupValues[1]))
        }
        if (Regex("\\b(kenh (truoc|duoi)|(xuong|giam|lui) kenh)\\b").containsMatchIn(t)) return Command.Press("CHANNELDOWN")
        if (Regex("\\b(kenh (tiep|sau|ke|tren)|(len|tang|chuyen|doi) kenh)\\b").containsMatchIn(t)) return Command.Press("CHANNELUP")
        return null
    }

    private fun parseSound(t: String): Command? {
        if (opensContent.containsMatchIn(t)) return null
        val isBare = Regex("^(van |cho |noi |mo )?(to|lon|nho|be|tang|giam)( (len|xuong|lai|hon|bot|chut|mot|ti|them))*$").matches(t)
        if (isBare || volumeTopic.containsMatchIn(t)) parseVolume(t)?.let { return it }
        if (unmute.containsMatchIn(t)) return Command.Mute(false)
        return if (mute.containsMatchIn(t)) Command.Mute(true) else null
    }

    private fun parseVolume(t: String): Command? {
        val number = Regex("\\b(\\d+)\\b").find(t)?.value?.let { it.toIntOrNull() ?: Int.MAX_VALUE }
        if (number != null && number > 100) return Command.Unknown
        val up = louder.containsMatchIn(t)
        val down = quieter.containsMatchIn(t)
        val isAbsolute = Regex("\\b(len|xuong|muc|con|bang|toi|den) (muc )?\\d").containsMatchIn(t)
        return when {
            number != null && (isAbsolute || (!up && !down)) -> Command.SetVolume(number)
            down -> Command.ChangeVolume(-(number ?: VOLUME_STEP))
            up -> Command.ChangeVolume(number ?: VOLUME_STEP)
            else -> null
        }
    }

    private fun parsePower(t: String): Command? = when {
        powerOff.matches(t) -> Command.PowerOff
        powerOn.matches(t) -> Command.PowerOn
        else -> null
    }

    private fun parseNavigation(t: String): Command? = when {
        Regex("\\b(trang chu|man hinh chinh|home)\\b").containsMatchIn(t) -> Command.Press("HOME")
        Regex("^(quay lai|tro lai|tro ve|back)$").matches(t) -> Command.Press("BACK")
        Regex("^(phat|phat tiep|tiep tuc|xem tiep|play)$").matches(t) -> Command.Press("PLAY")
        Regex("^(tam dung|dung|dung lai|pause)( phim| video| hinh)?$").matches(t) -> Command.Press("PAUSE")
        else -> null
    }
}
