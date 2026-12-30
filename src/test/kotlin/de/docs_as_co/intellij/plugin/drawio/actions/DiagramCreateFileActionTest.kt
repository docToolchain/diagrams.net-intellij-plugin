package de.docs_as_co.intellij.plugin.drawio.actions

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * Regression tests for issue #365: creating a diagram from a bundled
 * internal file template must not fail with
 * "Unknown bundled file template ... register it in plugin.xml via <internalFileTemplate/>".
 */
class DiagramCreateFileActionTest : BasePlatformTestCase() {

    private fun create(name: String, templateName: String): PsiFile? {
        val directory = myFixture.psiManager.findDirectory(myFixture.tempDirFixture.findOrCreateDir("diagrams"))!!
        // Like the IDE: the action runs in a write command, which may still change the document when it ends
        return WriteCommandAction.writeCommandAction(project).compute<PsiFile?, RuntimeException> {
            DiagramCreateFileAction().createFile(name, templateName, directory)
        }
    }

    fun testCreateXmlDiagram() {
        val file = create("architecture", "xml")
        assertNotNull(file)
        assertEquals("architecture.drawio", file!!.name)
        assertTrue(file.text.contains("<mxfile"))
    }

    fun testCreateEditableSvgDiagram() {
        val file = create("architecture", "editable-svg")
        assertNotNull(file)
        assertEquals("architecture.drawio.svg", file!!.name)
        assertTrue(file.text.contains("<svg"))
    }

    /**
     * The diagram editor writes its changes directly to disk. If the template text were also in a document that the
     * IDE changes in memory, the first edit would end in a "File Cache Conflict" dialog.
     */
    fun testCreatedTextDiagramsAreSavedToDisk() {
        for ((name, template, marker) in listOf(
            Triple("saved-xml", "xml", "<mxfile"),
            Triple("saved-svg", "editable-svg", "<svg"),
        )) {
            val file = create(name, template)!!.virtualFile
            // Any document would be a second, in-memory copy that IntelliJ may still change after creation
            assertNull("$template: document created", FileDocumentManager.getInstance().getCachedDocument(file))
            assertTrue("$template: template not on disk", String(file.contentsToByteArray()).contains(marker))
        }
    }

    /** Like other "New File" actions, a name with slashes creates the missing directories. */
    fun testCreatesSubdirectoriesFromTheName() {
        for ((name, template, expected) in listOf(
            Triple("docs/arch", "xml", "diagrams/docs/arch.drawio"),
            Triple("docs/svg/arch", "editable-svg", "diagrams/docs/svg/arch.drawio.svg"),
            Triple("docs/png/arch", "editable-png", "diagrams/docs/png/arch.drawio.png"),
        )) {
            val file = create(name, template)
            assertNotNull("$template: no file", file)
            assertTrue("$template: ${file!!.virtualFile.path}", file.virtualFile.path.endsWith("/$expected"))
        }
    }

    /** An extension the user typed is kept, so the new name is never "plain.svg.drawio.svg". */
    fun testKeepsTypedExtensions() {
        assertEquals("plain.svg", create("plain.svg", "editable-svg")!!.name)
        assertEquals("plain.png", create("plain.png", "editable-png")!!.name)
        assertEquals("short.dio.svg", create("short.dio.svg", "editable-svg")!!.name)
        assertEquals("plain.drawio", create("plain.drawio", "xml")!!.name)
    }

    /** A typed diagram suffix is not doubled: "arch.drawio" as SVG becomes "arch.drawio.svg". */
    fun testDoesNotDoubleTypedDiagramSuffixes() {
        assertEquals("arch.drawio.svg", create("arch.drawio", "editable-svg")!!.name)
        assertEquals("arch.drawio.png", create("arch.drawio", "editable-png")!!.name)
        assertEquals("short.dio.svg", create("short.dio", "editable-svg")!!.name)
        assertEquals("short.dio.png", create("short.dio", "editable-png")!!.name)
    }

    fun testCreateEditablePngDiagram() {
        val file = create("architecture", "editable-png")
        assertNotNull(file)
        assertEquals("architecture.drawio.png", file!!.name)
        assertTrue(file.virtualFile.length > 0)
    }
}
