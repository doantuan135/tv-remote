package vn.giadinh.tvremote

import android.content.Context
import androidx.core.content.edit
import vn.giadinh.tvremote.core.Credentials
import vn.giadinh.tvremote.core.TvBrand

data class SavedTv(
    val host: String,
    val credentials: Credentials,
    val macs: List<String>,
    val brand: TvBrand = TvBrand.Lg,
)

/** Luu trong vung rieng cua app; da tat sao luu nen khoa khong roi khoi dien thoai. */
class TvStore(context: Context) {
    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)

    var saved: SavedTv?
        get() {
            val host = prefs.getString("host", null) ?: return null
            val key = prefs.getString("key", null) ?: return null
            val pin = prefs.getString("pin", null) ?: return null
            val macs = prefs.getString("macs", "").orEmpty().split(',').filter(String::isNotEmpty)
            // Ban truoc 1.5 khong ghi loai tivi: mac dinh la LG de giu nguyen lan ghep cu.
            val brand = TvBrand.entries.firstOrNull { it.name == prefs.getString("brand", null) } ?: TvBrand.Lg
            return SavedTv(host, Credentials(key, pin), macs, brand)
        }
        set(value) = prefs.edit {
            putString("host", value?.host)
            putString("key", value?.credentials?.clientKey)
            putString("pin", value?.credentials?.pin)
            putString("macs", value?.macs?.joinToString(","))
            putString("brand", value?.brand?.name)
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
