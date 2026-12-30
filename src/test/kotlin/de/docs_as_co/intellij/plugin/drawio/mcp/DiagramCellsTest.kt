package de.docs_as_co.intellij.plugin.drawio.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.Deflater

class DiagramCellsTest {

    private val contextPage = """
        <diagram id="view-context" name="System Context"><mxGraphModel><root>
          <mxCell id="0" />
          <mxCell id="1" parent="0" />
          <object bausteinsicht_id="shop" bausteinsicht_kind="system" label="Shop" id="context--shop">
            <mxCell style="rounded=1;fillColor=#1168BD;" parent="1" vertex="1">
              <mxGeometry x="160" y="230" width="180" height="120" as="geometry" />
            </mxCell>
          </object>
          <mxCell id="context--shop-title" value="Online Shop" style="text;html=1;fontSize=14;" parent="context--shop" vertex="1">
            <mxGeometry width="180" height="30" as="geometry" />
          </mxCell>
          <mxCell id="e1" style="endArrow=classic;" parent="1" source="context--shop" target="context--shop-title" edge="1">
            <mxGeometry relative="1" as="geometry" />
          </mxCell>
        </root></mxGraphModel></diagram>
    """.trimIndent()

    private val containerModel =
        """<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>""" +
            """<mxCell id="api" value="API &amp; Co" style="rounded=0;" parent="1" vertex="1"><mxGeometry x="10" y="20" width="100" height="50" as="geometry"/></mxCell>""" +
            """</root></mxGraphModel>"""

    private fun file() =
        """<mxfile host="drawio-plugin" pages="2">$contextPage<diagram id="view-containers" name="Container View">${compress(containerModel)}</diagram></mxfile>"""

    @Test
    fun listsPagesByIdAndName() {
        val pages = DiagramCells.parseFile(file()).pages()
        assertEquals(listOf("view-context", "view-containers"), pages.map { it.id })
        assertEquals("Container View", DiagramCells.parseFile(file()).page("Container View").name)
    }

    @Test
    fun listsCellsOfOnePageWithAttributesAndGeometry() {
        val cells = DiagramCells.parseFile(file()).listCells("view-context")
        assertEquals(listOf("1", "context--shop", "context--shop-title", "e1"), cells.map { it["id"] })

        val shop = cells[1]
        assertEquals("Shop", shop["label"])
        assertEquals(mapOf("bausteinsicht_id" to "shop", "bausteinsicht_kind" to "system"), shop["attributes"])
        assertEquals("vertex", shop["type"])
        assertEquals(160L, shop["x"])
        assertEquals(120L, shop["height"])

        val edge = cells[3]
        assertEquals("edge", edge["type"])
        assertEquals("context--shop", edge["source"])
        assertNull(edge["x"])
    }

    @Test
    fun readsCompressedPages() {
        val cells = DiagramCells.parseFile(file()).listCells("Container View")
        assertEquals("API & Co", cells.single { it["id"] == "api" }["label"])
    }

    @Test
    fun updatesGeometryAndStyleKeepingAttributesAndOtherPages() {
        val cells = DiagramCells.parseFile(file())
        cells.updateCells(
            "view-context", listOf(
                DiagramCells.CellChange("context--shop", x = 200.0, y = 240.5, styleUpdates = mapOf("fillColor" to "#dae8fc", "shadow" to "1")),
                DiagramCells.CellChange("context--shop-title", style = "text;fontSize=16;"),
            )
        )
        val xml = cells.toXml()
        val reread = DiagramCells.parseFile(xml)

        val shop = reread.listCells("view-context").single { it["id"] == "context--shop" }
        assertEquals(200L, shop["x"])
        assertEquals(240.5, shop["y"])
        assertEquals(180L, shop["width"])
        assertEquals("rounded=1;fillColor=#dae8fc;shadow=1;", shop["style"])
        assertEquals(mapOf("bausteinsicht_id" to "shop", "bausteinsicht_kind" to "system"), shop["attributes"])
        assertEquals("text;fontSize=16;", reread.listCells("view-context").single { it["id"] == "context--shop-title" }["style"])

        // The untouched compressed page stays compressed and readable
        assertTrue(xml.contains(compress(containerModel)))
        assertEquals("API & Co", reread.listCells("view-containers").single { it["id"] == "api" }["label"])
    }

