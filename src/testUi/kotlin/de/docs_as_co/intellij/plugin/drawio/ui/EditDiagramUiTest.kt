package de.docs_as_co.intellij.plugin.drawio.ui

import com.google.gson.JsonObject
import com.intellij.driver.client.Driver
import com.intellij.driver.sdk.openFile
import com.intellij.driver.sdk.ui.components.common.ideFrame
import com.intellij.driver.sdk.waitFor
import com.intellij.ide.starter.driver.engine.runIdeWithDriver
import com.intellij.ide.starter.ide.IDETestContext
import com.intellij.ide.starter.models.IdeInfo
import com.intellij.ide.starter.models.TestCase
import com.intellij.ide.starter.project.LocalProjectInfo
import com.intellij.ide.starter.runner.Starter
import com.intellij.tools.ide.starter.product.idea.ultimate.IdeaUltimate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.zip.Inflater
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.walk
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The bundled diagrams.net must load in the editor, apply changes and save them back in the file's format.
 * The change goes through the MCP cell tools, which drive draw.io's model API in the open editor,
 * so this covers loading, the embed protocol, the plugin's index.html patches, autosave and export.
 */
class EditDiagramUiTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun editsSvgAndMultiPageDiagramsInTheEditor() {
        val project = tempDir.resolve("edit-project").createDirectories()
        project.resolve("single.drawio.svg").writeText(editableSvg(page("p1", "Page 1", cell("c1", "Before"))))
        project.resolve("multi.drawio").writeText(
            mxfile(page("p1", "First", cell("a", "Untouched")) + page("p2", "Second", cell("b", "Before")))
        )
        project.resolve("closed.drawio").writeText(mxfile(page("p1", "Page 1", cell("k", "Before open"))))
        project.resolve("notes.txt").writeText("not a diagram")
        // Pages without an id (hand-written or generated files): draw.io gives them random ids when loading
        project.resolve("noid.drawio").writeText(
            """<mxfile><diagram name="Only"><mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>${cell("n", "Before noid")}</root></mxGraphModel></diagram></mxfile>"""
        )
        // A bare graph model (no <mxfile>) and an empty file: draw.io opens both
        project.resolve("bare.drawio").writeText(
            """<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>${cell("m", "Before bare")}</root></mxGraphModel>"""
        )
        project.resolve("empty.drawio").writeText("")
        // Multi-page SVG as the drawio CLI 33 writes it (-x -f svg -a -e -u): all pages rendered, the mxfile once on <svg content>
        project.resolve("multipage.drawio.svg").writeText(javaClass.getResource("/multipage.drawio.svg")!!.readText())
        project.resolve("cycle.drawio").writeText(mxfile(page("p1", "Page 1", cell("x", "X") + cell("y", "Y"))))
        val outside = tempDir.resolve("outside").createDirectories().resolve("secret.drawio")
        outside.writeText(mxfile(page("p1", "Page 1", cell("s", "Secret"))))
        Files.createSymbolicLink(project.resolve("link.drawio"), outside)
        val port = ServerSocket(0).use { it.localPort }

        val context = Starter.newContext(
            "editDiagram",
            TestCase(IdeInfo.IdeaUltimate, LocalProjectInfo(project)).withBuildNumber(System.getProperty("ui.test.ide.build")),
        )
        context.pluginConfigurator.installPluginFromPath(Path.of(System.getProperty("path.to.build.plugin")))
        context.quietStart()
        context.enableMcpServer(port)
        context.applyVMOptionsPatch {
            // In a container Chromium cannot create user namespaces for its sandbox, and the IDE then suspends JCEF.
            addSystemProperty("ide.browser.jcef.sandbox.enable", false)
            // Same as runTestIde: avoids a blank canvas with out-of-process JCEF (IJPL-184288).
            addSystemProperty("ide.browser.jcef.out-of-process.enabled", false)
        }

