package designtokens

import groovy.json.JsonOutput
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTokensKotlinTest {

    @Test
    fun `a colour role becomes a ColorScheme argument in each theme`() {
        val kotlin = Tokens().color("primary", "#0B7469", "#2BC8B7").kotlin()

        assertContainsLine(block(kotlin, "LightColorScheme"), "primary = Color(0xFF0B7469),")
        assertContainsLine(block(kotlin, "DarkColorScheme"), "primary = Color(0xFF2BC8B7),")
    }

    @Test
    fun `a colour outside Material 3 becomes a HarfColors field, with aliases resolved per theme`() {
        val kotlin = Tokens()
            .color("primary", "#0B7469", "#2BC8B7")
            .color("primary-container", "#2BC8B7", "#004F47")
            .color("brand-ink", "#12161B")
            .color("bubble", "{primary-container}", "{primary}")
            .kotlin()

        assertContainsLine(block(kotlin, "LightHarfColors"), "bubble = Color(0xFF2BC8B7),")
        assertContainsLine(block(kotlin, "DarkHarfColors"), "bubble = Color(0xFF2BC8B7),")
        assertContainsLine(block(kotlin, "LightHarfColors"), "brandInk = Color(0xFF12161B),")
        assertContainsLine(block(kotlin, "DarkHarfColors"), "brandInk = Color(0xFF12161B),")
        assertContainsLine(block(kotlin, "HarfColors"), "val bubble: Color,")
        assertFalse(block(kotlin, "LightColorScheme").contains("bubble"))
    }

    @Test
    fun `a token file missing a Material 3 role is refused, naming the role`() {
        val error = refused(Tokens().remove("color", "surface-dim"))

        assertTrue(error.message, error.message!!.contains("surface-dim"))
    }

    @Test
    fun `an alias to a colour that does not exist is refused, naming both`() {
        val error = refused(Tokens().color("bubble", "{primary}", "{primery}"))

        assertTrue(error.message, error.message!!.contains("bubble") && error.message!!.contains("primery"))
    }

    @Test
    fun `a colour that is not #RRGGBB is refused, naming the token`() {
        for (bad in listOf("#2BC8B", "#2BC8B780", "2BC8B7", "firuzeh")) {
            val error = refused(Tokens().color("primary", "#0B7469", bad))

            assertTrue(error.message, error.message!!.contains("primary") && error.message!!.contains(bad))
        }
    }

    @Test
    fun `a themed colour missing a theme is refused, naming the token and the theme`() {
        val error = refused(Tokens().set("color", "primary", mapOf("light" to "#0B7469")))

        assertTrue(error.message, error.message!!.contains("primary") && error.message!!.contains("dark"))
    }

    @Test
    fun `a token file whose themes are not light and dark is refused`() {
        val tokens = Tokens()
        tokens.section("color")["themes"] = listOf(mapOf("id" to "light", "name" to "Light"), mapOf("id" to "dim", "name" to "Dim"))

        val error = refused(tokens)

        assertTrue(error.message, error.message!!.contains("dim"))
    }

    @Test
    fun `a type style becomes a Typography argument set in Vazirmatn`() {
        val kotlin = Tokens()
            .style("display-large", "fontSize" to "57px", "lineHeight" to "84px", "fontWeight" to 700, "letterSpacing" to "0px")
            .kotlin()

        assertContainsLine(
            block(kotlin, "HarfTypography"),
            "displayLarge = TextStyle(fontFamily = VazirmatnFamily, fontWeight = FontWeight(700), " +
                "fontSize = 57.sp, lineHeight = 84.sp, letterSpacing = 0.sp),",
        )
    }

    @Test
    fun `Vazirmatn is loaded once per weight the styles use, from the variable font`() {
        val kotlin = Tokens().style("title-large", "fontWeight" to 600).kotlin()
        val family = block(kotlin, "VazirmatnFamily")

        assertContainsLine(kotlin, "package com.example.ui.theme")
        assertContainsLine(kotlin, "import com.example.R")

        assertContainsLine(
            family,
            "Font(R.font.vazirmatn, FontWeight(400), variationSettings = FontVariation.Settings(FontVariation.weight(400))),",
        )
        assertContainsLine(
            family,
            "Font(R.font.vazirmatn, FontWeight(600), variationSettings = FontVariation.Settings(FontVariation.weight(600))),",
        )
        assertTrue(family, family.lines().count { it.trim().startsWith("Font(") } == 2)
    }

    @Test
    fun `a type style Material 3 does not have is refused, naming it`() {
        val error = refused(Tokens().style("caption"))

        assertTrue(error.message, error.message!!.contains("caption"))
    }

    @Test
    fun `a token file missing a Material 3 type style is refused, naming it`() {
        val error = refused(Tokens().remove("type", "label-small"))

        assertTrue(error.message, error.message!!.contains("label-small"))
    }

    @Test
    fun `spacing, size and elevation become Dp objects with Kotlin names`() {
        val kotlin = Tokens()
            .set("spacing", "space-2xs", "2px")
            .set("spacing", "space-3xl", "48px")
            .set("size", "size-card-max-width", "560px")
            .set("elevation", "elevation-3", "6px")
            .kotlin()

        assertContainsLine(block(kotlin, "HarfSpacing"), "val xxs: Dp = 2.dp")
        assertContainsLine(block(kotlin, "HarfSpacing"), "val xxxl: Dp = 48.dp")
        assertContainsLine(block(kotlin, "HarfSpacing"), "val md: Dp = 12.dp")
        assertContainsLine(block(kotlin, "HarfSize"), "val cardMaxWidth: Dp = 560.dp")
        assertContainsLine(block(kotlin, "HarfElevation"), "val level3: Dp = 6.dp")
    }

    @Test
    fun `a length in a unit other than px is refused, naming the token`() {
        val spacing = refused(Tokens().set("spacing", "space-lg", "1rem"))
        val type = refused(Tokens().style("body-large", "fontSize" to "16pt"))

        assertTrue(spacing.message, spacing.message!!.contains("space-lg") && spacing.message!!.contains("1rem"))
        assertTrue(type.message, type.message!!.contains("body-large") && type.message!!.contains("16pt"))
    }

    @Test
    fun `radius becomes the Material 3 Shapes and a HarfShape object`() {
        val kotlin = Tokens()
            .set("radius", "radius-none", "0px")
            .set("radius", "radius-xl", "28px")
            .set("radius", "radius-full", "50%")
            .kotlin()

        assertContainsLine(block(kotlin, "HarfShapes"), "extraSmall = RoundedCornerShape(4.dp),")
        assertContainsLine(block(kotlin, "HarfShapes"), "extraLarge = RoundedCornerShape(28.dp),")
        assertContainsLine(block(kotlin, "HarfShape"), "val none: Shape = RoundedCornerShape(0.dp)")
        assertContainsLine(block(kotlin, "HarfShape"), "val md: Shape = RoundedCornerShape(12.dp)")
        assertContainsLine(block(kotlin, "HarfShape"), "val full: Shape = RoundedCornerShape(percent = 50)")
    }

    @Test
    fun `a token file missing a radius the Material 3 Shapes need is refused, naming it`() {
        val error = refused(Tokens().remove("radius", "radius-lg"))

        assertTrue(error.message, error.message!!.contains("radius-lg"))
    }

    @Test
    fun `opacity, duration and easing become Float, millisecond and Easing objects`() {
        val kotlin = Tokens()
            .set("opacity", "opacity-state-hover", "0.08")
            .set("duration", "duration-medium-2", "300ms")
            .set("easing", "easing-emphasized-decelerate", "cubic-bezier(0.05, 0.7, 0.1, 1)")
            .kotlin()

        assertContainsLine(block(kotlin, "HarfOpacity"), "val stateHover: Float = 0.08f")
        assertContainsLine(block(kotlin, "HarfDuration"), "val medium2: Int = 300")
        assertContainsLine(block(kotlin, "HarfEasing"), "val emphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)")
    }

    @Test
    fun `a bad opacity, duration or easing is refused, naming the token and its value`() {
        val bad = listOf(
            Triple("opacity", "opacity-scrim", "32%"),
            Triple("opacity", "opacity-scrim", "1.5"),
            Triple("duration", "duration-short-1", "0.05s"),
            Triple("easing", "easing-standard", "ease-in-out"),
            Triple("easing", "easing-standard", "cubic-bezier(0.2, 0, 1)"),
        )
        for ((family, name, value) in bad) {
            val error = refused(Tokens().set(family, name, value))

            assertTrue(error.message, error.message!!.contains(name) && error.message!!.contains(value))
        }
    }

    @Test
    fun `an alias cycle is refused, naming the colours in it`() {
        val error = refused(Tokens().color("bubble", "{card}", "#000000").color("card", "{bubble}", "#000000"))

        assertTrue(error.message, error.message!!.contains("bubble") && error.message!!.contains("card"))
    }

    @Test
    fun `a value of the wrong kind is refused, naming the token`() {
        val weight = refused(Tokens().style("title-large", "fontWeight" to "600"))
        val colour = refused(Tokens().color("primary", "#0B7469").set("color", "on-primary", 42))

        assertTrue(weight.message, weight.message!!.contains("title-large") && weight.message!!.contains("fontWeight"))
        assertTrue(colour.message, colour.message!!.contains("on-primary"))
    }

    @Test
    fun `a token file missing a section is refused, naming it`() {
        val tokens = Tokens().also { it.removeSection("spacing") }

        val error = refused(tokens)

        assertTrue(error.message, error.message!!.contains("spacing"))
    }

    @Test
    fun `a token named twice in a family is refused, naming it`() {
        val tokens = Tokens()
        tokens.section("spacing")["tokens"] = listOf(
            mapOf("name" to "space-md", "value" to "12px"),
            mapOf("name" to "space-md", "value" to "16px"),
        )

        val error = refused(tokens)

        assertTrue(error.message, error.message!!.contains("space-md"))
    }

    @Test
    fun `type set in a font other than Vazirmatn is refused, naming the font`() {
        val tokens = Tokens()
        tokens.section("type")["fonts"] = listOf(mapOf("family" to "Estedad", "file" to "fonts/Estedad.ttf", "weight" to "100 900"))

        val error = refused(tokens)

        assertTrue(error.message, error.message!!.contains("Estedad"))
    }

    @Test
    fun `text that is not JSON is refused`() {
        assertThrows(DesignTokensException::class.java) { designTokensKotlin("{\"color\": ", NAMESPACE) }
    }

    @Test
    fun `the window background is the surface colour of each theme, as an Android colour resource`() {
        val json = Tokens().color("surface", "#F6F3EC", "#12161B").json()

        assertContainsLine(windowColorsXml(json, "light"), "<color name=\"window_background\">#F6F3EC</color>")
        assertContainsLine(windowColorsXml(json, "dark"), "<color name=\"window_background\">#12161B</color>")
    }

    private fun refused(tokens: Tokens): DesignTokensException =
        assertThrows(DesignTokensException::class.java) { tokens.kotlin() }

    private fun assertContainsLine(text: String, line: String) =
        assertTrue("expected a line `$line` in:\n$text", text.lines().any { it.trim() == line })
}

