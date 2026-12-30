package de.docs_as_co.intellij.plugin.drawio.mcp

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.io.StringWriter
import java.net.URLDecoder
import java.util.Base64
import java.util.zip.Inflater
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Cell-level access to one page of a (multi-page) draw.io file.
 *
 * MCP clients can read and change single cells instead of sending the whole file.
 * Only the addressed page is touched; all other pages stay as they are.
 */
class DiagramCells private constructor(private val doc: Document) {

    data class Page(val id: String, val name: String)

    /** Change of one existing cell; null fields stay unchanged. */
    data class CellChange(
        val id: String,
        val x: Double? = null,
        val y: Double? = null,
        val width: Double? = null,
        val height: Double? = null,
        /** Replaces the whole style. */
        val style: String? = null,
        /** Sets single style keys; a null value removes the key. Applied after [style]. */
        val styleUpdates: Map<String, String?>? = null,
        val parent: String? = null,
        val label: String? = null,
    )

    /** A new vertex. With [attributes], the cell is wrapped in an `<object>` (like Bausteinsicht cells). */
    data class NewCell(
        val id: String,
        val parent: String = "1",
        val label: String = "",
        val attributes: Map<String, String> = emptyMap(),
        val style: String = "",
        val x: Double = 0.0,
        val y: Double = 0.0,
        val width: Double = 120.0,
        val height: Double = 60.0,
    )

    class CellException(message: String) : Exception(message)

    fun pages(): List<Page> = diagrams().mapIndexed { i, d ->
        Page(d.getAttribute("id").ifEmpty { i.toString() }, d.getAttribute("name"))
    }

    /** Resolve a page by id or name (exact match, id first). */
    fun page(idOrName: String): Page {
        val all = pages()
        return all.firstOrNull { it.id == idOrName }
            ?: all.firstOrNull { it.name == idOrName }
            ?: throw CellException("Page not found: '$idOrName'. Pages: ${all.joinToString { "${it.id} (${it.name})" }}")
    }

    fun listCells(page: String): List<Map<String, Any>> {
        val root = rootOf(page)
        return cellNodes(root).mapNotNull { node ->
            val cell = mxCellOf(node)
            val parent = cell.getAttribute("parent")
            if (parent.isEmpty()) return@mapNotNull null // the root cell "0"
            val result = linkedMapOf<String, Any>("id" to node.getAttribute("id"), "parent" to parent)
            val label = if (node === cell) cell.getAttribute("value") else node.getAttribute("label")
            if (label.isNotEmpty()) result["label"] = label
            if (node !== cell) {
                val attributes = linkedMapOf<String, String>()
                for (i in 0 until node.attributes.length) {
                    val a = node.attributes.item(i)
                    if (a.nodeName != "id" && a.nodeName != "label") attributes[a.nodeName] = a.nodeValue
                }
                if (attributes.isNotEmpty()) result["attributes"] = attributes
            }
            when {
                cell.getAttribute("vertex") == "1" -> result["type"] = "vertex"
                cell.getAttribute("edge") == "1" -> {
                    result["type"] = "edge"
                    cell.getAttribute("source").takeIf { it.isNotEmpty() }?.let { result["source"] = it }
                    cell.getAttribute("target").takeIf { it.isNotEmpty() }?.let { result["target"] = it }
                }
                else -> result["type"] = "layer"
            }
            geometryOf(cell)?.let { g ->
                for (key in listOf("x", "y", "width", "height")) {
                    g.getAttribute(key).takeIf { it.isNotEmpty() }?.let { result[key] = number(it) }
                }
            }
            cell.getAttribute("style").takeIf { it.isNotEmpty() }?.let { result["style"] = it }
            result
        }
    }

