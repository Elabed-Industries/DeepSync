package io.droyagent.terminal

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.ScrollView
import android.widget.TextView
import java.nio.charset.StandardCharsets

/**
 * Scrollable monospaced remote terminal surface used by NativeTerminalScreen.
 */
class RemoteTerminalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ScrollView(context, attrs) {

    interface Listener {
        fun onInput(epoch: Long, utf8: ByteArray)
        fun onResize(epoch: Long, cols: Int, rows: Int, cellWidth: Int, cellHeight: Int)
        fun onInteractionError(code: String)
    }

    private val outputView = TextView(context).apply {
        typeface = Typeface.MONOSPACE
        textSize = 13f
        gravity = Gravity.TOP or Gravity.START
        setPadding(24, 16, 24, 16)
        setTextIsSelectable(true)
    }

    private val buffer = StringBuilder()
    private var listener: Listener? = null
    private var epoch: Long = 0L
    private var writable: Boolean = false
    private var ctrlActive: Boolean = false
    private var altActive: Boolean = false
    private var remoteCols: Int = 80
    private var remoteRows: Int = 24

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isFillViewport = true
        addView(outputView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        setOnClickListener { requestFocus() }
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun setTerminalColors(foreground: Int, background: Int, cursorColor: Int) {
        setBackgroundColor(background)
        outputView.setTextColor(foreground)
        outputView.setBackgroundColor(background)
        outputView.highlightColor = (cursorColor and 0x00FFFFFF) or 0x44000000
    }

    fun setModifiers(control: Boolean, alt: Boolean) {
        this.ctrlActive = control
        this.altActive = alt
    }

    fun resetSnapshot(epoch: Long, ansi: ByteArray, cols: Int, rows: Int) {
        this.epoch = epoch
        this.remoteCols = cols
        this.remoteRows = rows
        buffer.setLength(0)
        buffer.append(stripAnsi(String(ansi, StandardCharsets.UTF_8)))
        outputView.text = buffer.toString()
        post { fullScroll(FOCUS_DOWN) }
    }

    fun appendOutput(epoch: Long, ansi: ByteArray) {
        if (epoch != this.epoch) return
        buffer.append(stripAnsi(String(ansi, StandardCharsets.UTF_8)))
        if (buffer.length > MAX_BUFFER_CHARS) {
            buffer.delete(0, buffer.length - MAX_BUFFER_CHARS)
        }
        outputView.text = buffer.toString()
        post { fullScroll(FOCUS_DOWN) }
    }

    fun resizeRemote(epoch: Long, cols: Int, rows: Int) {
        if (epoch != this.epoch) return
        this.remoteCols = cols
        this.remoteRows = rows
    }

    fun setWritable(epoch: Long, writable: Boolean) {
        if (epoch != this.epoch) return
        this.writable = writable
    }

    fun release() {
        listener = null
        writable = false
    }

    override fun onCheckIsTextEditor(): Boolean = writable

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!writable || text.isNullOrEmpty()) return false
                emitText(text.toString())
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                return if (event.action == KeyEvent.ACTION_DOWN) handleKey(event) else true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (!writable || beforeLength <= 0) return false
                listener?.onInput(epoch, ByteArray(beforeLength) { 0x7f.toByte() })
                return true
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handleKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun handleKey(event: KeyEvent): Boolean {
        if (!writable) return false
        val sequence = when (event.keyCode) {
            KeyEvent.KEYCODE_ENTER -> "\r"
            KeyEvent.KEYCODE_DEL -> "\u007f"
            KeyEvent.KEYCODE_TAB -> "\t"
            KeyEvent.KEYCODE_ESCAPE -> "\u001b"
            KeyEvent.KEYCODE_DPAD_UP -> "\u001b[A"
            KeyEvent.KEYCODE_DPAD_DOWN -> "\u001b[B"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001b[C"
            KeyEvent.KEYCODE_DPAD_LEFT -> "\u001b[D"
            else -> {
                val ch = event.unicodeChar
                if (ch != 0) ch.toChar().toString() else return false
            }
        }
        emitText(sequence)
        return true
    }

    private fun emitText(text: String) {
        val payload = buildString {
            for (c in text) {
                if (altActive) append('\u001b')
                if (ctrlActive && c in 'a'..'z') append((c.code - 96).toChar())
                else if (ctrlActive && c in 'A'..'Z') append((c.code - 64).toChar())
                else append(c)
            }
        }
        listener?.onInput(epoch, payload.toByteArray(StandardCharsets.UTF_8))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val cellWidth = maxOf(1, outputView.paint.measureText("M").toInt())
        val cellHeight = maxOf(1, outputView.lineHeight)
        val cols = maxOf(20, (w - outputView.paddingLeft - outputView.paddingRight) / cellWidth)
        val rows = maxOf(5, (h - outputView.paddingTop - outputView.paddingBottom) / cellHeight)
        if (cols != remoteCols || rows != remoteRows) {
            listener?.onResize(epoch, cols, rows, cellWidth, cellHeight)
        }
    }

    companion object {
        private const val MAX_BUFFER_CHARS = 65536
        private val ANSI_PATTERN = Regex("\\u001B\\[[0-9;?]*[ -/]*[@-~]")

        @JvmStatic
        fun canRenderDimensions(cols: Int, rows: Int): Boolean = cols in 1..512 && rows in 1..256

        private fun stripAnsi(value: String): String = ANSI_PATTERN.replace(value, "")
    }
}
