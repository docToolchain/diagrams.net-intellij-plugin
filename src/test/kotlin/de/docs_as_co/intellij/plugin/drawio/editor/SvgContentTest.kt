package de.docs_as_co.intellij.plugin.drawio.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.Deflater

class SvgContentTest {

    private val page1 = """<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>""" +
        """<mxCell id="a" value="Shop &amp; &quot;Co&quot; &lt;1&gt; 100% + more" parent="1" vertex="1"/></root></mxGraphModel>"""
    private val page2 = """<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>""" +
        """<mxCell id="b" value="Größe" parent="1" vertex="1"/></root></mxGraphModel>"""

    private fun svg(mxfile: String) =
        """<svg xmlns="http://www.w3.org/2000/svg" style="color-scheme: light;" content="${escape(mxfile)}">""" +
            """<g><text>Shop &amp; Co</text></g><view id="Context" viewBox="0 0 10 10"/></svg>"""

    @Test
    fun storesCompressedPagesUncompressed() {
        val compressed = """<mxfile host="drawio-plugin" pages="2"><diagram id="p1" name="Context">${compress(page1)}</diagram>""" +
            """<diagram id="p2" name="Containers">${compress(page2)}</diagram></mxfile>"""
        val result = SvgContent.uncompressed(svg(compressed))
        val expected = """<mxfile host="drawio-plugin" pages="2"><diagram id="p1" name="Context">$page1</diagram>""" +
            """<diagram id="p2" name="Containers">$page2</diagram></mxfile>"""
        assertEquals(svg(expected), result)
    }

    @Test
    fun leavesUncompressedAndBrokenPagesAlone() {
        val mixed = """<mxfile><diagram id="p1" name="Plain">$page1</diagram><diagram id="p2" name="Broken">not-base64!</diagram></mxfile>"""
        assertEquals(svg(mixed), SvgContent.uncompressed(svg(mixed)))
    }

    @Test
    fun leavesTheRenderedImageAlone() {
        val compressed = """<mxfile><diagram id="p1" name="Context">${compress(page1)}</diagram></mxfile>"""
        val result = SvgContent.uncompressed(svg(compressed))
        assertTrue(result.endsWith("""<g><text>Shop &amp; Co</text></g><view id="Context" viewBox="0 0 10 10"/></svg>"""))
        assertFalse(result.contains(compress(page1)))
    }

    @Test
    fun leavesSvgsWithoutDiagramAlone() {
        val plain = """<svg xmlns="http://www.w3.org/2000/svg"><g/></svg>"""
        assertEquals(plain, SvgContent.uncompressed(plain))
    }

    private fun escape(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun compress(xml: String): String {
        val encoded = URLEncoder.encode(xml, "UTF-8").replace("+", "%20")
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(encoded.toByteArray())
        deflater.finish()
        val buffer = ByteArray(encoded.length * 2 + 64)
        val n = deflater.deflate(buffer)
        deflater.end()
        return Base64.getEncoder().encodeToString(buffer.copyOf(n))
    }
}
