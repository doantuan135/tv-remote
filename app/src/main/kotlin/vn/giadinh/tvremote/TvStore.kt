package vn.giadinh.tvremote

import android.content.Context
import androidx.core.content.edit
import vn.giadinh.tvremote.core.Credentials

data class SavedTv(val host: String, val credentials: Credentials, val macs: List<String>)

/** Luu trong vung rieng cua app; da tat sao luu nen khoa khong roi khoi dien thoai. */
class TvStore(context: Context) {
    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)

    var saved: SavedTv?
        get() {
            val host = prefs.getString("host", null) ?: return null
            val key = prefs.getString("key", null) ?: return null
            val pin = prefs.getString("pin", null) ?: return null
            return SavedTv(host, Credentials(key, pin), prefs.getString("macs", "").orEmpty().split(',').filter(String::isNotEmpty))
        }
        set(value) = prefs.edit {
            putString("host", value?.host)
            putString("key", value?.credentials?.clientKey)
            putString("pin", value?.credentials?.pin)
            putString("macs", value?.macs?.joinToString(","))
        }

    /** Gio tat tivi (epoch ms), 0 la khong hen. */
    var sleepAt: Long
        get() = prefs.getLong("sleepAt", 0)
        set(value) = prefs.edit { putLong("sleepAt", value) }

    /** Loi cua lan hen gio gan nhat, de bao khi mo app. */
    var sleepError: String?
        get() = prefs.getString("sleepError", null)
        set(value) = prefs.edit { putString("sleepError", value) }

    /** Bo mau Seed Color (Tim / Xanh la / Xanh duong). */
    var palette: SeedPalette
        get() = SeedPalette.fromId(prefs.getString("palette", null))
        set(value) = prefs.edit { putString("palette", value.id) }
}
