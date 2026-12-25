package designtokens

import groovy.json.JsonException
import groovy.json.JsonSlurper

/**
 * Kotlin source for Harf's Compose theme values (DesignTokens.kt), from the text of
 * design/tokens/tokens.json. The file goes in the package `<namespace>.ui.theme`.
 */
fun designTokensKotlin(tokensJson: String, namespace: String): String {
    val tokens = DesignTokens.parse(tokensJson)
    val out = StringBuilder()
    out.append(HEADER)
    out.appendLine("package $namespace.ui.theme")
    out.appendLine()
    for (import in IMPORTS + "$namespace.R") out.appendLine("import $import")

    val colors = tokens.colors
    for (theme in THEMES) {
        out.appendLine()
        out.appendLine("internal val ${theme.prefix}ColorScheme = ${theme.id}ColorScheme(")
        for (name in COLOR_SCHEME_ROLES) out.appendLine("    ${camel(name)} = ${colors.kotlinColor(name, theme.id)},")
        out.appendLine(")")
    }

    val harfNames = colors.names.filter { it !in COLOR_SCHEME_ROLES }
    out.appendLine()
    out.appendLine("@Immutable")
    out.appendLine("data class HarfColors(")
    for (name in harfNames) out.appendLine("    val ${camel(name)}: Color,")
    out.appendLine(")")
    for (theme in THEMES) {
        out.appendLine()
        out.appendLine("internal val ${theme.prefix}HarfColors = HarfColors(")
        for (name in harfNames) out.appendLine("    ${camel(name)} = ${colors.kotlinColor(name, theme.id)},")
        out.appendLine(")")
    }

    out.appendLine()
    out.appendLine("internal val VazirmatnFamily = FontFamily(")
    for (weight in tokens.styles.map { it.weight }.distinct().sorted()) {
        out.appendLine(
            "    Font(R.font.$FONT_RESOURCE, FontWeight($weight), " +
                "variationSettings = FontVariation.Settings(FontVariation.weight($weight))),",
        )
    }
    out.appendLine(")")

    out.appendLine()
    out.appendLine("internal val HarfTypography = Typography(")
    for (style in tokens.styles) {
        out.appendLine(
            "    ${camel(style.name)} = TextStyle(fontFamily = VazirmatnFamily, fontWeight = FontWeight(${style.weight}), " +
                "fontSize = ${pxNumber(style.name, style.fontSize)}.sp, lineHeight = ${pxNumber(style.name, style.lineHeight)}.sp, " +
                "letterSpacing = ${pxNumber(style.name, style.letterSpacing)}.sp),",
        )
    }
    out.appendLine(")")

    val radii = tokens.radii.associate { it.name to it.value }
    out.appendLine()
    out.appendLine("internal val HarfShapes = Shapes(")
    for ((token, slot) in SHAPES_RADII) out.appendLine("    $slot = ${roundedCorner(token, radii.getValue(token))},")
    out.appendLine(")")
    out.appendLine()
    out.appendLine("object HarfShape {")
    for ((token, value) in radii) out.appendLine("    val ${camel(token.removePrefix("radius-"))}: Shape = ${roundedCorner(token, value)}")
    out.appendLine("}")

    for ((family, familyTokens) in tokens.values) {
        out.appendLine()
        out.appendLine("object ${family.objectName} {")
        for (token in familyTokens) {
            out.appendLine("    val ${family.kotlinName(token.name)}: ${family.type} = ${family.kotlinExpression(token.name, token.value)}")
        }
        out.appendLine("}")
    }
    return out.toString()
}

/**
 * An Android colour resource file with the window background for [theme] (`light` or `dark`): the
 * surface colour, so the window matches the theme before Compose draws.
 */
fun windowColorsXml(tokensJson: String, theme: String): String {
    val surface = DesignTokens.parse(tokensJson).colors.hex("surface", theme)
    return """
        <?xml version="1.0" encoding="utf-8"?>
        <!-- Generated from design/tokens/tokens.json by buildSrc/src/main/kotlin/designtokens. Do not edit. -->
        <resources>
            <color name="window_background">$surface</color>
        </resources>

    """.trimIndent()
}

/** The font resource name of Vazirmatn in the app: res/font/vazirmatn.ttf. */
const val FONT_RESOURCE = "vazirmatn"

/** The token file cannot be turned into a theme; the message says which token and why. */
class DesignTokensException(message: String) : RuntimeException(message)

/** A token's name and its value as the file gives it, checked when it is written as Kotlin. */
private class Token(val name: String, val value: Any?)

private class TypeStyle(val name: String, val weight: Int, val fontSize: Any?, val lineHeight: Any?, val letterSpacing: Any?)