/** The app's namespace; the theme goes in its ui.theme package. */
const val NAMESPACE = "com.example"

/** Material 3 colour roles, as material3 1.4's ColorScheme names them (kebab case in tokens). */
val M3_ROLES = listOf(
    "primary", "on-primary", "primary-container", "on-primary-container", "inverse-primary",
    "secondary", "on-secondary", "secondary-container", "on-secondary-container",
    "tertiary", "on-tertiary", "tertiary-container", "on-tertiary-container",
    "background", "on-background", "surface", "on-surface", "surface-variant", "on-surface-variant",
    "surface-tint", "inverse-surface", "inverse-on-surface",
    "error", "on-error", "error-container", "on-error-container", "outline", "outline-variant", "scrim",
    "surface-bright", "surface-container", "surface-container-high", "surface-container-highest",
    "surface-container-low", "surface-container-lowest", "surface-dim",
    "primary-fixed", "primary-fixed-dim", "on-primary-fixed", "on-primary-fixed-variant",
    "secondary-fixed", "secondary-fixed-dim", "on-secondary-fixed", "on-secondary-fixed-variant",
    "tertiary-fixed", "tertiary-fixed-dim", "on-tertiary-fixed", "on-tertiary-fixed-variant",
)

/** The Material 3 type scale, as tokens name it. */
val M3_STYLES = listOf("display", "headline", "title", "body", "label").flatMap { role ->
    listOf("large", "medium", "small").map { "$role-$it" }
}

