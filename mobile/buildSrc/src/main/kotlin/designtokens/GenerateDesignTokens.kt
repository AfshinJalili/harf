package designtokens

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Writes the Compose theme values (DesignTokens.kt), the window background colours and the
 * Vazirmatn font resource from design/tokens/tokens.json, so the app's theme has one source.
 */
@CacheableTask
abstract class GenerateDesignTokens : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val tokens: RegularFileProperty

    /** The variable Vazirmatn font the tokens name; it ships as res/font/vazirmatn.ttf. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val font: RegularFileProperty

    /** The app's namespace: the theme goes in `<namespace>.ui.theme` and uses `<namespace>.R`. */
    @get:Input
    abstract val namespace: Property<String>

    @get:OutputDirectory
    abstract val kotlinDir: DirectoryProperty

    @get:OutputDirectory
    abstract val resDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val tokensFile = tokens.get().asFile
        val json = tokensFile.readText()
        val (kotlin, lightColors, darkColors) = try {
            Triple(designTokensKotlin(json, namespace.get()), windowColorsXml(json, "light"), windowColorsXml(json, "dark"))
        } catch (e: DesignTokensException) {
            throw GradleException("$tokensFile: ${e.message}", e)
        }

        val kotlinRoot = kotlinDir.get().asFile.apply { deleteRecursively() }
        val packageDir = kotlinRoot.resolve("${namespace.get().replace('.', '/')}/ui/theme").apply { mkdirs() }
        packageDir.resolve("DesignTokens.kt").writeText(kotlin)

        val resRoot = resDir.get().asFile.apply { deleteRecursively() }
        font.get().asFile.copyTo(resRoot.resolve("font/$FONT_RESOURCE.ttf"))
        resRoot.resolve("values/design_tokens_colors.xml").apply { parentFile.mkdirs() }.writeText(lightColors)
        resRoot.resolve("values-night/design_tokens_colors.xml").apply { parentFile.mkdirs() }.writeText(darkColors)
    }
}
