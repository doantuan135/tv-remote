package vn.giadinh.tvremote.core

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking

class OpenOrFindTest {
    private var searches = 0

    private fun run(searchWhenRefused: Boolean, failure: IOException?, found: String?) = runBlocking {
        openOrFind(
            searchWhenRefused = searchWhenRefused,
            open = { if (failure != null) throw failure else "dia chi cu" },
            find = { searches++; found },
            notFound = { IOException("khong thay tivi", it) },
        )
    }

    @Test fun `a working address is not searched`() {
        assertEquals("dia chi cu", run(searchWhenRefused = true, failure = null, found = "dia chi moi"))
        assertEquals(0, searches)
    }

    @Test fun `a dead address is searched for elsewhere`() {
        assertEquals("dia chi moi", run(searchWhenRefused = false, failure = IOException("tat"), found = "dia chi moi"))
    }

    @Test fun `a dead address with nothing elsewhere is explained`() {
        val error = assertFailsWith<IOException> { run(searchWhenRefused = true, failure = IOException("tat"), found = null) }
        assertEquals("khong thay tivi", error.message)
    }

    /** May la o dia chi cu co the phat lai chung chi cua tivi de gia lam "tu choi". */
    @Test fun `a refusal still looks for the real tv elsewhere`() {
        val refused = TvRefusedException("khong nhan")
        assertEquals("dia chi moi", run(searchWhenRefused = true, failure = refused, found = "dia chi moi"))
    }

    @Test fun `a refusal with nothing elsewhere is still reported as a refusal`() {
        val refused = TvRefusedException("khong nhan")
        val error = assertFailsWith<TvRefusedException> { run(searchWhenRefused = true, failure = refused, found = null) }
        assertEquals("khong nhan", error.message)
        assertEquals(1, searches)
    }

    @Test fun `a refusal that cannot be faked is reported at once`() {
        val refused = TvRefusedException("da quen")
        assertFailsWith<TvRefusedException> { run(searchWhenRefused = false, failure = refused, found = "dia chi moi") }
        assertEquals(0, searches)
    }
}