        context.runIdeWithDriver().useDriverAndCloseIde {
            ideFrame { waitForIndicators(5.minutes) }

            // open_diagram: opens files of the open project only, and returns an id the other tools accept
            val opened = openDiagram(port, "closed.drawio")
            assertFalse(opened.contains("\"isError\":true"), "open_diagram failed: $opened")
            assertTrue(opened.contains("opened"), opened)
            applyCells(port, "closed.drawio", "p1", """{"id":"k","label":"After open"}""")
            waitFor("closed.drawio holds the change", 60.seconds) {
                decodedDiagram(project.resolve("closed.drawio").readText()).contains("After open")
            }
            // A multi-page SVG keeps all its pages and the single embedded mxfile when one page is edited
            val mpBefore = project.resolve("multipage.drawio.svg").readText()
            assertFalse(openDiagram(port, "multipage.drawio.svg").contains("\"isError\":true"))
            applyCells(port, "multipage.drawio.svg", "p2", """{"id":"b","label":"Edited two"}""")
            waitFor("multipage.drawio.svg holds the change", 60.seconds) {
                decodedDiagram(project.resolve("multipage.drawio.svg").readText()).contains("Edited two")
            }
            val mpAfter = project.resolve("multipage.drawio.svg").readText()
            println("multipage.drawio.svg before: content=${Regex("content=").findAll(mpBefore).count()} diagram=${Regex("&lt;diagram ").findAll(mpBefore).count()} view=${Regex("<view ").findAll(mpBefore).count()} bytes=${mpBefore.length}")
            println("multipage.drawio.svg after:  content=${Regex("content=").findAll(mpAfter).count()} diagram=${Regex("&lt;diagram ").findAll(mpAfter).count()} view=${Regex("<view ").findAll(mpAfter).count()} bytes=${mpAfter.length}")
            val mpContent = mpAfter.substringAfter("content=\"").substringBefore("\"")
            assertEquals(1, Regex("content=").findAll(mpAfter).count(), "The saved SVG must embed the mxfile exactly once")
            // Stored uncompressed like the drawio CLI (-u): readable diffs, and tools read the model without inflating it
            assertTrue(mpContent.contains("&lt;mxGraphModel") && mpContent.contains("Edited two"), "The saved SVG embeds compressed pages: ${mpContent.take(300)}")
            val mpDecoded = decodedDiagram(mpAfter)
            assertEquals(2, Regex("<diagram ").findAll(mpDecoded).count(), "The saved SVG lost a page: $mpDecoded")
            assertTrue(mpDecoded.contains("Page one"), "Page 1 lost its content")
            // The SVG itself still renders every page, each addressable as #<page name> like the CLI export
            val mpRendered = mpAfter.replace(Regex("content=\"[^\"]*\""), "content=...")
            assertTrue(mpRendered.contains("Page one") && mpRendered.contains("Edited two"), "The saved SVG no longer renders all pages")
            assertTrue(mpRendered.contains("<view id=\"Context\"") && mpRendered.contains("<view id=\"Containers\""), "The saved SVG lost the page views")

            // Another tool (e.g. a CLI) overwrites the saved file: the editor shows the new version without asking
            project.resolve("closed.drawio").writeText(mxfile(page("p1", "Page 1", cell("k", "From disk"))))
            val reloadId = diagramId(port, "closed.drawio")
            waitFor("the editor reloads closed.drawio from disk", 60.seconds) {
                mcp(port, """{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"list_cells","arguments":{"id":"$reloadId","page":"p1"}}}""")
                    .contains("From disk")
            }
            assertTrue(openDiagram(port, project.resolve("closed.drawio").toString()).contains("was already open"))
            for (refusedPath in listOf(outside.toString(), "../outside/secret.drawio", "link.drawio", "notes.txt")) {
                val answer = openDiagram(port, refusedPath)
                assertTrue(answer.contains("\"isError\":true"), "open_diagram opened $refusedPath: $answer")
            }
            // A page without an id in the file must still be reachable through the id that list_pages reports
            assertFalse(openDiagram(port, "noid.drawio").contains("\"isError\":true"))
            val noidId = diagramId(port, "noid.drawio")
            val noidPage = Regex(""""id":"([^"]*)"""").find(
                mcp(port, """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"list_pages","arguments":{"id":"$noidId"}}}""")
                    .replace("\\\"", "\"")
            )?.groupValues?.get(1) ?: "?"
            val noidAnswer = updateCells(port, noidId, noidPage, """{"id":"n","label":"After noid"}""")
            assertFalse(noidAnswer.contains("\"isError\":true"), "update_cells on a page without id failed: $noidAnswer")

            // Files that draw.io normalises when loading must work with the cell tools before the first autosave
            for (name in listOf("bare.drawio", "empty.drawio")) {
                assertFalse(openDiagram(port, name).contains("\"isError\":true"))
                val pages = mcp(port, """{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"list_pages","arguments":{"id":"${diagramId(port, name)}"}}}""")
                assertFalse(pages.contains("\"isError\":true"), "list_pages on $name failed: $pages")
            }
            val bareId = diagramId(port, "bare.drawio")
            val barePage = Regex(""""id":"([^"]*)"""").find(
                mcp(port, """{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{"name":"list_pages","arguments":{"id":"$bareId"}}}""")
                    .replace("\\\"", "\"")
            )?.groupValues?.get(1) ?: "?"
            val bareAnswer = updateCells(port, bareId, barePage, """{"id":"m","label":"After bare"}""")
            assertFalse(bareAnswer.contains("\"isError\":true"), "update_cells on a bare graph model failed: $bareAnswer")

            // Two quick calls: the second must be checked against the result of the first, not an older snapshot
            assertFalse(openDiagram(port, "cycle.drawio").contains("\"isError\":true"))
            val cycleId = diagramId(port, "cycle.drawio")
            val first = updateCells(port, cycleId, "p1", """{"id":"x","parent":"y"}""")
            assertFalse(first.contains("\"isError\":true"), "Moving x into y failed: $first")
            val second = updateCells(port, cycleId, "p1", """{"id":"y","parent":"x"}""")
            assertTrue(second.contains("\"isError\":true"), "update_cells created a parent cycle: $second")
            // x is under y now. Moving y under x first is a cycle until x moves away; draw.io would hang on it
            val reordered = updateCells(port, cycleId, "p1", """{"id":"y","parent":"x"},{"id":"x","parent":"1"}""")
            assertTrue(reordered.contains("\"isError\":true"), "update_cells applied a batch with an intermediate cycle: $reordered")
            val safe = updateCells(port, cycleId, "p1", """{"id":"x","parent":"1"},{"id":"y","parent":"x"}""")
            assertFalse(safe.contains("\"isError\":true"), "The editor no longer answers after the refused batch: $safe")

            val closedId = diagramId(port, "closed.drawio")
            val closeAnswer = mcp(port, """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"close_diagram","arguments":{"id":"$closedId"}}}""")
            assertFalse(closeAnswer.contains("\"isError\":true"), "close_diagram failed: $closeAnswer")
            waitFor("closed.drawio is closed", 30.seconds) {
                !mcp(port, """{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"list_diagrams","arguments":{}}}""").contains("File: closed.drawio,")
            }

            openFile("single.drawio.svg", waitForCodeAnalysis = false)
            applyCells(port, "single.drawio.svg", "p1", """{"id":"c1","label":"After SVG"}""")
            waitFor("single.drawio.svg holds the change", 60.seconds) {
                decodedDiagram(project.resolve("single.drawio.svg").readText()).contains("After SVG")
            }

            openFile("multi.drawio", waitForCodeAnalysis = false)
            applyCells(port, "multi.drawio", "p2", """{"id":"b","label":"After page 2"}""")
            waitFor("multi.drawio holds the change", 60.seconds) {
                decodedDiagram(project.resolve("multi.drawio").readText()).contains("After page 2")
            }

            // update_diagram with one page: without 'page' it must refuse instead of dropping the other page
            val multiId = diagramId(port, "multi.drawio")
            val model = """<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>${cell("r", "Replaced page 2")}</root></mxGraphModel>"""
            val refused = updateDiagram(port, multiId, null, model)
            assertTrue(refused.contains("\"isError\":true"), "update_diagram replaced a multi-page diagram without 'page': $refused")
            val replaced = updateDiagram(port, multiId, "Second", model)
            assertFalse(replaced.contains("\"isError\":true"), "update_diagram with 'page' failed: $replaced")
            waitFor("multi.drawio holds the replaced page", 60.seconds) {
                decodedDiagram(project.resolve("multi.drawio").readText()).contains("Replaced page 2")
            }
        }

