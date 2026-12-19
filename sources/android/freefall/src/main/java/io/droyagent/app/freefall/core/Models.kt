package io.droyagent.app.freefall.core
import io.droyagent.app.freefall.FreefallLocale

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class InputMode(
    val wireName: String,
    private val englishTitle: String,
    private val englishNote: String,
) {
    DRY_RUN("dry-run", "Dry-run", "Shows what it would do. Nothing is clicked."),
    BACKGROUND("background", "Background", "Acts in your apps while you keep working. Your pointer stays put."),
    DRIVE("drive", "Drive", "Uses your real mouse and keyboard. Move to take over."),
    GUIDE("guide", "Guide", "Explains, points and draws. You do the clicking; it never acts.");

    val title: String
        get() = FreefallLocale.text(
            when (this) {
                DRY_RUN -> "试运行"
                BACKGROUND -> "后台"
                DRIVE -> "驱动"
                GUIDE -> "指南"
            },
            englishTitle,
        )

    val note: String
        get() = FreefallLocale.text(
            when (this) {
                DRY_RUN -> "显示将执行的操作，但不会点击。"
                BACKGROUND -> "在您继续工作时在应用中执行操作，指针保持不动。"
                DRIVE -> "使用您的真实鼠标和键盘。移动指针即可接管。"
                GUIDE -> "解释、指向并绘制。由您点击；它不会执行操作。"
            },
            englishNote,
        )

    companion object {
        fun fromWire(value: String?): InputMode = entries.firstOrNull { it.wireName == value } ?: BACKGROUND
    }
}

@Serializable
enum class CaptureMode(
    val wireName: String,
    private val englishTitle: String,
) {
    SCREEN("screen", "Whole screen"),
    APP("app", "Private mode: one app");

    val title: String
        get() = FreefallLocale.text(
            when (this) {
                SCREEN -> "整个屏幕"
                APP -> "私密模式：单个应用"
            },
            englishTitle,
        )

    companion object {
        fun fromWire(value: String?): CaptureMode = entries.firstOrNull { it.wireName == value } ?: SCREEN
    }
}

@Serializable
enum class PointerTolerance(
    private val englishTitle: String,
    private val englishNote: String,
    val moveThreshold: Int,
    val moveWindowSec: Double,
    val minTravelPt: Double,
) {
    SENSITIVE("Sensitive", "The smallest pointer move stops a task.", 2, 0.25, 0.0),
    STANDARD("Standard", "A short pointer move stops a task.", 3, 0.25, 0.0),
    ASSISTIVE(
        "Assistive",
        "For gamepad, head and other assistive pointers: drift is ignored, a deliberate move still stops a task.",
        3,
        0.5,
        48.0,
    );

    val title: String
        get() = FreefallLocale.text(
            when (this) {
                SENSITIVE -> "灵敏"
                STANDARD -> "标准"
                ASSISTIVE -> "辅助"
            },
            englishTitle,
        )

    val note: String
        get() = FreefallLocale.text(
            when (this) {
                SENSITIVE -> "最小的指针移动就会停止任务。"
                STANDARD -> "短距离指针移动就会停止任务。"
                ASSISTIVE -> "对于手柄、头部和其他辅助指针：漂移会被忽略，但有意移动仍会停止任务。"
            },
            englishNote,
        )

    fun effective(forMode: InputMode): PointerTolerance = if (forMode == InputMode.BACKGROUND) STANDARD else this
}

@Serializable
enum class CursorSpeed(
    private val englishTitle: String,
    val factor: Double,
) {
    SLOW("Slow", 0.65),
    NORMAL("Normal", 1.0),
    FAST("Fast", 1.6),
    ;

    val title: String
        get() = FreefallLocale.text(
            when (this) {
                SLOW -> "慢"
                NORMAL -> "正常"
                FAST -> "快"
            },
            englishTitle,
        )
}

enum class BuddyState(val word: String) {
    IDLE(""),
    LISTENING("Listening"),
    THINKING("Thinking"),
    WORKING("Working"),
    WAITING("Waiting for you"),
    PAUSED("Paused"),
    ERROR("Error"),
    DONE("Done");

