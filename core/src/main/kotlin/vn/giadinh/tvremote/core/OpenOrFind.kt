package vn.giadinh.tvremote.core

import java.io.IOException

/**
 * Mo tivi o dia chi da luu, khong duoc thi tim o dia chi khac.
 * [searchWhenRefused]: Android TV bi coi la "tu choi" chi dua vao chung chi no trinh ra, ma may la
 * phat lai duoc chung chi do o dia chi cu, nen phai tim tiep roi moi bao la bi tu choi.
 */
suspend fun <T : Any> openOrFind(
    searchWhenRefused: Boolean,
    open: suspend () -> T,
    find: suspend () -> T?,
    notFound: (IOException) -> IOException,
): T =
    try {
        open()
    } catch (e: IOException) {
        val isRefused = e is TvRefusedException
        if (isRefused && !searchWhenRefused) throw e
        find() ?: throw if (isRefused) e else notFound(e)
    }
