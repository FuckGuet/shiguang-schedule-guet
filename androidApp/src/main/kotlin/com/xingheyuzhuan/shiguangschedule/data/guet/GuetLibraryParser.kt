package com.xingheyuzhuan.shiguangschedule.data.guet

import org.jsoup.Jsoup

/**
 * 桂电图书馆公开馆藏检索解析器（仅解析只读 HTML / XML，不携带任何教务 Cookie）。
 */
object GuetLibraryParser {
    fun parseSearchHtml(html: String): List<GuetLibraryBook> {
        val doc = Jsoup.parse(html)
        val items = doc.select("ul.resultlist > li").ifEmpty {
            doc.select("ul.resultlist")
        }
        return items.mapNotNull { item ->
            val recno = item.select("input#StrTmpRecno.inputISBN, input.inputISBN")
                .firstOrNull()?.attr("value")?.trim().orEmpty()
            val title = item.select("h3.title > a").firstOrNull()?.ownText()?.trim().orEmpty()
            if (title.isBlank()) return@mapNotNull null

            val meta = item.select("div.titbar span").mapNotNull { span ->
                val label = span.ownText().trim().trimEnd('：', ':')
                val rawValue = span.select("strong").firstOrNull()?.ownText()?.trim().orEmpty()
                val value = if (rawValue == "v., :") "" else rawValue
                if (label.isBlank() || value.isBlank()) null else label to value
            }
            GuetLibraryBook(recno = recno, title = title, meta = meta)
        }
    }

    fun parseHoldingsXml(xml: String): List<GuetLibraryHolding> {
        val doc = Jsoup.parse(xml, "", org.jsoup.parser.Parser.xmlParser())
        return doc.select("bookinfo > books > book").map { book ->
            fun field(tag: String): String = book.select(tag).firstOrNull()?.ownText()?.trim().orEmpty()
            GuetLibraryHolding(
                bookId = field("bookid"),
                barcode = field("barcode"),
                callNo = field("callno"),
                status = field("localstatu"),
                location = field("local"),
                cirType = field("cirType")
            )
        }
    }

    fun parsePositionHtml(html: String): String {
        val idx = html.indexOf("strWZxxxxxx")
        if (idx < 0) return "未定位"
        val firstQuote = html.indexOf('"', idx)
        if (firstQuote < 0) return "未定位"
        val secondQuote = html.indexOf('"', firstQuote + 1)
        if (secondQuote < 0) return "未定位"
        val raw = html.substring(firstQuote + 1, secondQuote).trim()
        if (raw.isEmpty()) return "未定位"
        return raw.replace("|", "|\n")
    }
}