/** The token file, read and checked for the shape the theme needs. */
private class DesignTokens(
    val colors: Colors,
    val styles: List<TypeStyle>,
    val radii: List<Token>,
    val values: Map<ValueFamily, List<Token>>,
) {
    companion object {
        fun parse(json: String): DesignTokens {
            val root = try {
                JsonNode("tokens.json", JsonSlurper().parseText(json))
            } catch (e: JsonException) {
                throw DesignTokensException("tokens.json is not JSON: ${e.message}")
            }

            val color = root.obj("color")
            val themeIds = color.list("themes").map { it.string("id") }
            if (themeIds != THEMES.map { it.id }) throw DesignTokensException("color: themes are $themeIds, expected [light, dark]")
            val colors = Colors(tokens(color, "color"))
            requireAll(COLOR_SCHEME_ROLES, colors.names, "color", "Material 3 roles")

            val type = root.obj("type")
            val fonts = type.list("fonts").map { it.string("family") }
            if (fonts != listOf("Vazirmatn")) throw DesignTokensException("type: fonts are $fonts; the app ships only Vazirmatn")
            val styles = type.list("groups").flatMap { it.list("styles") }.map { style ->
                val name = style.string("name")
                TypeStyle(name, style.int("fontWeight"), style["fontSize"], style["lineHeight"], style["letterSpacing"])
            }
            val styleNames = styles.map { it.name }
            requireUnique(styleNames, "type")
            val unknownStyles = styleNames.filter { it !in TYPOGRAPHY_STYLES }
            if (unknownStyles.isNotEmpty()) throw DesignTokensException("type: Material 3 has no style ${unknownStyles.joinToString()}")
            requireAll(TYPOGRAPHY_STYLES, styleNames, "type", "Material 3 styles")

            val radii = tokens(root.obj("radius"), "radius")
            requireAll(SHAPES_RADII.keys, radii.map { it.name }, "radius", "radii the Material 3 Shapes need")

            val values = VALUE_FAMILIES.associateWith { tokens(root.obj(it.key), it.key) }
            return DesignTokens(colors, styles, radii, values)
        }

        private fun tokens(section: JsonNode, family: String): List<Token> {
            val tokens = section.list("tokens").map { Token(it.string("name"), it["value"]) }
            requireUnique(tokens.map { it.name }, family)
            return tokens
        }

        private fun requireUnique(names: List<String>, family: String) {
            val twice = names.groupBy { it }.filterValues { it.size > 1 }.keys
            if (twice.isNotEmpty()) throw DesignTokensException("$family: ${twice.joinToString()} named more than once")
        }

        private fun requireAll(expected: Collection<String>, present: Collection<String>, family: String, what: String) {
            val missing = expected.filter { it !in present }
            if (missing.isNotEmpty()) throw DesignTokensException("$family: missing $what ${missing.joinToString()}")
        }
    }
}

/** A JSON object or array at [path] in the token file; each read checks the kind it expects. */
private class JsonNode(private val path: String, private val value: Any?) {
    operator fun get(key: String): Any? = asMap()[key]

    fun obj(key: String): JsonNode = JsonNode("$path/$key", expect<Map<*, *>>(key, "an object"))

    fun list(key: String): List<JsonNode> =
        expect<List<*>>(key, "a list").mapIndexed { i, item -> JsonNode("$path/$key[$i]", item) }

    fun string(key: String): String = expect(key, "a string")

    fun int(key: String): Int = expect(key, "a whole number")

    private fun asMap(): Map<*, *> = value as? Map<*, *> ?: throw DesignTokensException("$path: expected an object")

    private inline fun <reified T> expect(key: String, kind: String): T {
        val found = asMap()[key] ?: throw DesignTokensException("$where: missing $key")
        return found as? T ?: throw DesignTokensException("$where: $key is $found, expected $kind")
    }

    /** The path, with the token's name when this is a token, so errors name it. */
    private val where: String
        get() = (asMap()["name"] as? String)?.let { "$path ($it)" } ?: path
}

/** The radius tokens behind each slot of material3's Shapes. */
private val SHAPES_RADII = linkedMapOf(
    "radius-xs" to "extraSmall",
    "radius-sm" to "small",
    "radius-md" to "medium",
    "radius-lg" to "large",
    "radius-xl" to "extraLarge",
)

/** A radius token as Kotlin: a length in px, or a percentage of the shorter side. */
private fun roundedCorner(name: String, value: Any?): String {
    val percent = Regex("""(\d+)%""").matchEntire(value.toString())
    return if (percent != null) "RoundedCornerShape(percent = ${percent.groupValues[1]})" else "RoundedCornerShape(${pxNumber(name, value)}.dp)"
}

/** A token family written as a Kotlin object of [type] values, each made by [kotlinExpression] from the token's name and value. */
private class ValueFamily(
    val key: String,
    val prefix: String,
    val objectName: String,
    val type: String,
    val numberPrefix: String = "",
    val kotlinExpression: (name: String, value: Any?) -> String,
) {
    /** `space-2xs` is `xxs`, `size-touch-target` is `touchTarget`, `elevation-3` is `level3`. */
    fun kotlinName(token: String): String {
        val name = token.removePrefix(prefix)
        val multiple = Regex("""(\d)x([sl])""").matchEntire(name)
        if (multiple != null) return "x".repeat(multiple.groupValues[1].toInt()) + multiple.groupValues[2]
        if (name.first().isDigit()) return numberPrefix + name
        return camel(name)
    }
}

private val dp: (String, Any?) -> String = { name, value -> "${pxNumber(name, value)}.dp" }

