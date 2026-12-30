package de.docs_as_co.intellij.plugin.drawio.mcp

import de.docs_as_co.intellij.plugin.drawio.mcp.DiagramPathGuard.RefusedException
import de.docs_as_co.intellij.plugin.drawio.mcp.DiagramPathGuard.Root
import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Path

class DiagramPathGuardTest : TestCase() {

    private lateinit var tmp: Path
    private lateinit var project: Path
    private lateinit var outside: Path
    private lateinit var roots: List<Root>

    override fun setUp() {
        super.setUp()
        tmp = Files.createTempDirectory("guard").toRealPath()
        project = Files.createDirectories(tmp.resolve("project"))
        outside = Files.createDirectories(tmp.resolve("outside"))
        Files.writeString(project.resolve("arch.drawio"), "<mxfile/>")
        Files.writeString(outside.resolve("secret.drawio"), "<mxfile/>")
        roots = listOf(Root("demo", project))
    }

    override fun tearDown() {
        tmp.toFile().deleteRecursively()
        super.tearDown()
    }

    fun testAllowsFilesInsideARoot() {
        val allowed = DiagramPathGuard.resolve(project.resolve("arch.drawio").toString(), roots)
        assertEquals(project.resolve("arch.drawio"), allowed.file)
        assertEquals("demo", allowed.root.project)
    }

    fun testResolvesRelativePathsAgainstTheRoots() {
        val other = Files.createDirectories(tmp.resolve("other"))
        val allowed = DiagramPathGuard.resolve("arch.drawio", listOf(Root("other", other)) + roots)
        assertEquals(project.resolve("arch.drawio"), allowed.file)
    }

    fun testRefusesFilesOutsideAllRoots() {
        val e = refused(outside.resolve("secret.drawio").toString())
        assertTrue(e.message, e.message!!.contains("outside the projects"))
        assertTrue(e.message, e.message!!.contains("$project (project demo)"))
    }

    fun testRefusesDotDotEscapes() {
        refused(project.resolve("../outside/secret.drawio").toString())
        refused("../outside/secret.drawio")
    }

    fun testRefusesSymlinksLeavingARoot() {
        Files.createSymbolicLink(project.resolve("link.drawio"), outside.resolve("secret.drawio"))
        Files.createSymbolicLink(project.resolve("linkdir"), outside)
        refused(project.resolve("link.drawio").toString())
        refused(project.resolve("linkdir/secret.drawio").toString())
    }

    fun testAllowsARootReachedThroughASymlink() {
        val linkedRoot = Files.createSymbolicLink(tmp.resolve("linked-project"), project)
        val allowed = DiagramPathGuard.resolve(linkedRoot.resolve("arch.drawio").toString(), listOf(Root("demo", linkedRoot)))
        assertEquals(project.resolve("arch.drawio"), allowed.file)
    }

    fun testRefusesMissingFilesAndDirectories() {
        assertTrue(refused(project.resolve("missing.drawio").toString()).message!!.startsWith("File not found"))
        refused(project.toString())
    }

    fun testNamesTheInnermostRoot() {
        val module = Files.createDirectories(project.resolve("module"))
        Files.writeString(module.resolve("m.drawio"), "<mxfile/>")
        val allowed = DiagramPathGuard.resolve(module.resolve("m.drawio").toString(), roots + Root("module", module))
        assertEquals("module", allowed.root.project)
    }

    fun testRefusesWhenNoRootIsOpen() {
        assertTrue(refusedWith(project.resolve("arch.drawio").toString(), emptyList()).message!!.contains("No project"))
    }

    private fun refused(path: String) = refusedWith(path, roots)

    private fun refusedWith(path: String, roots: List<Root>): RefusedException = try {
        DiagramPathGuard.resolve(path, roots)
        fail("'$path' should be refused")
        throw AssertionError()
    } catch (e: RefusedException) {
        e
    }
}