    @Test
    fun updatesCompressedPageAndStoresItUncompressed() {
        val cells = DiagramCells.parseFile(file())
        cells.updateCells("Container View", listOf(DiagramCells.CellChange("api", width = 140.0, label = "API")))
        val xml = cells.toXml()
        assertFalse(xml.contains(compress(containerModel)))
        val api = DiagramCells.parseFile(xml).listCells("view-containers").single { it["id"] == "api" }
        assertEquals(140L, api["width"])
        assertEquals("API", api["label"])
        assertEquals(2, DiagramCells.parseFile(xml).pages().size)
    }

    @Test
    fun rejectsAllChangesIfOneCellIsUnknown() {
        val cells = DiagramCells.parseFile(file())
        val before = cells.toXml()
        val e = assertThrows(DiagramCells.CellException::class.java) {
            cells.updateCells("view-context", listOf(
                DiagramCells.CellChange("context--shop", x = 1.0),
                DiagramCells.CellChange("nope", x = 2.0),
            ))
        }
        assertTrue(e.message!!.contains("nope"))
        assertEquals(before, cells.toXml())
    }

    /** draw.io applies moves one by one, and hangs as soon as one of them closes a cycle, even if a later one opens it again. */
    @Test
    fun rejectsCyclesInIntermediateStates() {
        val cells = DiagramCells.parseFile(file())
        val before = cells.toXml()
        // shop is the parent of its title: moving shop under the title first is a cycle, until the title moves away
        for (batch in listOf(
            listOf(DiagramCells.CellChange("context--shop", parent = "context--shop-title"), DiagramCells.CellChange("context--shop-title", parent = "1")),
            listOf(DiagramCells.CellChange("context--shop", parent = "context--shop-title"), DiagramCells.CellChange("context--shop", parent = "1")),
        )) {
            val e = assertThrows(DiagramCells.CellException::class.java) { cells.updateCells("view-context", batch) }
            assertTrue(e.message, e.message!!.contains("cycle"))
            assertEquals(before, cells.toXml())
        }
        // The safe order works: first the title out of shop, then shop under the title
        cells.updateCells("view-context", listOf(
            DiagramCells.CellChange("context--shop-title", parent = "1"),
            DiagramCells.CellChange("context--shop", parent = "context--shop-title"),
        ))
    }

    @Test
    fun rejectsParentCycles() {
        val cells = DiagramCells.parseFile(file())
        val before = cells.toXml()
        // under its own child
        val e = assertThrows(DiagramCells.CellException::class.java) {
            cells.updateCells("view-context", listOf(DiagramCells.CellChange("context--shop", parent = "context--shop-title")))
        }
        assertTrue(e.message!!.contains("cycle"))
        // two cells as each other's parents in one batch
        assertThrows(DiagramCells.CellException::class.java) {
            cells.updateCells("view-context", listOf(
                DiagramCells.CellChange("context--shop", x = 1.0),
                DiagramCells.CellChange("context--shop", parent = "e1"),
                DiagramCells.CellChange("e1", parent = "context--shop"),
            ))
        }
        assertEquals(before, cells.toXml())
    }

    @Test
    fun rejectsUnknownPage() {
        assertThrows(DiagramCells.CellException::class.java) {
            DiagramCells.parseFile(file()).listCells("missing")
        }
    }