    val displayWord: String
        get() = FreefallLocale.text(
            when (this) {
                IDLE -> ""
                LISTENING -> "聆听中"
                THINKING -> "思考中"
                WORKING -> "工作中"
                WAITING -> "等待您"
                PAUSED -> "已暂停"
                ERROR -> "错误"
                DONE -> "完成"
            },
            word,
        )

    companion object {
        fun fromLabel(label: String): BuddyState = when (label) {
            "Listening" -> LISTENING
            "Thinking" -> THINKING
            "Working" -> WORKING
            "Paused" -> PAUSED
            "Waiting for you" -> WAITING
            "Error" -> ERROR
            "Done" -> DONE
            else -> IDLE
        }
    }
}

sealed interface ConnectionStatus {
    data object Off : ConnectionStatus
    data object Connecting : ConnectionStatus
    data object Connected : ConnectionStatus
    data class Unreachable(val reason: String) : ConnectionStatus
}

@Serializable
enum class StepStatus { DONE, ACTIVE, WAITING, TODO, FAILED }

@Serializable
data class Step(
    val id: String,
    val line: String,
    val text: String,
    val status: StepStatus = StepStatus.TODO,
    val ok: Boolean = true,
    val via: String = "",
    val see: Double? = null,
    val send: Double? = null,
    val think: Double? = null,
    val act: Double? = null,
    val app: Double? = null,
    val check: Double? = null,
    val waitedMs: Double? = null,
) {
    val totalMs: Double
        get() = listOfNotNull(see, send, think, act, app, check).sum()
}

@Serializable
data class TaskRecord(
    val id: String = UUID.randomUUID().toString(),
    val run: String? = null,
    val title: String,
    val state: String, // active | queued | done | stopped
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val mode: String = InputMode.DRY_RUN.wireName,
    val notes: List<String> = emptyList(),
    val steps: List<Step> = emptyList(),
) {
    val landed: Boolean get() = state == "done"
    fun durationSec(nowMs: Long = System.currentTimeMillis()): Double =
        ((endedAtMs ?: nowMs) - startedAtMs).coerceAtLeast(0L) / 1000.0
}

data class ConfirmPrompt(
    val confirmId: String,
    val cmdId: String?,
    val summary: String,
    val countdownSec: Int,
    val remainingSec: Int,
    val targetX: Float = 0.5f,
    val targetY: Float = 0.5f,
    val riskyReason: String = "",
)

