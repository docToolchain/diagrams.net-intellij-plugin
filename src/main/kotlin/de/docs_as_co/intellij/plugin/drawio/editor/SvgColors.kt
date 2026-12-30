package de.docs_as_co.intellij.plugin.drawio.editor

/**
 * diagrams.net 33 writes adaptive colors as CSS `light-dark(<light>, <dark>)`.
 * Saved SVGs are always light (their root sets `color-scheme: light`), but renderers without support
 * for `light-dark()` fail on them, e.g. ImageMagick aborts with "unrecognized color".
 * Replacing each `light-dark()` by its light value keeps the look and works everywhere.
 */
object SvgColors {
    private const val FUNCTION = "light-dark("

    // Text nodes cannot contain a raw "<", and attribute values such as the embedded diagram ("content")
    // cannot contain a raw quote, so these only match real markup.
    private val STYLE_ELEMENT = Regex("""(<style\b[^>]*>)(.*?)(</style>)""", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("""<[^>]*>""")
    private val STYLE_ATTRIBUTE = Regex("""(\sstyle=")([^"]*)(")""")

    /** Replaces light-dark() in style attributes and style elements; labels and diagram data stay as they are. */
    fun lightOnly(svg: String): String {
        val out = StringBuilder(svg.length)
        var pos = 0
        for (element in STYLE_ELEMENT.findAll(svg)) {
            out.append(inTags(svg.substring(pos, element.range.first)))
            val (open, css, close) = element.destructured
            out.append(open).append(lightValues(css)).append(close)
            pos = element.range.last + 1
        }
        out.append(inTags(svg.substring(pos)))
        return out.toString()
    }

    private fun inTags(markup: String): String = TAG.replace(markup) { tag ->
        STYLE_ATTRIBUTE.replace(tag.value) { m -> m.groupValues[1] + lightValues(m.groupValues[2]) + m.groupValues[3] }
    }

    private fun lightValues(svg: String): String {
        val out = StringBuilder(svg.length)
        var pos = 0
        while (true) {
            val start = svg.indexOf(FUNCTION, pos)
            if (start < 0) break
            val args = arguments(svg, start + FUNCTION.length)
            out.append(svg, pos, start)
            if (args == null) {
                // Not a complete light-dark(a, b): keep it as it is
                out.append(FUNCTION)
                pos = start + FUNCTION.length
            } else {
                out.append(lightValues(args.first.trim()))
                pos = args.second
            }
        }
        out.append(svg, pos, svg.length)
        return out.toString()
    }

    /** The first of two top-level arguments starting at [from], and the index after the closing parenthesis. */
    private fun arguments(text: String, from: Int): Pair<String, Int>? {
        var depth = 0
        var comma = -1
        for (i in from until text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> if (depth == 0) {
                    return if (comma < 0) null else text.substring(from, comma) to i + 1
                } else depth--
                ',' -> if (depth == 0) {
                    if (comma >= 0) return null
                    comma = i
                }
                '"', '<', '>', ';', '{', '}' -> return null
            }
        }
        return null
    }
}
