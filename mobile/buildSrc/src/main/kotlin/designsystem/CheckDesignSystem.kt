package designsystem

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.ProjectLayout
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

/**
 * Fails when app code outside the theme owner defines a colour, length, shape or font instead of
 * reading it from the theme.
 */
@CacheableTask
abstract class CheckDesignSystem : DefaultTask() {

    /** The files to check: the app's Kotlin outside the theme owner, and its resources. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** The violations found, one per line; empty when there are none. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    @get:Inject
    abstract val layout: ProjectLayout

    @TaskAction
    fun check() {
        val root = layout.settingsDirectory.asFile
        val violations = sources.files.sorted().flatMap { file ->
            designSystemViolations(file.relativeTo(root).invariantSeparatorsPath, file.readText())
        }
        val lines = violations.map { "${it.path}:${it.line}: ${it.message}" }
        report.get().asFile.writeText(lines.joinToString("\n"))
        if (lines.isNotEmpty()) {
            throw GradleException(
                "Design values outside the theme (read them from HarfTheme):\n" +
                    lines.joinToString("\n"),
            )
        }
    }
}
