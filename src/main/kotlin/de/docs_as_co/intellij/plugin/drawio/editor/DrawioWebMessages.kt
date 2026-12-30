package de.docs_as_co.intellij.plugin.drawio.editor

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.databind.JsonNode

sealed class OutgoingMessage {
    sealed class Request : OutgoingMessage() {
        /**
         * Is used to map responses to requests.
         * Must be unique.
         */
        var requestId: String? = null

        /** @param allPages render every page into the SVG (each addressable as #<page name>), not only the current one */
        data class Export(val format: String, val allPages: Boolean = false) : Request() {
            companion object {
                val HTML = "html"
                val XMLPNG = "xmlpng"
                val PNG = "png"
                val XML = "xml"
                val XMLSVG = "xmlsvg"
            }

            val action = "export"

            /**
             * Saved images always use the light colors. Otherwise draw.io writes its adaptive dark-mode colors
             * into them whenever the editor is in dark mode, and the file looks different depending on who saved it
             * and on the color scheme of the viewer (GitHub, documentation).
             */
            val theme = "light"
        }

        /**
         * Change and add cells on one page through draw.io's model API (handled in index.html),
         * so the change is undoable and saved like a manual edit.
         */
        data class ApplyCells(
            val pageId: String,
            val changes: List<Map<String, Any?>>,
            val addCells: List<Map<String, Any?>>,
        ) : Request() {
            val action = "pluginApplyCells"
        }

        /** The diagram as draw.io holds it, as <mxfile> with all pages and their real ids (handled in index.html). */
        class CurrentXml : Request() {
            val action = "pluginCurrentXml"
        }
    }

    sealed class Event : OutgoingMessage() {
        data class Merge(val xml: String) : Event() {
            val action = "merge"
        }

        data class Configure(val config: DrawioConfig) : Event() {
            val action = "configure"
        }

        /**
         * [pageId] selects the page to show after loading; [keepPage] keeps the page shown before
         * (both handled in index.html, otherwise draw.io shows the first page).
         */
        data class Load(val xml: String, val autosave: Int, val pageId: String? = null, val keepPage: Boolean? = null) : Event() {
            val action = "load"
        }
    }
}

data class DrawioConfig(val compressXml: Boolean?)

@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.PROPERTY,
        property = "event"
)
@JsonSubTypes(
        JsonSubTypes.Type(value = IncomingMessage.Response.Export::class, name = "export"),
        JsonSubTypes.Type(value = IncomingMessage.Response.Ack::class, name = "response"),
        JsonSubTypes.Type(value = IncomingMessage.Response.CellsApplied::class, name = "pluginCellsApplied"),
        JsonSubTypes.Type(value = IncomingMessage.Response.CurrentXml::class, name = "pluginCurrentXml"),
        JsonSubTypes.Type(value = IncomingMessage.Event.Load::class, name = "load"),
        JsonSubTypes.Type(value = IncomingMessage.Event.Initialized::class, name = "init"),
        JsonSubTypes.Type(value = IncomingMessage.Event.Save::class, name = "save"),
        JsonSubTypes.Type(value = IncomingMessage.Event.AutoSave::class, name = "autosave"),
        JsonSubTypes.Type(value = IncomingMessage.Event.Configure::class, name = "configure")
)
sealed class IncomingMessage {
    sealed class Response : IncomingMessage() {
        /**
         * Matches the request id of the request.
         */
        abstract val requestId: String

        data class Export(val data: String, val format: String, val xml: String, val message: MessageWithRequestId) :
                Response() {
            override val requestId: String
                get() = message.requestId
        }

        data class Ack(override val requestId: String) : Response()

        /** Result of [OutgoingMessage.Request.ApplyCells]; [error] is null on success. */
        data class CellsApplied(override val requestId: String, val error: String? = null) : Response()

        /** Result of [OutgoingMessage.Request.CurrentXml]; [xml] is null if the editor has no diagram loaded. */
        data class CurrentXml(override val requestId: String, val xml: String? = null) : Response()
    }

    sealed class Event : IncomingMessage() {
        object Initialized : Event()
        data class AutoSave(val xml: String) : Event()
        data class Save(val xml: String) : Event()
        object Configure : Event()

        object Load : Event()
    }
}

data class MessageWithRequestId(val requestId: String)
