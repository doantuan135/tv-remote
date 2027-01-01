package vn.giadinh.tvremote.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json

/** Ban khai quyen da ky san cua LG, lay tu aiowebostv (Apache-2.0). Khong phai bi mat. */
private const val SIGNATURE =
    "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbm" +
        "ctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9.hrVRgjCwXVvE2OOSpDZ58hR" +
        "+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRy" +
        "aMOv5zWSrthlf7G128qvIlpMT0YNY+n/FaOHE73uLrS/g7swl3/qH/BGFG2Hu4" +
        "RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgvI4BNrFUKsjkcu+WD4OO2A27Pq1n" +
        "50cMchmcaXadJhGrOqH5YmHdOCj5NSHzJYrsW0HPlpuAx/ECMeIZYDh6RMqaFM" +
        "2DXzdKX9NmmyqzJ3o/0lkk/N97gfVRLW5hA29yeAwaCViZNCP8iC9aO0q9fQoj" +
        "oa7NQnAtw=="

private val MANIFEST: JsonObject = Json.parseToJsonElement(
    """
    {"appVersion":"1.1","manifestVersion":1,
     "permissions":["LAUNCH","APP_TO_APP","CLOSE","CONTROL_AUDIO","CONTROL_DISPLAY","CONTROL_INPUT_JOYSTICK",
       "CONTROL_INPUT_MEDIA_PLAYBACK","CONTROL_INPUT_TV","CONTROL_POWER","READ_APP_STATUS","READ_CURRENT_CHANNEL",
       "READ_INPUT_DEVICE_LIST","READ_NETWORK_STATE","READ_RUNNING_APPS","READ_POWER_STATE",
       "CONTROL_MOUSE_AND_KEYBOARD","READ_INSTALLED_APPS","READ_SETTINGS"],
     "signatures":[{"signature":"$SIGNATURE","signatureVersion":1}],
     "signed":{"appId":"com.lge.test","created":"20140509",
       "localizedAppNames":{"":"LG Remote App","ko-KR":"리모컨 앱","zxx-XX":"ЛГ Rэмotэ AПП"},
       "localizedVendorNames":{"":"LG Electronics"},
       "permissions":["TEST_SECURE","CONTROL_INPUT_TEXT","CONTROL_MOUSE_AND_KEYBOARD","READ_INSTALLED_APPS",
         "READ_LGE_SDX","READ_NOTIFICATIONS","SEARCH","WRITE_SETTINGS","WRITE_NOTIFICATION_ALERT","CONTROL_POWER",
         "READ_CURRENT_CHANNEL","READ_RUNNING_APPS","READ_UPDATE_INFO","UPDATE_FROM_REMOTE_APP",
         "READ_LGE_TV_INPUT_EVENTS","READ_TV_CURRENT_TIME"],
       "serial":"2f930e2d2cfe083771f68e4fe7bb07","vendorId":"com.lge"}}
    """.trimIndent(),
).jsonObject

internal fun registrationPayload(clientKey: String?): JsonObject = buildJsonObject {
    put("forcePairing", false)
    put("pairingType", "PROMPT")
    put("manifest", MANIFEST)
    if (clientKey != null) put("client-key", clientKey)
}