        val svg = project.resolve("single.drawio.svg").readText()
        // The label is rendered into the SVG itself, not only stored in its embedded diagram.
        assertTrue(svg.substringAfter("content=\"").substringAfter("\"").contains("After SVG"), "The SVG export does not render the new label")
        // The test IDE runs in dark mode. A saved SVG must still look the same in every viewer:
        // its root fixes the light color scheme, so draw.io's light-dark() colors resolve to their light values.
        val svgRoot = Regex("<svg[^>]*>").find(svg)?.value.orEmpty().replace(Regex("content=\"[^\"]*\""), "content=...")
        assertTrue(svgRoot.contains("color-scheme: light;"), "The saved SVG does not fix the light color scheme: $svgRoot")
        // Renderers without light-dark() support (e.g. ImageMagick) fail on it, so saved SVGs use the light values only
        val rendered = svg.replace(Regex("content=\"[^\"]*\""), "content=...")
        assertFalse(rendered.contains("light-dark("), "The saved SVG still uses light-dark()")
        assertFalse(outside.readText().contains("After"), "The file outside the project was changed")
        val multi = decodedDiagram(project.resolve("multi.drawio").readText())
        assertTrue(multi.contains("Untouched") && multi.contains("First"), "The other page was lost")
        assertTrue(Regex("<diagram ").findAll(multi).count() == 2, "The file no longer has two pages")

