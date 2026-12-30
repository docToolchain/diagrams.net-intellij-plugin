package de.docs_as_co.intellij.plugin.drawio.ui

import com.intellij.driver.client.Driver
import com.intellij.driver.sdk.invokeAction
import com.intellij.driver.sdk.ui.components.common.ideFrame
import com.intellij.driver.sdk.ui.components.common.toolwindows.projectView
import com.intellij.driver.sdk.ui.ui
import com.intellij.driver.sdk.waitFor
import com.intellij.ide.starter.driver.engine.runIdeWithDriver
import com.intellij.ide.starter.ide.IDETestContext
import com.intellij.ide.starter.models.IdeInfo
import com.intellij.ide.starter.models.TestCase
import com.intellij.ide.starter.project.LocalProjectInfo
import com.intellij.ide.starter.runner.Starter
import com.intellij.tools.ide.starter.product.idea.ultimate.IdeaUltimate
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.readText
import kotlin.io.path.walk
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Issue #365: *New → diagrams.net File* must create XML, SVG and PNG diagrams in a real IDE,
 * without "Unknown bundled file template".
 */
class CreateDiagramFileUiTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun createsDiagramFilesOfAllKinds() {
        val project = tempDir.resolve("diagrams-project").createDirectories()
        val context = Starter.newContext(
            "createDiagramFile",
            TestCase(IdeInfo.IdeaUltimate, LocalProjectInfo(project)).withBuildNumber(System.getProperty("ui.test.ide.build")),
        )
        context.pluginConfigurator.installPluginFromPath(Path.of(System.getProperty("path.to.build.plugin")))
        context.quietStart()

        context.runIdeWithDriver().useDriverAndCloseIde {
            ideFrame { waitForIndicators(5.minutes) }
            // The dialog lists "Editable SVG file", "Editable PNG file" and "XML file"; Down moves through the kinds.
            createDiagram("svg-diagram", downs = 0)
            waitForFile(project.resolve("svg-diagram.drawio.svg"))
            createDiagram("png-diagram", downs = 1)
            waitForFile(project.resolve("png-diagram.drawio.png"))
            createDiagram("xml-diagram", downs = 2)
            waitForFile(project.resolve("xml-diagram.drawio"))
        }

        assertTrue(project.resolve("svg-diagram.drawio.svg").readText().contains("<svg"))
        assertTrue(project.resolve("xml-diagram.drawio").readText().contains("<mxfile"))
        assertTrue(project.resolve("png-diagram.drawio.png").fileSize() > 0)
        val log = context.paths.testHome.walk().filter { it.fileName.toString() == "idea.log" }.joinToString("\n") { it.readText() }
        assertTrue(!log.contains("Unknown bundled file template"), "The IDE log reports an unknown file template")
    }

    /** Runs *New → diagrams.net File* on the project root, picks a kind and confirms the name. */
    private fun Driver.createDiagram(name: String, downs: Int) {
        ideFrame {
            projectView {
                projectViewTree.clickRow(0)
                invokeAction("DiagramsNetNewFile", now = false, component = projectViewTree.component)
            }
        }
        // A popup without a window title: find it by its header text.
        waitFor("The popup 'New diagrams.net File' is open", 30.seconds) {
            ui.x { byVisibleText("New diagrams.net File") }.present()
        }
        ui.keyboard {
            typeText(name, delayBetweenCharsInMs = 20)
            repeat(downs) { down() }
            enter()
        }
    }

    private fun waitForFile(file: Path) = waitFor("$file exists", 30.seconds) { file.exists() }

    /** No tips, no trust dialog, no settings import. */
    private fun IDETestContext.quietStart() {
        removeMigrateConfigAndCreateStubFile()
        applyVMOptionsPatch {
            addSystemProperty("ide.show.tips.on.startup.default.value", false)
            addSystemProperty("idea.trust.all.projects", true)
        }
    }
}
