package de.docs_as_co.intellij.plugin.drawio.editor

import java.net.URLDecoder
import java.util.Base64
import java.util.zip.Inflater

/**
 * The diagram embedded in a saved SVG (the `content` attribute of the root `<svg>`).
 *
 * draw.io's embed export always compresses the pages of that diagram (deflate + base64),
 * whatever compressXml says. The drawio CLI (`-u`) and the plugin's other formats store them
 * as plain XML, which keeps diffs readable and lets tools read the model without inflating it.
 */
object SvgContent {
    private val CONTENT = Regex("""(<svg\b[^>]*?\scontent=")([^"]*)(")""")
    private val DIAGRAM = Regex("""(<diagram\b[^>]*>)([^<]+)(</diagram>)""")

    /** The SVG with every compressed page of its embedded diagram stored as plain XML. */
    fun uncompressed(svg: String): String = CONTENT.replace(svg) { content ->
        val mxfile = unescape(content.groupValues[2])
        val plain = DIAGRAM.replace(mxfile) { page ->
            inflate(page.groupValues[2].trim())?.let { page.groupValues[1] + it + page.groupValues[3] } ?: page.value
        }
        if (plain == mxfile) content.value else content.groupValues[1] + escape(plain) + content.groupValues[3]
    }

    /** The page's graph model, or null if the text is not a compressed one. */
    private fun inflate(data: String): String? = try {
        val inflater = Inflater(true)
        inflater.setInput(Base64.getDecoder().decode(data))
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!inflater.finished()) {
            val n = inflater.inflate(buffer)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buffer, 0, n)
        }
        val finished = inflater.finished()
        inflater.end()
        URLDecoder.decode(out.toString(Charsets.UTF_8), Charsets.UTF_8)
            .takeIf { finished && it.trimStart().startsWith("<mxGraphModel") }
    } catch (e: Exception) {
        null
    }

    private fun unescape(s: String) = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|lt|gt|quot|apos|amp);").replace(s) {
        when (val e = it.groupValues[1]) {
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "amp" -> "&"
            else -> String(Character.toChars(if (e.startsWith("#x")) e.substring(2).toInt(16) else e.substring(1).toInt()))
        }
    }

    private fun escape(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
            .replace("\n", "&#10;")
}