        val log = context.paths.testHome.walk().filter { it.fileName.toString() == "idea.log" }.joinToString("\n") { it.readText() }
        assertFalse(log.contains("SEVERE") && log.contains("drawio", ignoreCase = true), "The IDE log reports a diagrams.net error")
    }

    /** Calls update_cells until the editor has loaded the diagram and accepts the change. */
    private fun Driver.applyCells(port: Int, fileName: String, page: String, change: String) {
        var lastAnswer = ""
        try {
            applyCellsUntilAccepted(port, fileName, page, change) { lastAnswer = it }
        } catch (e: Exception) {
            throw AssertionError("update_cells on $fileName did not succeed, last answer: $lastAnswer", e)
        }
    }

    private fun Driver.applyCellsUntilAccepted(port: Int, fileName: String, page: String, change: String, answer: (String) -> Unit) {
        var lastAnswer: String
        waitFor("update_cells on $fileName succeeds", 90.seconds) {
            val list = mcp(port, """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"list_diagrams","arguments":{}}}""")
            // One line per open diagram: "- ID: <id>, File: <name>, Path: ..."
            val id = Regex("""ID: ([^,]+), File: ${Regex.escape(fileName)},""").find(list)?.groupValues?.get(1)
                ?: return@waitFor false.also { answer(list) }
            lastAnswer = mcp(
                port,
                """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"update_cells","arguments":{"id":"$id","page":"$page","changes":[$change]}}}""",
            )
            answer(lastAnswer)
            !lastAnswer.contains("\"isError\":true")
        }
    }

    private fun diagramId(port: Int, fileName: String): String {
        val list = mcp(port, """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"list_diagrams","arguments":{}}}""")
        return Regex("""ID: ([^,]+), File: ${Regex.escape(fileName)},""").find(list)?.groupValues?.get(1)
            ?: throw AssertionError("$fileName is not open: $list")
    }

    private fun updateDiagram(port: Int, id: String, page: String?, xml: String): String {
        val arguments = JsonObject().apply {
            addProperty("id", id)
            addProperty("xml", xml)
            page?.let { addProperty("page", it) }
        }
        return mcp(port, """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"update_diagram","arguments":$arguments}}""")
    }

    private fun updateCells(port: Int, id: String, page: String, change: String): String = mcp(
        port,
        """{"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"update_cells","arguments":{"id":"$id","page":"$page","changes":[$change]}}}""",
    )

    private fun openDiagram(port: Int, path: String): String {
        val arguments = JsonObject().apply { addProperty("path", path) }
        return mcp(port, """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"open_diagram","arguments":$arguments}}""")
    }

    private fun mcp(port: Int, body: String): String = try {
        val connection = URI("http://127.0.0.1:$port/mcp").toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 2000
        connection.readTimeout = 60000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray()) }
        (if (connection.responseCode == 200) connection.inputStream else connection.errorStream).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        "\"isError\":true ${e.message}"
    }

    private fun IDETestContext.enableMcpServer(port: Int) {
        val options = paths.configDir.resolve("options").createDirectories()
        options.resolve("diagramsNet.xml").writeText(
            """
            <application>
              <component name="DiagramsApplicationSettings">
                <DiagramsSettings mcpServerEnabled="true" mcpServerPort="$port" />
              </component>
            </application>
            """.trimIndent()
        )
    }

    /** No tips, no trust dialog, no settings import. */
    private fun IDETestContext.quietStart() {
        removeMigrateConfigAndCreateStubFile()
        applyVMOptionsPatch {
            addSystemProperty("ide.show.tips.on.startup.default.value", false)
            addSystemProperty("idea.trust.all.projects", true)
        }
    }

    private fun cell(id: String, label: String) =
        """<mxCell id="$id" value="$label" style="rounded=1;" parent="1" vertex="1"><mxGeometry x="40" y="40" width="160" height="60" as="geometry"/></mxCell>"""

    private fun page(id: String, name: String, cells: String) =
        """<diagram id="$id" name="$name"><mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>$cells</root></mxGraphModel></diagram>"""

    private fun mxfile(pages: String) = """<mxfile host="drawio-plugin">$pages</mxfile>"""

    private fun editableSvg(pages: String): String {
        val content = mxfile(pages).replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        return """<svg xmlns="http://www.w3.org/2000/svg" width="200" height="100" content="$content"><rect width="200" height="100" fill="white"/></svg>"""
    }

    /** The mxfile XML of a .drawio file or of an editable SVG, with compressed pages decoded. */
    private fun decodedDiagram(text: String): String {
        val xml = if (text.contains("<svg")) {
            text.substringAfter("content=\"").substringBefore("\"")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#10;", "\n").replace("&amp;", "&")
        } else text
        return Regex("""(<diagram[^>]*>)([^<]+)(</diagram>)""").replace(xml) { m ->
            m.groupValues[1] + inflate(m.groupValues[2].trim()) + m.groupValues[3]
        }
    }

    private fun inflate(base64: String): String = try {
        val inflater = Inflater(true).apply { setInput(Base64.getDecoder().decode(base64)) }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!inflater.finished()) {
            val n = inflater.inflate(buffer)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buffer, 0, n)
        }
        URLDecoder.decode(out.toString(Charsets.UTF_8), Charsets.UTF_8)
    } catch (e: Exception) {
        base64
    }
}