/**
 * A complete, valid token file in the shape of design/tokens/tokens.json, with filler values.
 * Each test sets or removes the tokens it is about.
 */
class Tokens {
    private val root: MutableMap<String, Any> = linkedMapOf(
        "name" to "Test",
        "color" to linkedMapOf(
            "themes" to listOf(mapOf("id" to "light", "name" to "Light"), mapOf("id" to "dark", "name" to "Dark")),
            "tokens" to M3_ROLES.map { token(it, "#000000") }.toMutableList(),
        ),
        "type" to linkedMapOf(
            "fonts" to listOf(mapOf("family" to "Vazirmatn", "file" to "fonts/Vazirmatn.ttf", "weight" to "100 900")),
            "families" to mapOf("sans" to "Vazirmatn, system-ui, sans-serif"),
            "groups" to listOf(
                linkedMapOf(
                    "name" to "All",
                    "family" to "sans",
                    "styles" to M3_STYLES.map { styleOf(it) }.toMutableList(),
                ),
            ),
        ),
        "spacing" to section(token("space-md", "12px")),
        "radius" to section(
            token("radius-xs", "4px"), token("radius-sm", "8px"), token("radius-md", "12px"),
            token("radius-lg", "16px"), token("radius-xl", "28px"),
        ),
        "size" to section(token("size-touch-target", "48px")),
        "elevation" to section(token("elevation-1", "1px")),
        "opacity" to section(token("opacity-disabled-content", "0.38")),
        "duration" to section(token("duration-short-1", "50ms")),
        "easing" to section(token("easing-linear", "cubic-bezier(0, 0, 1, 1)")),
    )

