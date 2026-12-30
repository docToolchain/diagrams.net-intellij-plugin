package de.docs_as_co.intellij.plugin.drawio.mcp

import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Decides whether an MCP client may open a file: only files inside a content root of a project
 * open in this IDE instance. Without this limit, open_diagram plus get_diagram_by_id would let a
 * client read any file on disk, bypassing the permissions of its own file tools.
 *
 * Paths are compared after resolving symlinks and "..", so neither can be used to leave a root.
 */
object DiagramPathGuard {

    /** A content root of an open project; [owner] is handed back unchanged (e.g. the Project). */
    data class Root(val project: String, val path: Path, val owner: Any? = null)

    /** A file that may be opened, with the root that allows it. */
    data class Allowed(val file: Path, val root: Root)

    class RefusedException(message: String) : Exception(message)

    /**
     * Resolve [path] against [roots]. A relative path is resolved against each root in turn.
     * @throws RefusedException if the file does not exist or lies outside every root
     */
    fun resolve(path: String, roots: List<Root>): Allowed {
        val realRoots = roots.mapNotNull { root -> realPath(root.path)?.let { root.copy(path = it) } }
        if (realRoots.isEmpty()) {
            throw RefusedException("No project with a local content root is open in this IDE.")
        }
        val requested = try {
            Path.of(path)
        } catch (e: InvalidPathException) {
            throw RefusedException("Invalid path '$path': ${e.message}")
        }
        val candidates = if (requested.isAbsolute) listOf(requested) else realRoots.map { it.path.resolve(requested) }
        val existing = candidates.mapNotNull { realPath(it) }.filter { Files.isRegularFile(it) }
        if (existing.isEmpty()) {
            throw RefusedException("File not found: '$path'." + allowedRoots(realRoots))
        }
        for (file in existing) {
            // The innermost root names the project best when roots are nested
            realRoots.filter { file.startsWith(it.path) }.maxByOrNull { it.path.nameCount }?.let {
                return Allowed(file, it)
            }
        }
        throw RefusedException("'$path' is outside the projects open in this IDE." + allowedRoots(realRoots))
    }

    private fun allowedRoots(roots: List<Root>) =
        " Allowed roots: " + roots.joinToString(", ") { "${it.path} (project ${it.project})" }

    private fun realPath(path: Path): Path? = try {
        path.toRealPath()
    } catch (e: Exception) {
        null
    }
}
