package vn.giadinh.tvremote.core

import java.io.File
import kotlin.test.Test
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Chi chay khi dat ATV_HOST (tivi Android that hoac may ao) va ATV_DIR (thu muc tam).
 * Lan dau: tivi hien ma, ghi 6 ky tu vao ATV_DIR/code. Lenh can thu ghi trong ATV_DIR/actions.
 */
class RealAndroidTvTest {
    @Test fun `talks to a real android tv`() = runBlocking {
        val host = System.getenv("ATV_HOST").orEmpty()
        assumeTrue(host.isNotEmpty())
        val dir = File(System.getenv("ATV_DIR")).apply { mkdirs() }
        val connection = AndroidTvConnection.open(host, credentials(host, dir))
        val tv = AndroidTv(connection)
        println("on=${tv.isOn()} volume=${tv.volume()}")
        val actions = File(dir, "actions").takeIf { it.exists() }?.readLines().orEmpty().filter(String::isNotBlank)
        for (line in actions) {
            val (name, value) = (line.trim() + " ").split(" ", limit = 2).map(String::trim)
            when (name) {
                "set" -> tv.setVolume(value.toInt())
                "change" -> tv.changeVolume(value.toInt())
                "mute" -> tv.setMute(value.toBoolean())
                "press" -> tv.press(value)
                "key" -> connection.sendKey(value.toInt())
                "link" -> connection.sendLink(value)
                "launch" -> tv.launch(value)
                "youtube" -> tv.launchYouTubeVideo(value)
                "text" -> tv.insertText(value)
                "enter" -> tv.sendEnterKey()
                "delete" -> tv.deleteCharacters(value.toInt())
                "off" -> tv.powerOff()
                "wake" -> tv.powerOn()
                "wait" -> delay(value.toLong())
            }
            delay(400)
            println("$line -> on=${tv.isOn()} volume=${tv.volume()} app=${connection.currentApp.value}")
        }
        tv.close()
    }

    private suspend fun credentials(host: String, dir: File): Credentials {
        val saved = File(dir, "credentials")
        if (saved.exists()) {
            val text = saved.readText()
            return Credentials(text.substringAfter('\n'), text.substringBefore('\n'))
        }
        val code = File(dir, "code").apply { delete() }
        val pairing = AndroidTvPairing.start(host)
        println("macs=${pairing.tvMacs}")
        File(dir, "waiting").writeText("1")
        repeat(600) {
            if (code.exists() && code.readText().trim().length >= 6) {
                val credentials = pairing.finish(code.readText().trim())
                saved.writeText("${credentials.pin}\n${credentials.clientKey}")
                File(dir, "waiting").delete()
                return credentials
            }
            delay(300)
        }
        error("Khong co ma ghep doi")
    }
}