    @Test
    fun addsObjectCellWithAttributes() {
        val cells = DiagramCells.parseFile(file())
        cells.addCell("view-context", DiagramCells.NewCell(
            id = "context--mail", label = "Mail", attributes = mapOf("bausteinsicht_id" to "mail", "bausteinsicht_kind" to "external_system"),
            style = "rounded=1;", x = 400.0, y = 100.0, width = 180.0, height = 120.0
        ))
        val mail = DiagramCells.parseFile(cells.toXml()).listCells("view-context").single { it["id"] == "context--mail" }
        assertEquals("Mail", mail["label"])
        assertEquals("mail", (mail["attributes"] as Map<*, *>)["bausteinsicht_id"])
        assertEquals(400L, mail["x"])
        assertEquals("1", mail["parent"])
    }

    @Test
    fun addCellRejectsDuplicateIdAndUnknownParent() {
        val cells = DiagramCells.parseFile(file())
        assertThrows(DiagramCells.CellException::class.java) {
            cells.addCell("view-context", DiagramCells.NewCell(id = "context--shop"))
        }
        assertThrows(DiagramCells.CellException::class.java) {
            cells.addCell("view-context", DiagramCells.NewCell(id = "new", parent = "missing"))
        }
    }

    private val newModel =
        """<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>""" +
            """<mxCell id="n" value="New" parent="1" vertex="1"><mxGeometry width="80" height="40" as="geometry"/></mxCell>""" +
            """</root></mxGraphModel>"""

    @Test
    fun updateDiagramReplacesOnlyTheGivenPage() {
        val updated = DiagramCells.parseFile(DiagramCells.updateDiagram(file(), newModel, "Container View"))
        assertEquals(listOf("view-context", "view-containers"), updated.pages().map { it.id })
        assertEquals(listOf("System Context", "Container View"), updated.pages().map { it.name })
        assertEquals(listOf("1", "n"), updated.listCells("view-containers").map { it["id"] })
        assertEquals(listOf("1", "context--shop", "context--shop-title", "e1"), updated.listCells("view-context").map { it["id"] })
    }

    @Test
    fun updateDiagramRefusesToFlattenMultiPageFiles() {
        val e = assertThrows(DiagramCells.CellException::class.java) { DiagramCells.updateDiagram(file(), newModel, null) }
        assertTrue(e.message!!, e.message!!.contains("2 pages") && e.message!!.contains("Container View"))
    }

    @Test
    fun updateDiagramReplacesTheOnlyPageKeepingItsIdAndName() {
        val single = """<mxfile host="drawio-plugin">$contextPage</mxfile>"""
        val updated = DiagramCells.parseFile(DiagramCells.updateDiagram(single, newModel, null))
        assertEquals(listOf(DiagramCells.Page("view-context", "System Context")), updated.pages())
        assertEquals(listOf("1", "n"), updated.listCells("view-context").map { it["id"] })
    }

    @Test
    fun updateDiagramTakesAWholeFileAsIs() {
        val whole = """<mxfile host="x"><diagram id="a" name="A">$newModel</diagram><diagram id="b" name="B">$newModel</diagram></mxfile>"""
        assertEquals(whole, DiagramCells.updateDiagram(file(), whole, null))
        assertThrows(DiagramCells.CellException::class.java) { DiagramCells.updateDiagram(file(), whole, "A") }
    }

    @Test
    fun updateDiagramRejectsOtherContent() {
        assertThrows(DiagramCells.CellException::class.java) { DiagramCells.updateDiagram(file(), "<svg/>", null) }
        assertThrows(DiagramCells.CellException::class.java) { DiagramCells.updateDiagram(file(), newModel, "nope") }
    }

    @Test
    fun mergeStyleSetsReplacesAndRemovesKeys() {
        assertEquals("text;html=1;fontSize=16;shadow=1;",
            DiagramCells.mergeStyle("text;html=1;fontSize=14;strokeColor=none", mapOf("fontSize" to "16", "strokeColor" to null, "shadow" to "1")))
        assertEquals("", DiagramCells.mergeStyle("a=1;", mapOf("a" to null)))
    }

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
