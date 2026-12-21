package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetLibraryParserTest {
    @Test fun parsesSearchResultsAndSkipsPlaceholderValues() {
        val html = """
            <html><body><ul class="resultlist">
              <li>
                <input id="StrTmpRecno" class="inputISBN" value="123456" />
                <div class="into">
                  <h3 class="title"><a href="#">高等数学（上册）</a></h3>
                  <div class="titbar">
                    <span>作者：<strong>同济大学</strong></span>
                    <span>出版：<strong>v., :</strong></span>
                    <span>索书号：<strong>O13/102</strong></span>
                  </div>
                </div>
              </li>
            </ul></body></html>
        """.trimIndent()
        val books = GuetLibraryParser.parseSearchHtml(html)
        assertEquals(1, books.size)
        assertEquals("123456", books[0].recno)
        assertEquals("高等数学（上册）", books[0].title)
        assertEquals(listOf("作者" to "同济大学", "索书号" to "O13/102"), books[0].meta)
    }

    @Test fun parsesHoldingsXml() {
        val xml = """
            <bookinfo><books><book>
              <bookid>B001</bookid>
              <barcode>2023001122</barcode>
              <callno>TP312/45</callno>
              <localstatu>在馆</localstatu>
              <local>花江图书馆三楼</local>
              <cirType>普通借阅</cirType>
            </book></books></bookinfo>
        """.trimIndent()
        val list = GuetLibraryParser.parseHoldingsXml(xml)
        assertEquals(1, list.size)
        assertEquals("2023001122", list[0].barcode)
        assertEquals("在馆", list[0].status)
        assertEquals("花江图书馆三楼", list[0].location)
    }

    @Test fun parsesRfidShelfPositionOrFallsBack() {
        val html = """<script>var strWZxxxxxx = "三楼东区|A排3架2层";</script>"""
        assertEquals("三楼东区|\nA排3架2层", GuetLibraryParser.parsePositionHtml(html))
        assertEquals("未定位", GuetLibraryParser.parsePositionHtml("<html>no position</html>"))
    }
}