    @Suppress("UNCHECKED_CAST")
    fun section(name: String): MutableMap<String, Any> = root[name] as MutableMap<String, Any>

    @Suppress("UNCHECKED_CAST")
    private fun list(family: String): MutableList<MutableMap<String, Any>> =
        if (family == "type") (section("type")["groups"] as List<MutableMap<String, Any>>)[0]["styles"] as MutableList<MutableMap<String, Any>>
        else section(family)["tokens"] as MutableList<MutableMap<String, Any>>

    /** Sets the token [name] in [family] to [value], adding it if it is not there. */
    fun set(family: String, name: String, value: Any): Tokens {
        val tokens = list(family)
        val existing = tokens.find { it["name"] == name }
        if (existing != null) existing["value"] = value else tokens.add(token(name, value))
        return this
    }

    fun color(name: String, light: String, dark: String): Tokens = set("color", name, mapOf("light" to light, "dark" to dark))

    fun color(name: String, both: String): Tokens = set("color", name, both)

    /** Replaces the type style [name], adding it if it is not there; [fields] go over filler values. */
    fun style(name: String, vararg fields: Pair<String, Any>): Tokens {
        val styles = list("type")
        styles.removeAll { it["name"] == name }
        styles.add(styleOf(name, *fields))
        return this
    }

    fun removeSection(name: String) {
        root.remove(name)
    }

    fun remove(family: String, name: String): Tokens {
        check(list(family).removeAll { it["name"] == name }) { "no $name in $family" }
        return this
    }

    fun json(): String = JsonOutput.prettyPrint(JsonOutput.toJson(root))

    fun kotlin(): String = designTokensKotlin(json(), NAMESPACE)

    private companion object {
        fun token(name: String, value: Any): MutableMap<String, Any> = linkedMapOf("name" to name, "value" to value, "usage" to "Test.")

        fun section(vararg tokens: MutableMap<String, Any>): MutableMap<String, Any> =
            linkedMapOf("tokens" to tokens.toMutableList())

        fun styleOf(name: String, vararg fields: Pair<String, Any>): MutableMap<String, Any> = linkedMapOf<String, Any>(
            "name" to name, "fontSize" to "14px", "lineHeight" to "22px", "fontWeight" to 400, "letterSpacing" to "0px",
        ).apply { putAll(fields) }
    }
}

/** The text of the declaration `val <name>`, `class <name>` or `object <name>`, up to its closing line. */
fun block(kotlin: String, name: String): String {
    val start = Regex("""\b(val|class|object) $name\b""").find(kotlin)?.range?.first ?: -1
    require(start >= 0) { "no declaration of $name in:\n$kotlin" }
    val end = Regex("\n[)}]\n").find(kotlin, start)?.range?.first ?: kotlin.length
    return kotlin.substring(start, end + 2)
}
