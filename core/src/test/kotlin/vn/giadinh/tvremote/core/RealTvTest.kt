package vn.giadinh.tvremote.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue

/** Chi chay khi dat LG_HOST. Chi doc, tru phan ghep doi khi LG_KEY_FILE chua ton tai. */
class RealTvTest {
    @Test fun `talks to the real tv`() = runBlocking {
        val host = System.getenv("LG_HOST").orEmpty()
        assumeTrue(host.isNotEmpty())
        val file = File(System.getenv("LG_KEY_FILE"))
        val lines = if (file.exists()) file.readLines() else emptyList()
        // Dong 1: khoa, dong 2: dau van tay chung chi.
        val saved = if (lines.size >= 2) Credentials(lines[0].trim(), lines[1].trim()) else null
        val (connection, credentials) = TvConnection.open(host, saved) { println("PROMPT SHOWN ON TV") }
        if (saved == null) file.writeText("${credentials.clientKey}\n${credentials.pin}\n")
        val tv = LgTv(connection)
        println("volume=${tv.volume()} macs=${tv.macs().size}")
        println("inputs=${tv.inputs()}")
        println("apps=${tv.apps()}")
        connection.request("com.webos.service.networkinput/getPointerInputSocket")
        tv.close()
        assertTrue(Network.findOpen(Network.neighbours("192.168.0.115")).contains(host))
    }
}