    /** Apply all changes, or none if one of them is invalid. */
    fun updateCells(page: String, changes: List<CellChange>) {
        val root = rootOf(page)
        val byId = cellNodes(root).associateBy { it.getAttribute("id") }
        for (change in changes) {
            if (change.id !in byId) throw CellException("Cell not found on page '$page': ${change.id}")
            if (change.parent != null && change.parent !in byId) throw CellException("Parent not found on page '$page': ${change.parent}")
            if (change.parent == change.id) throw CellException("A cell cannot be its own parent: ${change.id}")
        }
        // draw.io applies the moves one by one, and its ancestor checks hang as soon as one of them closes a cycle,
        // even if a later move would open it again. So check each move in request order.
        val parents = byId.mapValues { (_, node) -> mxCellOf(node).getAttribute("parent") }.toMutableMap()
        for (change in changes) {
            val parent = change.parent ?: continue
            parents[change.id] = parent
            val seen = mutableSetOf(change.id)
            var current: String? = parent
            while (!current.isNullOrEmpty()) {
                if (!seen.add(current)) {
                    throw CellException("Moving ${change.id} would create a parent cycle via $current " +
                        "(changes are applied in the given order; move a cell out of the other one first)")
                }
                current = parents[current]
            }
        }
        for (change in changes) {
            val node = byId.getValue(change.id)
            val cell = mxCellOf(node)
            if (change.x != null || change.y != null || change.width != null || change.height != null) {
                val g = geometryOf(cell) ?: doc.createElement("mxGeometry").also {
                    it.setAttribute("as", "geometry")
                    cell.appendChild(it)
                }
                change.x?.let { g.setAttribute("x", format(it)) }
                change.y?.let { g.setAttribute("y", format(it)) }
                change.width?.let { g.setAttribute("width", format(it)) }
                change.height?.let { g.setAttribute("height", format(it)) }
            }
            var style = change.style ?: cell.getAttribute("style")
            change.styleUpdates?.let { style = mergeStyle(style, it) }
            if (change.style != null || change.styleUpdates != null) cell.setAttribute("style", style)
            change.parent?.let { cell.setAttribute("parent", it) }
            change.label?.let { if (node === cell) cell.setAttribute("value", it) else node.setAttribute("label", it) }
        }
    }

    fun addCell(page: String, newCell: NewCell) {
        val root = rootOf(page)
        val ids = cellNodes(root).map { it.getAttribute("id") }.toSet()
        if (newCell.id.isEmpty()) throw CellException("Cell id must not be empty")
        if (newCell.id in ids) throw CellException("Cell id already exists on page '$page': ${newCell.id}")
        if (newCell.parent !in ids) throw CellException("Parent not found on page '$page': ${newCell.parent}")

        val cell = doc.createElement("mxCell")
        cell.setAttribute("style", newCell.style)
        cell.setAttribute("parent", newCell.parent)
        cell.setAttribute("vertex", "1")
        val g = doc.createElement("mxGeometry")
        g.setAttribute("x", format(newCell.x))
        g.setAttribute("y", format(newCell.y))
        g.setAttribute("width", format(newCell.width))
        g.setAttribute("height", format(newCell.height))
        g.setAttribute("as", "geometry")
        cell.appendChild(g)

        if (newCell.attributes.isEmpty()) {
            cell.setAttribute("id", newCell.id)
            cell.setAttribute("value", newCell.label)
            root.appendChild(cell)
        } else {
            val obj = doc.createElement("object")
            obj.setAttribute("label", newCell.label)
            newCell.attributes.forEach { (k, v) ->
                if (k == "id" || k == "label") throw CellException("Attribute '$k' is reserved")
                obj.setAttribute(k, v)
            }
            obj.setAttribute("id", newCell.id)
            obj.appendChild(cell)
            root.appendChild(obj)
        }
    }

    /** The whole file as mxfile XML; the changed page is stored uncompressed. */
    /** Replace the content of one page with [graphModelXml] (an `<mxGraphModel>`), keeping its id and name. */
    fun replacePage(page: String, graphModelXml: String) {
        val target = page(page)
        val model = parse(graphModelXml).documentElement
        if (model.tagName != "mxGraphModel") throw CellException("Expected <mxGraphModel>, got <${model.tagName}>")
        val diagram = diagrams()[pages().indexOf(target)]
        while (diagram.firstChild != null) diagram.removeChild(diagram.firstChild)
        diagram.appendChild(doc.importNode(model, true))
        doc.documentElement.setAttribute("compressed", "false")
    }

    fun toXml(): String {
        val transformer = TransformerFactory.newInstance().newTransformer()
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
        val out = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toString()
    }

    // ---------- internals ----------

    private fun diagrams(): List<Element> = children(doc.documentElement, "diagram")

