package designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class DesignSystemViolationsTest {

    @Test
    fun `a literal colour is flagged with its line`() {
        val source = """
            package com.example.ui

            val accent = Color(0xFF2BC8B7)
        """.trimIndent()

        assertEquals(listOf(3), lines(source))
    }

    @Test
    fun `comments and strings are not code`() {
        val source = """
            // The Bubble was Color(0xFF2BC8B7) before the tokens.
            /* Color(0xFF000000)
               spans lines */
            /** KDoc: Color(0xFF000000). */
            val label = "Color(0xFF000000)"
            val raw = ${"\"\"\""}Color(0xFF000000)${"\"\"\""}
            val accent = Color(0xFF2BC8B7) // and Color(0xFF000000)
        """.trimIndent()

        assertEquals(listOf(7), lines(source))
    }

    @Test
    fun `a literal length in dp or sp is flagged, a token or a computed one is not`() {
        val source = """
            Modifier.padding(16.dp)
            Modifier.offset(x = 1.5.dp)
            Modifier.size(Dp(48f))
            Text("Hi", fontSize = 14.sp)
            Modifier.padding(HarfSpacing.lg)
            Modifier.offset(x = offsetPx.dp)
            Modifier.offset(y = (index * 2).dp)
        """.trimIndent()

        assertEquals(listOf(1, 2, 3, 4), lines(source))
    }

    @Test
    fun `a corner shape, a font family or a named colour is flagged`() {
        val source = """
            Modifier.clip(RoundedCornerShape(12.0f))
            Modifier.clip(CutCornerShape(percent = 10))
            Modifier.clip(CircleShape)
            Text("Hi", fontFamily = FontFamily.Serif)
            val family = FontFamily(Font(R.font.other))
            Modifier.background(Color.Red)
            Modifier.background(Color.Transparent)
            Modifier.clip(HarfShape.full)
            Text("Hi", style = MaterialTheme.typography.bodyLarge, color = Color.Unspecified)
        """.trimIndent()

        assertEquals(listOf(1, 2, 3, 4, 5, 6), lines(source))
    }

    @Test
    fun `a literal colour or size in values resources is flagged, comments and references are not`() {
        val values = """
            <resources>
                <!-- was #F6F3EC -->
                <color name="paper">#F6F3EC</color>
                <dimen name="gap">16dp</dimen>
                <style name="Theme.Harf" parent="android:Theme.Material.NoActionBar">
                    <item name="android:windowBackground">@color/window_background</item>
                </style>
            </resources>
        """.trimIndent()
        val vector = """<vector android:width="24dp"><path android:fillColor="#FF000000" /></vector>"""

        assertEquals(listOf(3, 4), lines(values, path = "app/src/main/res/values/colors.xml"))
        assertEquals(emptyList<Int>(), lines(vector, path = "app/src/main/res/drawable/ic_mic.xml"))
    }

    private fun lines(source: String, path: String = "Screen.kt") = designSystemViolations(path, source).map { it.line }
}