data class OverlayAnnotation(
    val id: String = UUID.randomUUID().toString(),
    val shape: String, // point | circle | arrow | highlight | box | label
    val normX: Float,
    val normY: Float,
    val normW: Float = 0.22f,
    val normH: Float = 0.12f,
    val normX2: Float = 0.5f,
    val normY2: Float = 0.5f,
    val label: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class LocalSpeechModel(
    val id: String,
    val name: String,
    val size: String,
    private val englishNote: String,
) {
    val note: String
        get() = FreefallLocale.text(
            when (id) {
                "parakeet:v3" -> "推荐。准确且快速，支持 25 种欧洲语言。"
                "canary:180m-flash" -> "最快，支持英语、法语、德语或西班牙语。"
                "whisper:small" -> "最小，支持 99 种语言。单词识别较弱。"
                "whisper:turbo" -> "准确，支持 99 种语言。内存占用较高。"
                else -> englishNote
            },
            englishNote,
        )

    companion object {
        val all: List<LocalSpeechModel> = listOf(
            LocalSpeechModel("parakeet:v3", "Parakeet v3", "670 MB", "Recommended. Accurate and quick, 25 European languages."),
            LocalSpeechModel("canary:180m-flash", "Canary 180M Flash", "580 MB", "Fastest, English, French, German or Spanish."),
            LocalSpeechModel("whisper:small", "Whisper Small", "250 MB", "Smallest, 99 languages. Weaker on single words."),
            LocalSpeechModel("whisper:turbo", "Whisper Turbo", "1.1 GB", "Accurate, 99 languages. Higher memory usage."),
        )

        fun named(id: String?): LocalSpeechModel? = all.firstOrNull { it.id == id }
    }
}

data class MenuBarActivity(
    val label: BuddyState,
    val microphoneOpen: Boolean,
) {
    val displayLabel: BuddyState
        get() = when {
            label != BuddyState.IDLE && label != BuddyState.LISTENING -> label
            microphoneOpen -> BuddyState.LISTENING
            else -> BuddyState.IDLE
        }

    val isActive: Boolean
        get() = microphoneOpen || label == BuddyState.THINKING || label == BuddyState.WORKING || label == BuddyState.WAITING
}

object TaskBook {
    const val MAX_HISTORY = 200

    fun runKey(session: String?, taskId: String): String = "${session.orEmpty()}/$taskId"

    fun upsertTask(
        tasks: List<TaskRecord>,
        taskId: String,
        state: String,
        title: String,
        notes: List<String>?,
        session: String?,
        mode: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<TaskRecord> {
        val key = runKey(session, taskId)
        val existingIdx = tasks.indexOfFirst { it.run == key }
        val updated = tasks.toMutableList()
        if (existingIdx >= 0) {
            val prev = updated[existingIdx]
            updated[existingIdx] = prev.copy(
                state = state,
                title = title.ifBlank { prev.title },
                notes = notes ?: prev.notes,
                endedAtMs = if (state == "done" || state == "stopped") prev.endedAtMs ?: nowMs else prev.endedAtMs,
            )
        } else {
            updated.add(
                0,
                TaskRecord(
                    run = key,
                    title = title,
                    state = state,
                    startedAtMs = nowMs,
                    endedAtMs = if (state == "done" || state == "stopped") nowMs else null,
                    mode = mode,
                    notes = notes.orEmpty(),
                ),
            )
        }
        return retainHistory(updated, session)
    }

    fun retainHistory(tasks: List<TaskRecord>, session: String?): List<TaskRecord> {
        val prefix = runKey(session, "")
        var kept = 0
        return tasks.filter { task ->
            val activeThisSession = (task.state == "active" || task.state == "queued") &&
                (task.run?.startsWith(prefix) == true)
            if (activeThisSession) {
                true
            } else {
                kept += 1
                kept <= MAX_HISTORY
            }
        }
    }

    fun activeIndex(tasks: List<TaskRecord>, session: String?): Int? {
        val prefix = runKey(session, "")
        val idx = tasks.indexOfFirst { it.state == "active" && (it.run?.startsWith(prefix) == true) }
        return if (idx >= 0) idx else null
    }

    fun recordStep(tasks: List<TaskRecord>, step: Step, session: String?): List<TaskRecord> {
        val idx = activeIndex(tasks, session) ?: return tasks
        val mutable = tasks.toMutableList()
        val task = mutable[idx]
        val steps = task.steps.toMutableList()
        val existingStepIdx = steps.indexOfFirst { it.id == step.id }
        if (existingStepIdx >= 0) {
            steps[existingStepIdx] = step
        } else {
            steps.add(step)
        }
        mutable[idx] = task.copy(steps = steps)
        return mutable
    }

    fun applyClockReport(
        tasks: List<TaskRecord>,
        cmdId: String,
        see: Double?,
        send: Double?,
        think: Double?,
        act: Double?,
        app: Double?,
        check: Double?,
        session: String?,
    ): List<TaskRecord> {
        val prefix = runKey(session, "")
        val mutable = tasks.toMutableList()
        for (i in mutable.indices) {
            val task = mutable[i]
            if (task.run?.startsWith(prefix) != true) continue
            val j = task.steps.indexOfFirst { it.id == cmdId }
            if (j >= 0) {
                val steps = task.steps.toMutableList()
                val s = steps[j]
                steps[j] = s.copy(
                    see = see ?: s.see,
                    send = send ?: s.send,
                    think = think ?: s.think,
                    act = act ?: s.act,
                    app = app ?: s.app,
                    check = check ?: s.check,
                )
                mutable[i] = task.copy(steps = steps)
                break
            }
        }
        return mutable
    }
}

fun formatDurationShort(seconds: Double): String = when {
    seconds < 10.0 -> String.format(FreefallLocale.text("%.1f 秒", "%.1f s"), seconds)
    seconds < 60.0 -> String.format(FreefallLocale.text("%.0f 秒", "%.0f s"), seconds)
    seconds < 3600.0 -> String.format(FreefallLocale.text("%.0f 分钟", "%.0f min"), seconds / 60.0)
    else -> String.format(FreefallLocale.text("%.0f 小时", "%.0f h"), seconds / 3600.0)
}

fun formatElapsedClock(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return String.format("%d:%02d", total / 60, total % 60)
}
