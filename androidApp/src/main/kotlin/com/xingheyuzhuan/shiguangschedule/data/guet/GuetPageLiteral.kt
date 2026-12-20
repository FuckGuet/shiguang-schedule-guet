package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*

/** 只读数据字面量解析器：兼容单双引号，不执行 JavaScript，不接受调用/属性访问。 */
internal class GuetPageLiteral(private val source: String, private var pos: Int = 0) {
    private var nodes = 0
    fun parse(depth: Int = 0): JsonElement {
        require(depth < 64 && ++nodes <= 100000) { "页面数据结构超出限制" }
        whitespace()
        require(pos < source.length) { "页面数据不完整" }
        return when (source[pos]) {
            '[' -> {
                pos++
                val values = mutableListOf<JsonElement>()
                whitespace()
                if (!take(']')) {
                    do { values += parse(depth + 1); whitespace() } while (take(',' ).also { if (it) whitespace() } && !peek(']'))
                    require(take(']')) { "页面数组格式异常" }
                }
                JsonArray(values)
            }
            '{' -> {
                pos++
                val values = linkedMapOf<String, JsonElement>()
                whitespace()
                if (!take('}')) {
                    do {
                        whitespace()
                        val key = if (peek('\'') || peek('"')) string() else identifier()
                        require(!values.containsKey(key)) { "页面对象包含重复字段" }
                        whitespace()
                        require(take(':')) { "页面对象格式异常" }
                        values[key] = parse(depth + 1)
                        whitespace()
                    } while (take(',').also { if (it) whitespace() } && !peek('}'))
                    require(take('}')) { "页面对象格式异常" }
                }
                JsonObject(values)
            }
            '\'', '"' -> JsonPrimitive(string())
            else -> {
                val start = pos
                while (pos < source.length && source[pos] !in ",]} \t\r\n;") pos++
                val token = source.substring(start, pos)
                when (token) {
                    "null" -> JsonNull
                    "true" -> JsonPrimitive(true)
                    "false" -> JsonPrimitive(false)
                    else -> {
                        require(token.matches(Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?"))) { "页面包含非数据表达式" }
                        Json.parseToJsonElement(token)
                    }
                }
            }
        }
    }
    fun assignmentEnd() {
        whitespace()
        require(pos == source.length || source[pos] == ';') { "页面变量包含非数据表达式" }
    }
    private fun identifier(): String {
        val start = pos
        while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] in "_$")) pos++
        require(pos > start && (source[start].isLetter() || source[start] in "_$")) { "页面字段名异常" }
        return source.substring(start, pos)
    }
    private fun string(): String {
        val quote = source[pos++]
        val out = StringBuilder()
        while (pos < source.length) {
            val c = source[pos++]
            if (c == quote) return out.toString()
            require(c >= ' ') { "页面字符串包含控制字符" }
            if (c != '\\') { out.append(c); continue }
            require(pos < source.length) { "页面转义不完整" }
            out.append(when (val escaped = source[pos++]) {
                '\\', '\'', '"', '/' -> escaped
                'b' -> '\b'; 'f' -> '\u000c'; 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'
                'u', 'x' -> {
                    val count = if (escaped == 'u') 4 else 2
                    require(pos + count <= source.length) { "页面转义不完整" }
                    val code = source.substring(pos, pos + count).toIntOrNull(16)
                        ?: error("页面转义格式异常")
                    pos += count
                    code.toChar()
                }
                else -> error("页面转义格式不支持")
            })
        }
        error("页面字符串未结束")
    }
    private fun whitespace() { while (pos < source.length && source[pos].isWhitespace()) pos++ }
    private fun peek(c: Char) = pos < source.length && source[pos] == c
    private fun take(c: Char): Boolean = peek(c).also { if (it) pos++ }
}
