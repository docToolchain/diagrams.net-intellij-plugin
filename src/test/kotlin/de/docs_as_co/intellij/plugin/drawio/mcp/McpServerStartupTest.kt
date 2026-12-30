package de.docs_as_co.intellij.plugin.drawio.mcp

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.docs_as_co.intellij.plugin.drawio.settings.DiagramsApplicationSettings
import de.docs_as_co.intellij.plugin.drawio.settings.DiagramsSettings
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/**
 * The MCP server must be reachable as soon as a project is open,
 * not only after the first diagram editor has been opened.
 */
class McpServerStartupTest : BasePlatformTestCase() {

    private lateinit var originalSettings: DiagramsSettings
    private var port = 0

    override fun setUp() {
        super.setUp()
        originalSettings = DiagramsApplicationSettings.instance.getDiagramsSettings()
        port = ServerSocket(0).use { it.localPort }
        // A non-default port is used as-is (no per-IDE offset)
        DiagramsApplicationSettings.instance.setDiagramsPreviewSettings(
            DiagramsSettings(originalSettings.uiTheme, originalSettings.uiMode, true, port)
        )
    }

    override fun tearDown() {
        try {
            DiagramMcpService.instance.stopServer()
            DiagramsApplicationSettings.instance.setDiagramsPreviewSettings(originalSettings)
        } finally {
            super.tearDown()
        }
    }

    fun testServerStartsWithProjectWithoutOpeningAnEditor() {
        runBlocking { McpServerStartupActivity().execute(project) }

        val service = waitUntilRunning()
        assertEquals(port, service.getActualPort())
        assertTrue(initialize(port).isNotEmpty())
    }

    fun testConcurrentStartsCreateOnlyOneServer() {
        // e.g. several projects opened at IDE startup: release all starts at the same moment.
        // A competing start hits "Address already in use". In production it then binds a
        // fallback port; in tests LOG.error throws inside the server thread instead.
        // So both a server answering on a fallback port and an error in a background thread count as failure.
        val backgroundErrors = CopyOnWriteArrayList<Throwable>()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> backgroundErrors += e }
        try {
            val starts = 8
            val go = CountDownLatch(1)
            val threads = (1..starts).map {
                Thread {
                    go.await()
                    runBlocking { McpServerStartupActivity().execute(project) }
                }.apply { start() }
            }
            go.countDown()
            threads.forEach { it.join() }

            val service = waitUntilRunning()
            Thread.sleep(1000) // give competing starts the chance to fail or bind fallback ports
            assertEquals(port, service.getActualPort())
            for (fallback in port + 1..port + starts) {
                // Other processes may use these ports, so check for our server, not for a free port.
                assertFalse("A second MCP server must not run on the fallback port $fallback", answersMcp(fallback))
            }
            assertTrue("Competing server starts failed: ${backgroundErrors.map { it.message }}", backgroundErrors.isEmpty())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    /** The settings dialog stops the server while it is still starting (user disabled it or changed the port). */
    fun testStopWhileStartingWins() {
        val service = DiagramMcpService.instance
        service.stopServer()
        for (round in 1..5) {
            assertTrue(service.startServer(port))
            service.stopServer()
            Thread.sleep(500) // a start that ignored the stop would have bound the port by now
            assertFalse("Round $round: the server runs although it was stopped while starting", service.isServerRunning())
            assertFalse("Round $round: a stopped server still answers", answersMcp(port))
        }
    }

    /** Disabled and enabled again with another port while starting: the server must end up on the new port. */
    fun testRestartWithNewPortWhileStarting() {
        val service = DiagramMcpService.instance
        service.stopServer()
        val newPort = ServerSocket(0).use { it.localPort }
        assertTrue(service.startServer(port))
        service.stopServer()
        service.startServer(newPort)
        val running = waitUntilRunning()
        Thread.sleep(500)
        assertEquals(newPort, running.getActualPort())
        assertFalse("The server still answers on the old port", answersMcp(port))
    }

    fun testServerInfoReportsPluginVersion() {
        runBlocking { McpServerStartupActivity().execute(project) }
        waitUntilRunning()

        @Suppress("UNCHECKED_CAST")
        val serverInfo = (jacksonObjectMapper().readValue(initialize(port), Map::class.java)["result"] as Map<String, Any>)["serverInfo"] as Map<String, Any>
        val expected = PluginManagerCore.getPlugin(PluginId.getId("de.docs_as_co.intellij.plugin.diagramsnet"))!!.version
        assertEquals(expected, serverInfo["version"])
    }

    fun testCellToolsAreListedAndRejectUnknownDiagrams() {
        runBlocking { McpServerStartupActivity().execute(project) }
        waitUntilRunning()

        val tools = post(port, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        for (name in listOf("list_pages", "list_cells", "update_cells", "add_cell")) {
            assertTrue("Tool $name missing", tools.contains("\"$name\""))
        }

        val call = post(port, """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"list_cells","arguments":{"id":"nope","page":"p"}}}""")
        assertTrue(call, call.contains("\"isError\":true") && call.contains("Diagram not found"))
    }

    private fun waitUntilRunning(): DiagramMcpService {
        val service = DiagramMcpService.instance
        val deadline = System.currentTimeMillis() + 10_000
        while (!service.isServerRunning() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        assertTrue("MCP server did not start", service.isServerRunning())
        return service
    }

    private fun initialize(port: Int): String =
        post(port, """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")

    private fun post(port: Int, body: String): String {
        val connection = URI("http://127.0.0.1:$port/mcp").toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use {
            it.write(body.toByteArray())
        }
        assertEquals(200, connection.responseCode)
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    /** True if an MCP server answers `initialize` on [port]. */
    private fun answersMcp(port: Int): Boolean =
        try {
            val connection = URI("http://127.0.0.1:$port/mcp").toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = 500
            connection.readTimeout = 2000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use {
                it.write("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""".toByteArray())
            }
            connection.responseCode == 200 && connection.inputStream.bufferedReader().use { it.readText() }.contains("serverInfo")
        } catch (e: Exception) {
            false
        }
}
