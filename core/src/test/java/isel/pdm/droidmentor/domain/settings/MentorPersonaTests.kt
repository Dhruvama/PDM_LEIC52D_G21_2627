package isel.pdm.droidmentor.domain.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for [toSystemInstruction]: each preference changes the text, and the API key never enters it. */
class MentorPersonaTests {

    @Test
    fun `each level has its own instruction`() {
        val instructions = MentorLevel.entries.map { MentorSettings(level = it).toSystemInstruction() }
        assertEquals(MentorLevel.entries.size, instructions.toSet().size)
    }

    @Test
    fun `code examples preference changes the instruction`() {
        assertNotEquals(
            MentorSettings(codeExamples = true).toSystemInstruction(),
            MentorSettings(codeExamples = false).toSystemInstruction(),
        )
    }

    @Test
    fun `short answers preference changes the instruction`() {
        assertNotEquals(
            MentorSettings(shortAnswers = true).toSystemInstruction(),
            MentorSettings(shortAnswers = false).toSystemInstruction(),
        )
    }

    @Test
    fun `api key is never in the instruction`() {
        val key = "not-a-real-key"
        assertFalse(key in MentorSettings(apiKey = key).toSystemInstruction())
    }

    @Test
    fun `every combination of preferences keeps the same persona`() {
        val instructions = MentorLevel.entries.flatMap { level ->
            listOf(true, false).flatMap { code ->
                listOf(true, false).map { short ->
                    MentorSettings(level = level, codeExamples = code, shortAnswers = short).toSystemInstruction()
                }
            }
        }
        val persona = instructions.first().lineSequence().first()
        assertTrue(persona.isNotBlank())
        assertTrue(instructions.all { it.startsWith(persona) })
    }

    @Test
    fun `model does not change the instruction`() {
        val instructions = GeminiModel.entries.map { MentorSettings(model = it).toSystemInstruction() }
        assertEquals(1, instructions.toSet().size)
    }
}
