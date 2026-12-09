package isel.pdm.droidmentor.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

/**
 * Tests for the color helpers in Color.kt.
 * They check the guarantees the functions promise (readability, ranges),
 * not exact color values.
 */
class ColorTest {

    private val hues = (0 until 360 step 15).map { it.toFloat() }

    // ----------------------------------------- contrastRatio -------------------------------------------------

    @Test
    fun `contrast between black and white is 21`() {
        assertEquals(21f, contrastRatio(Color.Black, Color.White), 0.01f)
    }

    @Test
    fun `contrast of a color with itself is 1`() {
        assertEquals(1f, contrastRatio(Color.Red, Color.Red), 0.001f)
    }

    @Test
    fun `contrast does not depend on argument order`() {
        val a = Color(0xFF3B82F6)
        val b = Color(0xFFF5F7F2)
        assertEquals(contrastRatio(a, b), contrastRatio(b, a), 0.0001f)
    }

    // ----------------------------------------- isLightColor -------------------------------------------------

    @Test
    fun `white is light and black is dark`() {
        assertTrue(Color.White.isLightColor())
        assertFalse(Color.Black.isLightColor())
    }

    // ----------------------------------------- contentColor / bestContentColorOn -----------------------------

    @Test
    fun `content color is black on yellow and white on navy`() {
        assertEquals(Color.Black, Color.Yellow.contentColor())
        assertEquals(Color.White, Color(0xFF0A1A4A).contentColor())
    }

    @Test
    fun `content color is always readable`() {
        // Black or white always reaches at least ~4.58:1 on any color.
        for (h in hues) for (v in listOf(0.2f, 0.5f, 0.8f, 1f)) {
            val bg = Color.hsv(h, 0.8f, v)
            val ratio = contrastRatio(bg.contentColor(), bg)
            assertTrue("hue=$h v=$v ratio=$ratio", ratio >= 4.5f)
        }
    }

    @Test
    fun `best content color over a gradient picks the one with the better worst case`() {
        val gradient = listOf(Color(0xFFC3E84A), Color(0xFF3DDC4B)) // lime -> green
        val best = bestContentColorOn(gradient)
        val other = if (best == Color.Black) Color.White else Color.Black
        val worst = { c: Color -> gradient.minOf { contrastRatio(c, it) } }
        assertTrue(worst(best) >= worst(other))
    }

    // ----------------------------------------- readableOn -------------------------------------------------

    @Test
    fun `readableOn reaches 3 to 1 on light and dark backgrounds for any hue`() {
        val backgrounds = listOf(Color(0xFFF5F7F2), Color(0xFFFBF6F4), Color(0xFF040504), Color(0xFF05040A))
        for (bg in backgrounds) for (h in hues) for (s in listOf(0.3f, 1f)) for (v in listOf(0.3f, 0.6f, 1f)) {
            val adjusted = Color.hsv(h, s, v).readableOn(bg)
            val ratio = contrastRatio(adjusted, bg)
            assertTrue("bg=$bg hue=$h s=$s v=$v ratio=$ratio", ratio >= 3f)
        }
    }

    @Test
    fun `readableOn keeps a color that is already readable`() {
        val darkGreen = Color(0xFF1B5E20)
        assertEquals(darkGreen, darkGreen.readableOn(Color.White))
    }

    @Test
    fun `readableOn respects a custom minimum contrast`() {
        val bg = Color(0xFF040504)
        val adjusted = Color(0xFF3B82F6).readableOn(bg, minContrast = 7f)
        assertTrue(contrastRatio(adjusted, bg) >= 7f)
    }

    // ----------------------------------------- toHsv -------------------------------------------------

    @Test
    fun `toHsv returns the components of known colors`() {
        assertHsv(floatArrayOf(0f, 1f, 1f), Color.Red.toHsv())
        assertHsv(floatArrayOf(120f, 1f, 1f), Color.Green.toHsv())
        assertHsv(floatArrayOf(240f, 1f, 1f), Color.Blue.toHsv())
        assertHsv(floatArrayOf(0f, 0f, 0f), Color.Black.toHsv())
        assertHsv(floatArrayOf(0f, 0f, 1f), Color.White.toHsv())
    }

    @Test
    fun `toHsv is the inverse of Color hsv`() {
        // Compose stores sRGB colors with 8 bits per channel, so very dark or grey
        // colors lose hue precision. The grid avoids them to keep the tolerance tight.
        for (h in hues) for (s in listOf(0.5f, 1f)) for (v in listOf(0.5f, 0.7f, 1f)) {
            assertHsv(floatArrayOf(h, s, v), Color.hsv(h, s, v).toHsv())
        }
    }

    // ----------------------------------------- vivid -------------------------------------------------

    @Test
    fun `vivid never lowers saturation and keeps a minimum brightness`() {
        for (h in hues) for (s in listOf(0f, 0.4f, 0.9f)) for (v in listOf(0.1f, 0.5f, 0.9f)) {
            val (_, s2, v2) = Color.hsv(h, s, v).vivid().toHsv()
            assertTrue("s=$s -> $s2", s2 >= s - 0.01f)
            assertTrue("v=$v -> $v2", v2 >= 0.6f - 0.01f)
        }
    }

    // ----------------------------------------- toBackground -------------------------------------------

    @Test
    fun `toBackground keeps the hue and stays inside the background limits`() {
        for (light in listOf(true, false)) for (h in hues) {
            val (bh, bs, bv) = Color.hsv(h, 1f, 1f).toBackground(light).toHsv()
            // Dark backgrounds (brightness 0.04) have only ~10 levels per channel
            // in 8-bit sRGB, so their hue can drift a few degrees.
            val hueTolerance = if (light) 1.5f else 8f
            assertTrue("light=$light h=$h -> $bh", hueDistance(h, bh) < hueTolerance)
            assertTrue(bs in BackgroundLimits.saturation(light).widen())
            assertTrue(bv in BackgroundLimits.value(light).widen())
            assertEquals(BackgroundLimits.defaultValue(light), bv, 0.01f)
        }
    }

    @Test
    fun `toBackground gives light backgrounds in light mode and dark ones in dark mode`() {
        for (h in hues) {
            assertTrue(Color.hsv(h, 1f, 1f).toBackground(light = true).isLightColor())
            assertFalse(Color.hsv(h, 1f, 1f).toBackground(light = false).isLightColor())
        }
    }

    // ----------------------------------------- Helpers -------------------------------------------------

    private fun assertHsv(expected: FloatArray, actual: FloatArray) {
        val msg = "expected ${expected.toList()} but was ${actual.toList()}"
        // Hue is meaningless for greys, so it is only checked when there is saturation.
        if (expected[1] > 0f) assertTrue(msg, hueDistance(expected[0], actual[0]) < 1.5f)
        assertEquals(msg, expected[1], actual[1], 0.015f)
        assertEquals(msg, expected[2], actual[2], 0.015f)
    }

    /** Distance between two hues on the color wheel (0 and 360 are the same). */
    private fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return min(d, 360f - d)
    }

    /** Small tolerance for float rounding. */
    private fun ClosedFloatingPointRange<Float>.widen(eps: Float = 0.01f) =
        (start - eps)..(endInclusive + eps)
}