package vn.giadinh.tvremote.core

import java.text.Normalizer

private val MARKS = Regex("\\p{M}+")
private val NON_WORD = Regex("[^a-z0-9]+")

/** Chu thuong, bo dau, chi con a-z 0-9 va mot dau cach giua cac tu. */
fun normalizeVietnamese(text: String): String =
    Normalizer.normalize(text.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
        .replace(MARKS, "")
        .replace(NON_WORD, " ")
        .trim()

/** "sáu" va "sau" giong nhau khi bo dau, nen phai danh dau so 6 truoc khi bo dau. */
internal const val SIX = "sauso"
private val DIGITS = mapOf(
    "mot" to 1, "hai" to 2, "ba" to 3, "bon" to 4, "tu" to 4,
    "nam" to 5, "lam" to 5, SIX to 6, "bay" to 7, "tam" to 8, "chin" to 9,
)
private val UNITS = setOf("phut", "gio", "tieng")
private val BEFORE_LEVEL = setOf("luong", "muc")

/** Doi so viet bang chu (1-999) thanh chu so, vi du "hai muoi lam phut" -> "25 phut". */
internal fun replaceNumberWords(normalized: String): String {
    val words = normalized.split(' ')
    val out = mutableListOf<String>()
    var i = 0
    while (i < words.size) {
        val (value, used) = readNumber(words, i) ?: (null to 1)
        out += value?.toString() ?: words[i]
        i += used
    }
    return out.joinToString(" ")
}

/** Gia tri va so tu da doc, hoac null neu tu o vi tri [at] khong phai so. */
private fun readNumber(words: List<String>, at: Int): Pair<Int, Int>? {
    val digit = DIGITS[words[at]]
    if (digit != null && words.getOrNull(at + 1) == "tram") {
        val skip = if (words.getOrNull(at + 2) in setOf("linh", "le")) 3 else 2
        val rest = readTens(words, at + skip) ?: words.getOrNull(at + skip)?.let(DIGITS::get)?.let { it to 1 }
        return if (rest == null) digit * 100 to 2 else digit * 100 + rest.first to skip + rest.second
    }
    readTens(words, at)?.let { return it }
    // Chu so le ("nam", "ba", "tam") con nhieu nghia khac: chi nhan khi dung canh don vi.
    val isNumber = words.getOrNull(at + 1) in UNITS || words.getOrNull(at - 1) in BEFORE_LEVEL
    return digit?.takeIf { isNumber }?.let { it to 1 }
}

private fun readTens(words: List<String>, at: Int): Pair<Int, Int>? {
    val isTen = words.getOrNull(at) == "muoi"
    val tens = if (isTen) 1 else words.getOrNull(at)?.let(DIGITS::get)?.takeIf { words.getOrNull(at + 1) == "muoi" } ?: return null
    val used = if (isTen) 1 else 2
    val ones = words.getOrNull(at + used)?.let(DIGITS::get) ?: return tens * 10 to used
    return tens * 10 + ones to used + 1
}
