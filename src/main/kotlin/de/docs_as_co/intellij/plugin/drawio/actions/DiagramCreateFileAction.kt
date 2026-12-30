package de.docs_as_co.intellij.plugin.drawio.actions

import com.intellij.ide.actions.CreateFileAction
import com.intellij.ide.actions.CreateFileFromTemplateAction
import com.intellij.ide.actions.CreateFileFromTemplateDialog
import com.intellij.ide.fileTemplates.FileTemplateManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.NonEmptyInputValidator
import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiFile
import com.intellij.util.IncorrectOperationException
import de.docs_as_co.intellij.plugin.drawio.DiagramsNetIcon
import org.jetbrains.annotations.VisibleForTesting

@Suppress("DialogTitleCapitalization")
class DiagramCreateFileAction : CreateFileFromTemplateAction("diagrams.net File", "Create new diagrams.net file", DiagramsNetIcon.FILE), DumbAware {
    override fun buildDialog(project: Project, directory: PsiDirectory, builder: CreateFileFromTemplateDialog.Builder) {
        builder
                .setTitle("New diagrams.net File") // add templates to filer src/main/resources/fileTemplates.internal
                .addKind("Editable SVG file", DiagramsNetIcon.FILE, "editable-svg")
                .addKind("Editable PNG file", DiagramsNetIcon.FILE, "editable-png")
                .addKind("XML file", DiagramsNetIcon.FILE, "xml")
                .setValidator(NonEmptyInputValidator())
    }

    override fun getActionName(directory: PsiDirectory?, newName: String, templateName: String?): String {
        return "diagrams.net File"
    }

    /**
     * Writes the template straight to disk, without a document, like DefaultCreateFromTemplateHandler for binary files.
     * The diagram editor saves to disk directly, so an in-memory copy that the IDE still changes after creation
     * (e.g. by reformatting the template) ends in a "File Cache Conflict" dialog at the first edit.
     */
    @VisibleForTesting
    public override fun createFile(name: String, templateName: String, directory: PsiDirectory): PsiFile? {
        // Like other "New File" actions, "docs/arch" creates the missing directory "docs"
        val target = CreateFileAction.MkDirs(name, directory)
        val (fileName, content) = when (templateName) {
            "editable-png" -> diagramFileName(target.newName, "png") to resource("/fileTemplates/internal/$templateName.png.bin")
            "editable-svg" -> diagramFileName(target.newName, "svg") to templateText(directory, templateName)
            else -> withExtension(target.newName, "drawio") to templateText(directory, templateName)
        }

        if (FileTypeManager.getInstance().isFileIgnored(fileName)) {
            throw IncorrectOperationException("This filename is ignored (Settings | Editor | File Types | Ignore files and folders)")
        }

        val file = target.directory.createFile(fileName)
        file.virtualFile.setBinaryContent(content)
        return file
    }

    private fun templateText(directory: PsiDirectory, templateName: String): ByteArray =
        FileTemplateManager.getInstance(directory.project).getInternalTemplate(templateName).text.toByteArray(Charsets.UTF_8)

    private fun resource(path: String): ByteArray =
        javaClass.getResourceAsStream(path)?.use { it.readBytes() } ?: throw IllegalArgumentException("file not found: $path")

    private fun withExtension(name: String, extension: String): String =
        if (name.endsWith(".$extension")) name else "$name.$extension"

    /**
     * New images get the double extension `.drawio.<extension>`, which marks them as diagrams without looking at
     * their content. A name that already ends with `.<extension>` is kept as the user typed it,
     * and a name ending with `.drawio` or `.dio` only gets `.<extension>`.
     */
    private fun diagramFileName(name: String, extension: String): String =
        when {
            name.endsWith(".$extension") -> name
            name.endsWith(".drawio") || name.endsWith(".dio") -> "$name.$extension"
            else -> "$name.drawio.$extension"
        }

}
