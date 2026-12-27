package dev.chatjson.exporter

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Secondary indexes only. The original source is never reconstructed from these matches. */
object Markdown {
    private val fence = Regex("""(?m)^ {0,3}(`{3,}|~{3,})([^\r\n]*)\r?\n""")
    private val link = Regex("""https?://[^\s<>"`\[\]{}]+""", RegexOption.IGNORE_CASE)
    private val math = Regex("""(?s)\\\[(.*?)\\]|\\\((.*?)\\\)|\$\$(.*?)\$\$|(?<![\\$])\$(?![\s$])([^$\r\n]*?\S)\$(?!\$)""")
    private val inline = Regex("""`+[^`\r\n]*`+""")

    fun index(text: String?, target: JsonObject) {
        val blocks = JsonArray()
        val links = JsonArray()
        val seen = mutableSetOf<String>()
        val formulas = JsonArray()
        fun prose(part: String) {
            val filtered = inline.replace(part, " ")
            math.findAll(filtered).forEach { formulas.add(it.value) }
            link.findAll(filtered).forEach {
                var url = it.value.trimEnd('.', ',', ';', ':', '!', '،', '؛', '؟', '*')
                var extra = url.count { c -> c == ')' } - url.count { c -> c == '(' }
                while (extra-- > 0 && url.endsWith(')')) url = url.dropLast(1)
                if (seen.add(url)) links.add(url)
            }
        }
        if (text != null) {
            var start = 0
            while (true) {
                val match = fence.find(text, start) ?: break
                prose(text.substring(start, match.range.first))
                val marker = match.groupValues[1]
                val info = match.groupValues[2].trim()
                val closing = Regex("(?m)^ {0,3}" + marker.first() + "{" + marker.length + ",}[ \\t]*\\r?$")
                val codeStart = match.range.last + 1
                val end = closing.find(text, codeStart)
                blocks.add(JsonObject().apply {
                    addProperty("language", info.takeWhile { !it.isWhitespace() }.ifEmpty { null })
                    addProperty("code", text.substring(codeStart, end?.range?.first ?: text.length))
                    addProperty("closed", end != null)
                })
                start = end?.range?.last?.plus(1) ?: text.length
            }
            prose(text.substring(start))
        }
        target.add("code_blocks", blocks.takeIf { it.size() > 0 })
        target.add("links", links.takeIf { it.size() > 0 })
        target.add("math", formulas.takeIf { it.size() > 0 })
    }
}
