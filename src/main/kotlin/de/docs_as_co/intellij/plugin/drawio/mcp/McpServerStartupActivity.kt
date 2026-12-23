package de.docs_as_co.intellij.plugin.drawio.mcp

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/**
 * Starts the MCP server (if enabled in the settings) as soon as a project is open.
 * Without this, the application service would only be created when the first
 * diagram editor opens, and MCP clients would get "connection refused" until then.
 */
class McpServerStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        DiagramMcpService.instance.ensureStartedIfEnabled()
    }
}
