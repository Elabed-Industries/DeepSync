package io.droyagent.app.freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    @Test
    fun clickParsingKeepsCommandAndCoordinates() {
        val result = CommandParser.parse("click 10 20")
        assertTrue(result is ParseResult.Ok)
        val command = (result as ParseResult.Ok).command
        assertTrue(command is Command.Click)
        val click = command as Command.Click
        assertEquals("click", click.verb)
        assertEquals(10, click.x.toInt())
        assertEquals(20, click.y.toInt())
        assertTrue(CommandParser.describe(click).contains("10"))
    }

    @Test
    fun rejectedParsingKeepsRawInput() {
        val result = CommandParser.parse("move 1")
        assertTrue(result is ParseResult.Rejected)
        assertEquals("move 1", (result as ParseResult.Rejected).raw)
    }

    @Test
    fun instantMatcherKeepsProtocolLine() {
        val match = InstantMatcher.match("scroll down")
        assertNotNull(match)
        assertTrue(match!!.line.startsWith("scroll "))
    }
}
