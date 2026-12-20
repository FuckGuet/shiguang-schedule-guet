package com.xingheyuzhuan.shiguangschedule.data.guet

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.jsoup.Jsoup

/** Static APK parser anchors: ds/rdate/remain. Unknown envelopes fail without invented values. */
data class GuetElectricityPage(
    val title: String?,
    val message: String,
    val isChallenge: Boolean
)

object GuetElectricityParser {
    fun parsePage(html: String): GuetElectricityPage {
        require(html.length <= 262_144)
        val document = Jsoup.parse(html)
        val title = document.title().trim().takeIf(String::isNotEmpty)?.take(160)
        val challenge = Regex("真人检测|自动检测请求|安全验证|访问验证|captcha|challenge", RegexOption.IGNORE_CASE)
            .containsMatchIn(document.body()?.text().orEmpty())
        document.select("script, style, [hidden], [style*=display: none], [style*=display:none]").remove()
        val text = document.body()?.text().orEmpty().replace(Regex("\\s+"), " ").trim().take(2_000)
        val message = text.ifBlank { "学校返回了空白网页（HTTP 200），没有电费记录。" }
        return GuetElectricityPage(title, message, challenge)
    }

    fun parse(xml: String): List<GuetElectricityRecord> {
        require(xml.length <= 262_144)
        require(!xml.contains("<!DOCTYPE", true) && !xml.contains("<!ENTITY", true))
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            // Android's Harmony/Expat DocumentBuilderFactoryImpl throws ParserConfigurationException
            // on Xerces-specific feature URIs; guard each feature while keeping the pre-check above.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        val doc = builder.parse(InputSource(StringReader(xml)))
        val root = doc.documentElement
        require(root.localName == "DataTable" || root.tagName == "DataTable") { "不是学校电费响应" }
        // A schema declaration or an error page can contain a ds node; only records under
        // the ASMX diffgram/NewDataSet path are actual school readings.
        val diffgrams = children(root, "diffgram")
        require(diffgrams.size == 1) { "缺少唯一电费数据包装" }
        val datasets = children(diffgrams.single(), "NewDataSet")
        require(datasets.size == 1) { "缺少唯一记录集" }
        val rows = children(datasets.single(), "ds")
        // The request asks for n=10; never silently drop extra returned records.
        require(rows.size <= 10) { "电费记录数量超出本次查询上限" }
        return rows.map { row ->
            fun field(name: String): String {
                val values = (0 until row.childNodes.length).map { row.childNodes.item(it) }
                    .filterIsInstance<Element>().filter { (it.localName ?: it.tagName) == name }
                require(values.size == 1)
                return values.single().textContent.trim().also { require(it.isNotEmpty() && it.length <= 120) }
            }
            GuetElectricityRecord(field("rdate"), field("remain"))
        }
    }

    private fun children(node: Node, name: String): List<Element> =
        (0 until node.childNodes.length).mapNotNull { node.childNodes.item(it) as? Element }
            .filter { (it.localName ?: it.tagName) == name }
}
