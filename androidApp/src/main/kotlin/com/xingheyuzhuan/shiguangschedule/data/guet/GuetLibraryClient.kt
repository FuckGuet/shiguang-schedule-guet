package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/**
 * 桂电图书馆公开检索客户端：仅访问 opac.guet.edu.cn 与 rfid.guet.edu.cn（HTTPS 只读），
 * 不依赖也不附带任何教务账号或 Cookie。
 */
@Single(createdAtStart = true)
class GuetLibraryClient : GuetLibraryService {
    init {
        GuetLibraryServiceRegistry.service = this
    }

    override suspend fun search(keyword: String, page: Int): Result<List<GuetLibraryBook>> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val clean = keyword.trim()
            require(clean.isNotEmpty()) { "请输入检索关键词" }
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val safePage = page.coerceAtLeast(1)
            val referer = "$OPAC_BASE/NTRdrBookRetr.aspx"
            val url = "$referer?page=$safePage&strKeyValue=$encoded&strType=text&tabletype=*" +
                "&RepSearch=&strKeyValue2=&strAllAuthor=&strAllPubyear=&strAllPublish=" +
                "&strAllLanguage=&strCondition2=&strpageNum=10&strVip=&strStartYear=" +
                "&strEndYear=&strPublisher=&strAuthorer=&strSortType=&strSort=asc"
            GuetLibraryParser.parseSearchHtml(get(url, referer))
        }
    }

    override suspend fun holdings(recno: String): Result<List<GuetLibraryHolding>> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val clean = recno.trim()
            require(clean.isNotEmpty()) { "缺少书籍编号" }
            val referer = "$OPAC_BASE/GetlocalInfoAjax.aspx"
            val url = "$referer?ListRecno=${URLEncoder.encode(clean, "UTF-8")}"
            GuetLibraryParser.parseHoldingsXml(get(url, referer))
        }
    }

    override suspend fun shelfPosition(barcode: String): Result<String> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val clean = barcode.trim()
            require(clean.isNotEmpty()) { "缺少图书条码号" }
            val referer = "$RFID_BASE/rfid/TSDW/GotoFlash.aspx"
            val url = "$referer?szBarCode=${URLEncoder.encode(clean, "UTF-8")}"
            GuetLibraryParser.parsePositionHtml(get(url, referer))
        }
    }

    private fun get(url: String, referer: String): String {
        val uri = URI(url)
        require(uri.scheme == "https" && uri.host in ALLOWED_HOSTS && uri.userInfo == null) {
            "图书馆地址不在允许范围"
        }
        val conn = uri.toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Referer", referer)
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
            )
            val code = conn.responseCode
            check(code == 200) { "图书馆服务返回 HTTP $code" }
            return conn.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val count = stream.read(buf)
                    if (count < 0) break
                    check(out.size() + count <= MAX_BYTES) { "响应内容过大" }
                    out.write(buf, 0, count)
                }
                out.toString("UTF-8")
            }
        } finally {
            conn.disconnect()
        }
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val OPAC_BASE = "https://opac.guet.edu.cn"
        const val RFID_BASE = "https://rfid.guet.edu.cn"
        val ALLOWED_HOSTS = setOf("opac.guet.edu.cn", "rfid.guet.edu.cn")
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}