    private fun rootOf(pageIdOrName: String): Element {
        val target = page(pageIdOrName)
        val diagram = diagrams()[pages().indexOf(target)]
        var model = children(diagram, "mxGraphModel").firstOrNull()
        if (model == null) {
            // Compressed page: inflate it in place
            val text = diagram.textContent.trim()
            if (text.isEmpty()) throw CellException("Page '${target.name}' is empty")
            val inflated = parse(inflate(text)).documentElement
            model = doc.importNode(inflated, true) as Element
            while (diagram.firstChild != null) diagram.removeChild(diagram.firstChild)
            diagram.appendChild(model)
            doc.documentElement.setAttribute("compressed", "false")
        }
        return children(model, "root").firstOrNull() ?: throw CellException("Page '${target.name}' has no <root>")
    }

    /** Top-level cell nodes: `mxCell` or a wrapper (`object`/`UserObject`) holding one. */
    private fun cellNodes(root: Element): List<Element> = children(root, null).filter { it.hasAttribute("id") }

    private fun mxCellOf(node: Element): Element =
        if (node.tagName == "mxCell") node else children(node, "mxCell").firstOrNull()
            ?: throw CellException("Cell ${node.getAttribute("id")} has no mxCell")

    private fun geometryOf(cell: Element): Element? =
        children(cell, "mxGeometry").firstOrNull { it.getAttribute("as") == "geometry" }

    companion object {
        /**
         * The new content of a file for MCP's update_diagram.
         * A whole `<mxfile>` replaces the file as it is. An `<mxGraphModel>` replaces one page of [currentMxfile]:
         * the given [page], or the only page of a single-page file. A multi-page file without [page] is refused,
         * as replacing it with one page would silently drop all other pages.
         */
        fun updateDiagram(currentMxfile: String, xml: String, page: String?): String {
            val trimmed = xml.trim()
            if (trimmed.startsWith("<mxfile")) {
                if (page != null) throw CellException("'page' needs an <mxGraphModel> with the content of that page, not a whole <mxfile>")
                return trimmed
            }
            if (!trimmed.startsWith("<mxGraphModel")) throw CellException("Expected <mxGraphModel> or <mxfile> XML")
            val cells = parseFile(currentMxfile)
            val pages = cells.pages()
            val target = when {
                page != null -> page
                pages.size == 1 -> pages.single().id
                pages.isEmpty() -> throw CellException("The diagram has no page")
                else -> throw CellException(
                    "The diagram has ${pages.size} pages (${pages.joinToString { "${it.id} (${it.name})" }}). " +
                        "Pass 'page' to replace one of them, or a whole <mxfile> with all pages."
                )
            }
            cells.replacePage(target, trimmed)
            return cells.toXml()
        }

        fun parseFile(mxfileXml: String): DiagramCells {
            val doc = parse(mxfileXml)
            val rootName = doc.documentElement.tagName
            if (rootName != "mxfile") throw CellException("Expected <mxfile>, got <$rootName>")
            return DiagramCells(doc)
        }

        internal fun mergeStyle(style: String, updates: Map<String, String?>): String {
            val entries = style.split(";").filter { it.isNotEmpty() }.toMutableList()
            for ((key, value) in updates) {
                val index = entries.indexOfFirst { it.substringBefore("=") == key && it.contains("=") }
                when {
                    value == null -> if (index >= 0) entries.removeAt(index)
                    index >= 0 -> entries[index] = "$key=$value"
                    else -> entries += "$key=$value"
                }
            }
            return if (entries.isEmpty()) "" else entries.joinToString(";", postfix = ";")
        }

        private fun parse(xml: String): Document {
            val factory = DocumentBuilderFactory.newInstance()
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
            return factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        }

        private fun inflate(base64: String): String {
            val inflater = Inflater(true)
            inflater.setInput(Base64.getDecoder().decode(base64))
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buffer, 0, n)
            }
            inflater.end()
            return URLDecoder.decode(out.toString(Charsets.UTF_8), "UTF-8")
        }

        private fun children(parent: Element, tag: String?): List<Element> {
            val result = mutableListOf<Element>()
            var n = parent.firstChild
            while (n != null) {
                if (n is Element && (tag == null || n.tagName == tag)) result += n
                n = n.nextSibling
            }
            return result
        }

        private fun format(value: Double): String =
            if (value == Math.rint(value) && !value.isInfinite()) value.toLong().toString() else value.toString()

        private fun number(value: String): Number =
            value.toDoubleOrNull()?.let { if (it == Math.rint(it)) it.toLong() else it } ?: 0
    }
}
