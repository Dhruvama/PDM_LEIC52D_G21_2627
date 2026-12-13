package isel.pdm.droidmentor.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Behaviour of [HsvColorPicker]: what it reports when the sliders move.
 * Its looks are checked in the previews.
 */
@RunWith(AndroidJUnit4::class)
class HsvColorPickerTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** The color the picker reports, kept here like a screen would keep it. */
    private var color by mutableStateOf(Color.Unspecified)
    private var finished = false

    private fun setPicker(initial: Color, valueRange: ClosedFloatingPointRange<Float> = 0f..1f) {
        color = initial
        composeRule.setContent {
            DroidMentorTheme(colors = DefaultDarkColors) {
                HsvColorPicker(
                    color = color,
                    onColorChange = { color = it },
                    onColorChangeFinished = { finished = true },
                    valueRange = valueRange,
                )
            }
        }
    }

    // The sliders, in the order they appear: hue, saturation, brightness
    private val sliders = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private fun hueSlider() = composeRule.onAllNodes(sliders)[0]
    private fun brightnessSlider() = composeRule.onAllNodes(sliders)[2]

    private fun SemanticsNodeInteraction.moveTo(value: Float) {
        performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        composeRule.waitForIdle()
    }

    // Compared as ARGB, since HSV → RGB rounding makes equal colors differ in their floats
    private fun assertColor(expected: Color) =
        assertEquals("expected $expected but was $color", expected.toArgb(), color.toArgb())

    @Test
    fun moving_the_hue_keeps_saturation_and_brightness() {
        setPicker(initial = Color.hsv(120f, 0.5f, 0.8f))
        hueSlider().moveTo(240f)
        assertColor(Color.hsv(240f, 0.5f, 0.8f))
    }

    @Test
    fun hue_is_kept_when_brightness_goes_to_zero_and_back() {
        // Black has no hue: if the picker re-read it from the color, it would become red (hue 0)
        setPicker(initial = Color.hsv(120f, 1f, 1f))

        brightnessSlider().moveTo(0f)
        brightnessSlider().moveTo(1f)

        assertColor(Color.hsv(120f, 1f, 1f))
    }

    @Test
    fun picker_follows_a_color_changed_from_outside() {
        // E.g. the user taps a preset while the picker is on screen
        setPicker(initial = Color.hsv(120f, 1f, 1f))

        composeRule.runOnIdle { color = Color.Blue }
        brightnessSlider().moveTo(0.5f)

        assertColor(Color.hsv(240f, 1f, 0.5f))
    }

    @Test
    fun brightness_is_kept_inside_the_allowed_range() {
        // The initial color is brighter than allowed: any change must bring it inside the range
        setPicker(initial = Color.hsv(0f, 1f, 1f), valueRange = 0f..0.5f)

        hueSlider().moveTo(120f)

        assertColor(Color.hsv(120f, 1f, 0.5f))
    }

    @Test
    fun finishing_a_change_is_reported() {
        setPicker(initial = Color.hsv(120f, 1f, 1f))
        hueSlider().moveTo(30f)
        assertTrue("onColorChangeFinished was not called", finished)
    }
}