private val VALUE_FAMILIES = listOf(
    ValueFamily("spacing", "space-", "HarfSpacing", "Dp", kotlinExpression = dp),
    ValueFamily("size", "size-", "HarfSize", "Dp", kotlinExpression = dp),
    ValueFamily("elevation", "elevation-", "HarfElevation", "Dp", numberPrefix = "level", kotlinExpression = dp),
    ValueFamily("opacity", "opacity-", "HarfOpacity", "Float") { name, value ->
        val opacity = value.toString().toDoubleOrNull()
        if (opacity == null || opacity !in 0.0..1.0) throw DesignTokensException("$name: $value is not an opacity from 0 to 1")
        "${value}f"
    },
    ValueFamily("duration", "duration-", "HarfDuration", "Int") { name, value ->
        Regex("""(\d+)ms""").matchEntire(value.toString())?.groupValues?.get(1)
            ?: throw DesignTokensException("$name: $value is not a duration in ms")
    },
    ValueFamily("easing", "easing-", "HarfEasing", "Easing") { name, value ->
        val number = """\s*(-?\d+(?:\.\d+)?)\s*"""
        val points = Regex("""cubic-bezier\($number,$number,$number,$number\)""").matchEntire(value.toString())
            ?: throw DesignTokensException("$name: $value is not cubic-bezier(x1, y1, x2, y2)")
        "CubicBezierEasing(${points.groupValues.drop(1).joinToString { "${it}f" }})"
    },
)

/** The number in the length [value] of token [name], such as 16 in `16px`. Tokens give lengths in px only. */
private fun pxNumber(name: String, value: Any?): String =
    Regex("""(\d+(?:\.\d+)?)px""").matchEntire(value.toString())?.groupValues?.get(1)
        ?: throw DesignTokensException("$name: $value is not a length in px")

private class Theme(val id: String, val prefix: String)

private val THEMES = listOf(Theme("light", "Light"), Theme("dark", "Dark"))

/** Material 3 colour roles: the parameters of material3's lightColorScheme and darkColorScheme. */
private val COLOR_SCHEME_ROLES = listOf(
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

/** Material 3's type scale: displayLarge … labelSmall in material3's Typography. */
private val TYPOGRAPHY_STYLES = listOf("display", "headline", "title", "body", "label").flatMap { role ->
    listOf("large", "medium", "small").map { "$role-$it" }
}

/** The colour tokens: a `#RRGGBB`, a `{alias}`, or an object of those per theme. */
private class Colors(tokens: List<Token>) {
    private val values: Map<String, Any?> = tokens.associate { it.name to it.value }

    val names: List<String> = values.keys.toList()

    fun kotlinColor(name: String, theme: String): String = "Color(0xFF${hex(name, theme).removePrefix("#")})"

    /** The colour [name] has in [theme] as `#RRGGBB`, with `{alias}` values followed. */
    fun hex(name: String, theme: String, followed: List<String> = emptyList()): String {
        if (name in followed) throw DesignTokensException("color: aliases go round in a cycle, ${(followed + name).joinToString(" → ")}")
        var value = values[name]
        if (value is Map<*, *>) value = value[theme] ?: throw DesignTokensException("color $name: no $theme value")
        if (value !is String) throw DesignTokensException("color $name: $value is not a colour")
        val alias = Regex("""\{(.+)}""").matchEntire(value)
        if (alias != null) {
            val target = alias.groupValues[1]
            if (target !in values) throw DesignTokensException("color $name: $theme refers to {$target}, which is not a colour token")
            return hex(target, theme, followed + name)
        }
        if (!Regex("#[0-9A-Fa-f]{6}").matches(value)) throw DesignTokensException("color $name: $theme is $value, not #RRGGBB")
        return value.uppercase()
    }
}

private fun camel(kebab: String): String =
    kebab.split('-').mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar(Char::uppercaseChar) }.joinToString("")

private val HEADER = """
    // Generated from design/tokens/tokens.json by buildSrc/src/main/kotlin/designtokens. Do not edit:
    // change the tokens (design/tokens/build/build_tokens.py) and rebuild.

""".trimIndent() + "\n"

private val IMPORTS = listOf(
    "androidx.compose.animation.core.CubicBezierEasing",
    "androidx.compose.animation.core.Easing",
    "androidx.compose.foundation.shape.RoundedCornerShape",
    "androidx.compose.material3.Shapes",
    "androidx.compose.material3.Typography",
    "androidx.compose.material3.darkColorScheme",
    "androidx.compose.material3.lightColorScheme",
    "androidx.compose.runtime.Immutable",
    "androidx.compose.ui.graphics.Color",
    "androidx.compose.ui.graphics.Shape",
    "androidx.compose.ui.text.TextStyle",
    "androidx.compose.ui.text.font.Font",
    "androidx.compose.ui.text.font.FontFamily",
    "androidx.compose.ui.text.font.FontVariation",
    "androidx.compose.ui.text.font.FontWeight",
    "androidx.compose.ui.unit.Dp",
    "androidx.compose.ui.unit.dp",
    "androidx.compose.ui.unit.sp",
)
