package io.droyagent.app.freefall.core
import io.droyagent.app.freefall.FreefallLocale

import kotlin.math.roundToInt

enum class MouseButton(val wire: String) { LEFT("left"), RIGHT("right"), MIDDLE("middle") }

sealed interface Command {
    val verb: String
    val isGuideSafe: Boolean
    val isMutating: Boolean

    data class Move(val x: Int, val y: Int) : Command {
        override val verb = "move"; override val isGuideSafe = false; override val isMutating = false
    }

    data class Click(val x: Int, val y: Int, val button: MouseButton = MouseButton.LEFT, val count: Int = 1) : Command {
        override val verb = "click"; override val isGuideSafe = false; override val isMutating = true
    }

    data class DoubleClick(val x: Int, val y: Int) : Command {
        override val verb = "double"; override val isGuideSafe = false; override val isMutating = true
    }

    data class Drag(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : Command {
        override val verb = "drag"; override val isGuideSafe = false; override val isMutating = true
    }

    data class Scroll(val x: Int, val y: Int, val dx: Int, val dy: Int) : Command {
        override val verb = "scroll"; override val isGuideSafe = false; override val isMutating = true
    }

    data class TypeText(val text: String) : Command {
        override val verb = "type"; override val isGuideSafe = false; override val isMutating = true
    }

    data class PressKeys(val keys: List<String>) : Command {
        override val verb = "press"; override val isGuideSafe = false; override val isMutating = true
    }

    data class Wait(val ms: Int) : Command {
        override val verb = "wait"; override val isGuideSafe = true; override val isMutating = false
    }

    data class Say(val text: String) : Command {
        override val verb = "say"; override val isGuideSafe = true; override val isMutating = false
    }

    data class Done(val text: String) : Command {
        override val verb = "done"; override val isGuideSafe = true; override val isMutating = false
    }

    data class Note(val text: String) : Command {
        override val verb = "note"; override val isGuideSafe = true; override val isMutating = false
    }

    data class OpenTarget(val target: String) : Command {
        override val verb = "open"; override val isGuideSafe = false; override val isMutating = true
    }

    data class PointAt(val x: Int, val y: Int, val label: String) : Command {
        override val verb = "point"; override val isGuideSafe = true; override val isMutating = false
    }

    data class Highlight(val x: Int, val y: Int, val w: Int, val h: Int) : Command {
        override val verb = "highlight"; override val isGuideSafe = true; override val isMutating = false
    }

    data class Circle(val x: Int, val y: Int, val r: Int) : Command {
        override val verb = "circle"; override val isGuideSafe = true; override val isMutating = false
    }

    data class Arrow(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : Command {
        override val verb = "arrow"; override val isGuideSafe = true; override val isMutating = false
    }

    data object ClearInk : Command {
        override val verb = "clear"; override val isGuideSafe = true; override val isMutating = false
    }
}

sealed interface ParseResult {
    data class Ok(val command: Command, val raw: String) : ParseResult
    data class Rejected(val reason: String, val raw: String) : ParseResult
}

/**
 * Mirrors Freefall's `CommandParser` and `instant.py` grammar so instant
 * commands execute in milliseconds without requiring a remote model.
 */
object CommandParser {
    const val MAX_WAIT_MS = 10_000
    const val MAX_TYPE_CHARS = 2_000
    const val MAX_OPEN_CHARS = 200

    private val verbAliases = mapOf(
        "doubleclick" to "double",
        "double_click" to "double",
        "dblclick" to "double",
        "rightclick" to "click",
        "right_click" to "click",
        "mouse_move" to "move",
        "hover" to "move",
        "key" to "press",
        "hotkey" to "press",
        "keypress" to "press",
        "sleep" to "wait",
        "finish" to "done",
        "write" to "type",
    )

    private fun clean(line: String): String {
        var s = line
            .replace("“", "\"")
            .replace("”", "\"")
            .replace("‘", "'")
            .replace("’", "'")
            .trim()
        s = s.replace(Regex("^(?:[-*•>]+\\s*|\\d+[.)]\\s+|`+)"), "")
        while (s.endsWith("`")) s = s.dropLast(1)
        s = s.trim()
        val callMatch = Regex("^([A-Za-z_]+)\\((.*)\\)\\s*;?$").matchEntire(s)
        if (callMatch != null) {
            s = "${callMatch.groupValues[1]} ${callMatch.groupValues[2]}"
        }
        return s
    }

    private fun unquote(text: String): String {
        val s = text.trim()
        if (s.length >= 2 && (s.first() == s.last()) && (s.first() == '"' || s.first() == '\'')) {
            return s.substring(1, s.length - 1)
                .replace("\\n", "\n")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\'", "'")
                .replace("\\\\", "\\")
        }
        return s
    }

    private fun parseInt(token: String): Int? = token.toDoubleOrNull()?.roundToInt()

    fun parse(line: String): ParseResult? {
        val s = clean(line)
        if (s.isEmpty() || s.startsWith("#") || s.startsWith("//")) return null
        val verbMatch = Regex("^([A-Za-z_]+)(.*)$").matchEntire(s) ?: return null
        val rawVerb = verbMatch.groupValues[1].lowercase()
        val verb = verbAliases[rawVerb] ?: rawVerb
        val rest = verbMatch.groupValues[2].trim()
        val tokens = rest.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }

        return when (verb) {
            "move" -> {
                val x = tokens.getOrNull(0)?.let(::parseInt)
                val y = tokens.getOrNull(1)?.let(::parseInt)
                if (x == null || y == null) ParseResult.Rejected(FreefallLocale.text("move 需要 X Y", "move needs X Y"), s)
                else ParseResult.Ok(Command.Move(x, y), s)
            }
            "click" -> {
                val x = tokens.getOrNull(0)?.let(::parseInt)
                val y = tokens.getOrNull(1)?.let(::parseInt)
                if (x == null || y == null) return ParseResult.Rejected(FreefallLocale.text("click 需要 X Y", "click needs X Y"), s)
                var btn = if (rawVerb == "rightclick" || rawVerb == "right_click") MouseButton.RIGHT else MouseButton.LEFT
                var count = 1
                tokens.drop(2).forEach { t ->
                    when (val tl = t.lowercase()) {
                        "left" -> btn = MouseButton.LEFT
                        "right" -> btn = MouseButton.RIGHT
                        "middle" -> btn = MouseButton.MIDDLE
                        else -> if (tl.matches(Regex("^x[1-3]$"))) count = tl.drop(1).toInt()
                    }
                }
                ParseResult.Ok(Command.Click(x, y, btn, count), s)
            }
            "double" -> {
                val x = tokens.getOrNull(0)?.let(::parseInt)
                val y = tokens.getOrNull(1)?.let(::parseInt)
                if (x == null || y == null) ParseResult.Rejected(FreefallLocale.text("double 需要 X Y", "double needs X Y"), s)
                else ParseResult.Ok(Command.DoubleClick(x, y), s)
            }
            "drag" -> {
                if (tokens.size < 4) return ParseResult.Rejected(FreefallLocale.text("drag 需要 X1 Y1 X2 Y2", "drag needs X1 Y1 X2 Y2"), s)
                val nums = tokens.take(4).mapNotNull(::parseInt)
                if (nums.size < 4) ParseResult.Rejected(FreefallLocale.text("drag 需要数字", "drag needs numbers"), s)
                else ParseResult.Ok(Command.Drag(nums[0], nums[1], nums[2], nums[3]), s)
            }
            "scroll" -> {
                if (tokens.size < 4) return ParseResult.Rejected(FreefallLocale.text("scroll 需要 X Y DX DY", "scroll needs X Y DX DY"), s)
                val nums = tokens.take(4).mapNotNull(::parseInt)
                if (nums.size < 4) ParseResult.Rejected(FreefallLocale.text("scroll 需要数字", "scroll needs numbers"), s)
                else ParseResult.Ok(Command.Scroll(nums[0], nums[1], nums[2], nums[3]), s)
            }
            "type" -> {
                val text = unquote(rest.removePrefix(":").trim())
                when {
                    text.isEmpty() -> ParseResult.Rejected(FreefallLocale.text("type 需要文本", "type needs text"), s)
                    text.length > MAX_TYPE_CHARS -> ParseResult.Rejected(FreefallLocale.text("type 文本超过 $MAX_TYPE_CHARS 个字符", "type text exceeds $MAX_TYPE_CHARS chars"), s)
                    else -> ParseResult.Ok(Command.TypeText(text), s)
                }
            }
            "press" -> {
                val combo = rest.replace(" ", "").split("+").filter { it.isNotBlank() }.map { it.lowercase() }
                if (combo.isEmpty()) ParseResult.Rejected(FreefallLocale.text("press 需要 KEY[+KEY]", "press needs KEY[+KEY]"), s)
                else ParseResult.Ok(Command.PressKeys(combo), s)
            }
            "wait" -> {
                val ms = tokens.firstOrNull()?.let(::parseInt)
                if (ms == null || ms !in 0..MAX_WAIT_MS) ParseResult.Rejected(FreefallLocale.text("wait 必须在 0-$MAX_WAIT_MS 毫秒之间", "wait must be 0-$MAX_WAIT_MS ms"), s)
                else ParseResult.Ok(Command.Wait(ms), s)
            }
            "say" -> ParseResult.Ok(Command.Say(unquote(rest.removePrefix(":"))), s)
            "done" -> ParseResult.Ok(Command.Done(unquote(rest.removePrefix(":"))), s)
            "note" -> ParseResult.Ok(Command.Note(unquote(rest.removePrefix(":"))), s)
            "open" -> {
                val target = unquote(rest.removePrefix(":")).trim()
                if (target.isEmpty() || target.length > MAX_OPEN_CHARS) ParseResult.Rejected(FreefallLocale.text("open 需要目标", "open needs a target"), s)
                else ParseResult.Ok(Command.OpenTarget(target), s)
            }
            "point" -> {
                val x = tokens.getOrNull(0)?.let(::parseInt)
                val y = tokens.getOrNull(1)?.let(::parseInt)
                if (x == null || y == null) return ParseResult.Rejected(FreefallLocale.text("point 需要 X Y", "point needs X Y"), s)
                val label = unquote(rest.replace(Regex("^-?\\d+(?:\\.\\d+)?[\\s,]+-?\\d+(?:\\.\\d+)?"), "").trim())
                ParseResult.Ok(Command.PointAt(x, y, label), s)
            }
            "highlight", "box" -> {
                if (tokens.size < 4) return ParseResult.Rejected(FreefallLocale.text("highlight 需要 X Y W H", "highlight needs X Y W H"), s)
                val nums = tokens.take(4).mapNotNull(::parseInt)
                if (nums.size < 4) ParseResult.Rejected(FreefallLocale.text("highlight 需要数字", "highlight needs numbers"), s)
                else ParseResult.Ok(Command.Highlight(nums[0], nums[1], nums[2], nums[3]), s)
            }
            "circle" -> {
                if (tokens.size < 3) return ParseResult.Rejected(FreefallLocale.text("circle 需要 X Y R", "circle needs X Y R"), s)
                val nums = tokens.take(3).mapNotNull(::parseInt)
                if (nums.size < 3) ParseResult.Rejected(FreefallLocale.text("circle 需要数字", "circle needs numbers"), s)
                else ParseResult.Ok(Command.Circle(nums[0], nums[1], nums[2]), s)
            }
            "arrow" -> {
                if (tokens.size < 4) return ParseResult.Rejected(FreefallLocale.text("arrow 需要 X1 Y1 X2 Y2", "arrow needs X1 Y1 X2 Y2"), s)
                val nums = tokens.take(4).mapNotNull(::parseInt)
                if (nums.size < 4) ParseResult.Rejected(FreefallLocale.text("arrow 需要数字", "arrow needs numbers"), s)
                else ParseResult.Ok(Command.Arrow(nums[0], nums[1], nums[2], nums[3]), s)
            }
            "clear" -> ParseResult.Ok(Command.ClearInk, s)
            else -> null
        }
    }

    fun describe(cmd: Command): String = when (cmd) {
        is Command.Move -> FreefallLocale.text("移动到 (${cmd.x}, ${cmd.y})", "Moved to (${cmd.x}, ${cmd.y})")
        is Command.Click -> if (cmd.button == MouseButton.RIGHT) {
            FreefallLocale.text("右键点击 (${cmd.x}, ${cmd.y})", "Right-clicked (${cmd.x}, ${cmd.y})")
        } else {
            FreefallLocale.text("点击 (${cmd.x}, ${cmd.y})", "Clicked (${cmd.x}, ${cmd.y})")
        }
        is Command.DoubleClick -> FreefallLocale.text("双击 (${cmd.x}, ${cmd.y})", "Double-clicked (${cmd.x}, ${cmd.y})")
        is Command.Drag -> FreefallLocale.text("拖动到 (${cmd.x2}, ${cmd.y2})", "Dragged to (${cmd.x2}, ${cmd.y2})")
        is Command.Scroll -> when {
            cmd.dy > 0 -> FreefallLocale.text("向下滚动", "Scrolled down")
            cmd.dy < 0 -> FreefallLocale.text("向上滚动", "Scrolled up")
            cmd.dx > 0 -> FreefallLocale.text("向右滚动", "Scrolled right")
            else -> FreefallLocale.text("向左滚动", "Scrolled left")
        }
        is Command.TypeText -> FreefallLocale.text("已输入“${cmd.text.take(28)}”", "Typed \"${cmd.text.take(28)}\"")
        is Command.PressKeys -> FreefallLocale.text("已按键 ${cmd.keys.joinToString("+")}", "Pressed ${cmd.keys.joinToString("+")}")
        is Command.Wait -> FreefallLocale.text("已等待 ${cmd.ms} 毫秒", "Waited ${cmd.ms} ms")
        is Command.Say -> cmd.text
        is Command.Done -> cmd.text.ifBlank { FreefallLocale.text("完成", "Done") }
        is Command.Note -> cmd.text
        is Command.OpenTarget -> FreefallLocale.text("已打开 ${cmd.target}", "Opened ${cmd.target}")
        is Command.PointAt -> if (cmd.label.isNotBlank()) {
            FreefallLocale.text("已指向 ${cmd.label}", "Pointed at ${cmd.label}")
        } else {
            FreefallLocale.text("已指向 (${cmd.x}, ${cmd.y})", "Pointed (${cmd.x}, ${cmd.y})")
        }
        is Command.Highlight -> FreefallLocale.text("已高亮区域", "Highlighted region")
        is Command.Circle -> FreefallLocale.text("已圈出目标", "Circled target")
        is Command.Arrow -> FreefallLocale.text("已绘制箭头", "Drew arrow")
        Command.ClearInk -> FreefallLocale.text("已清除绘制", "Cleared drawings")
    }
}

/**
 * Matches everyday spoken/typed instant commands that skip the model call
 * (mirrors Freefall's `src/freefall/instant.py`).
 */
object InstantMatcher {
    private const val CENTER_X = 640
    private const val CENTER_Y = 360
    private const val DEFAULT_SCROLL = 320

    data class Match(val command: Command, val line: String, val lastScrollDy: Int? = null)

    fun match(input: String, lastScrollDy: Int? = null): Match? {
        val raw = input.trim().trimEnd('.', '!')
        val lower = raw.lowercase()
        if (lower.isEmpty()) return null

        if (lower == "again" && lastScrollDy != null) {
            return Match(Command.Scroll(CENTER_X, CENTER_Y, 0, lastScrollDy), "scroll $CENTER_X $CENTER_Y 0 $lastScrollDy", lastScrollDy)
        }
        if ((lower == "a little more" || lower == "little more") && lastScrollDy != null) {
            val half = (lastScrollDy / 2).let { if (it == 0) lastScrollDy else it }
            return Match(Command.Scroll(CENTER_X, CENTER_Y, 0, half), "scroll $CENTER_X $CENTER_Y 0 $half", half)
        }

        Regex("^scroll\\s+(down|up)(?:\\s+(?:a\\s+bit|(\\d+)))?$").matchEntire(lower)?.let { m ->
            val sign = if (m.groupValues[1] == "down") 1 else -1
            val amount = when {
                m.groupValues[2].isNotEmpty() -> m.groupValues[2].toInt().coerceIn(40, 2000)
                lower.contains("a bit") -> 140
                else -> DEFAULT_SCROLL
            }
            val dy = sign * amount
            return Match(Command.Scroll(CENTER_X, CENTER_Y, 0, dy), "scroll $CENTER_X $CENTER_Y 0 $dy", dy)
        }

        when (lower) {
            "next tab" -> return Match(Command.PressKeys(listOf("control", "tab")), "press control+tab")
            "previous tab", "prev tab" -> return Match(Command.PressKeys(listOf("control", "shift", "tab")), "press control+shift+tab")
            "zoom in" -> return Match(Command.PressKeys(listOf("cmd", "=")), "press cmd+=")
            "zoom out" -> return Match(Command.PressKeys(listOf("cmd", "-")), "press cmd+-")
            "click" -> return Match(Command.Click(CENTER_X, CENTER_Y), "click $CENTER_X $CENTER_Y")
            "double click" -> return Match(Command.DoubleClick(CENTER_X, CENTER_Y), "double $CENTER_X $CENTER_Y")
            "right click" -> return Match(Command.Click(CENTER_X, CENTER_Y, MouseButton.RIGHT), "click $CENTER_X $CENTER_Y right")
            "clear", "clear drawings" -> return Match(Command.ClearInk, "clear")
        }

        Regex("^press\\s+([a-z0-9_+\\s-]+)$").matchEntire(lower)?.let { m ->
            val keys = m.groupValues[1].replace(" ", "").split("+").filter { it.isNotBlank() }
            if (keys.isNotEmpty()) {
                return Match(Command.PressKeys(keys), "press ${keys.joinToString("+")}")
            }
        }

        Regex("^type\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(raw)?.let { m ->
            val text = m.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
            if (text.isNotEmpty()) {
                return Match(Command.TypeText(text), "type \"$text\"")
            }
        }

        Regex("^open\\s+(?:the\\s+)?(.+?)(?:\\s+folder)?$", RegexOption.IGNORE_CASE).matchEntire(raw)?.let { m ->
            val target = m.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
            if (target.isNotEmpty()) {
                return Match(Command.OpenTarget(target), "open \"$target\"")
            }
        }

        return null
    }
}
