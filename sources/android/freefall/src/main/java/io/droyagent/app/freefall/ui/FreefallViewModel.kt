package io.droyagent.app.freefall.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.droyagent.app.freefall.FreefallLocale
import io.droyagent.app.freefall.core.BiometricCapability
import io.droyagent.app.freefall.core.BiometricScope
import io.droyagent.app.freefall.core.BrainLaunch
import io.droyagent.app.freefall.core.BuddyState
import io.droyagent.app.freefall.core.CaptureMode
import io.droyagent.app.freefall.core.ClockReportPayload
import io.droyagent.app.freefall.core.Command
import io.droyagent.app.freefall.core.CommandParser
import io.droyagent.app.freefall.core.CommandsEventPayload
import io.droyagent.app.freefall.core.ConfirmPrompt
import io.droyagent.app.freefall.core.ConfirmRequestPayload
import io.droyagent.app.freefall.core.ConnectionStatus
import io.droyagent.app.freefall.core.CursorSpeed
import io.droyagent.app.freefall.core.Disclosure
import io.droyagent.app.freefall.core.Envelope
import io.droyagent.app.freefall.core.ErrorEventPayload
import io.droyagent.app.freefall.core.EventType
import io.droyagent.app.freefall.core.FreefallConstants
import io.droyagent.app.freefall.core.InputMode
import io.droyagent.app.freefall.core.InstantMatcher
import io.droyagent.app.freefall.core.KillSwitch
import io.droyagent.app.freefall.core.LabelUpdatedPayload
import io.droyagent.app.freefall.core.LiveStatePayload
import io.droyagent.app.freefall.core.MenuBarActivity
import io.droyagent.app.freefall.core.ModelChoice
import io.droyagent.app.freefall.core.ModelPicksFile
import io.droyagent.app.freefall.core.OnboardingStep
import io.droyagent.app.freefall.core.OverlayAnnotation
import io.droyagent.app.freefall.core.ParseResult
import io.droyagent.app.freefall.core.PointerTolerance
import io.droyagent.app.freefall.core.SafetyGate
import io.droyagent.app.freefall.core.SayEventPayload
import io.droyagent.app.freefall.core.SessionCreated
import io.droyagent.app.freefall.core.Step
import io.droyagent.app.freefall.core.StepStatus
import io.droyagent.app.freefall.core.TaskBook
import io.droyagent.app.freefall.core.TaskRecord
import io.droyagent.app.freefall.core.TaskUpdatedPayload
import io.droyagent.app.freefall.data.BiometricAuthManager
import io.droyagent.app.freefall.data.BrainWebSocketClient
import io.droyagent.app.freefall.data.FreefallStorage
import io.droyagent.app.freefall.data.KeyVault
import io.droyagent.app.freefall.data.PersistedSettings
import io.droyagent.app.freefall.data.VoiceController
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.coroutines.resume

data class FreefallUiState(
    val settings: PersistedSettings = PersistedSettings(),
    val modelPicks: ModelPicksFile = ModelPicksFile(),
    val savedKeyAccounts: Set<String> = emptySet(),
    val status: ConnectionStatus = ConnectionStatus.Off,
    val brainNote: String? = null,
    val agentLabel: BuddyState = BuddyState.IDLE,
    val draft: String = "",
    val listening: Boolean = false,
    val micLevel: Float = 0f,
    val live: Boolean = false,
    val liveDetail: String? = null,
    val answer: String? = null,
    val answerIsProblem: Boolean = false,
    val answerNote: String? = null,
    val tasks: List<TaskRecord> = emptyList(),
    val appNotes: Map<String, List<String>> = emptyMap(),
    val confirmPrompt: ConfirmPrompt? = null,
    val annotations: List<OverlayAnnotation> = emptyList(),
    val companionNormX: Float = 0.72f,
    val companionNormY: Float = 0.34f,
    val pendingDisclosure: List<String>? = null,
    val onboardingStep: OnboardingStep = OnboardingStep.AGENT,
    val onboardingSeen: Set<OnboardingStep> = setOf(OnboardingStep.AGENT),
    val firstLookStatus: String? = null,
    val firstLookRunning: Boolean = false,
    val lastScrollDy: Int? = null,
    val sessionId: String? = null,
    val historyQuery: String = "",
    val selectedTaskId: String? = null,
    val snackbarMessage: String? = null,
    val reportedBrainSpecs: List<String> = emptyList(),
    val biometricStatus: BiometricCapability = BiometricCapability.UNAVAILABLE,
    val unlockedScopes: Set<BiometricScope> = emptySet(),
) {
    val isSafetySettingsLocked: Boolean
        get() = settings.biometricProtectSafetyChecks && BiometricScope.SAFETY_SETTINGS !in unlockedScopes

    val isModelSettingsLocked: Boolean
        get() = settings.biometricProtectModels && BiometricScope.MODEL_SETTINGS !in unlockedScopes

    val isAppNotesLocked: Boolean
        get() = settings.biometricProtectAppNotes && BiometricScope.APP_NOTES !in unlockedScopes
    val activeTask: TaskRecord?
        get() = tasks.firstOrNull { it.state == "active" }

    val recentTasks: List<TaskRecord>
        get() = tasks.filter { it.state != "active" }.take(5)

    val recipients: List<String>
        get() = Disclosure.recipients(
            provider = settings.provider,
            model = settings.model,
            liveProvider = if (live && !settings.voiceStaysLocal) settings.liveProvider else null,
            openAIKey = "OPENAI_API_KEY" in savedKeyAccounts,
            localBaseUrl = settings.localBaseUrl.ifBlank { null },
            voiceLocal = settings.voiceStaysLocal,
            brainSpecs = reportedBrainSpecs,
        )

    val consent: Disclosure.Consent
        get() = Disclosure.Consent(settings.acceptedRecipients)

    val disclosureAccepted: Boolean
        get() = consent.covers(recipients)

    val menuBarActivity: MenuBarActivity
        get() = MenuBarActivity(agentLabel, listening)

    val sendingText: String
        get() = Disclosure.indicator(
            capture = settings.captureMode,
            targetApp = settings.privateApp,
            recipients = recipients,
            active = menuBarActivity.isActive || live,
            voiceLocal = settings.voiceStaysLocal,
        )

    val shortSendingTitle: String
        get() = Disclosure.statusTitle(
            capture = settings.captureMode,
            targetApp = settings.privateApp,
            recipients = recipients,
            active = menuBarActivity.isActive || live,
        )

    val modelOffer: ModelChoice.Offer?
        get() = ModelChoice.offer(settings.provider) { it in savedKeyAccounts }

    val effectiveMode: InputMode
        get() = BrainLaunch.effectiveMode(settings.mode, settings.provider, settings.driveConsent)
}

class FreefallViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = FreefallStorage(application).also { FreefallLocale.initialize(application) }
    private val keyVault = KeyVault(application)
    private val killSwitch = KillSwitch()

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<FreefallUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null
    private var confirmJob: Job? = null
    private var pendingConfirmContinuation: ((Boolean) -> Unit)? = null

    private val brainClient = BrainWebSocketClient(
        onEnvelope = { env -> viewModelScope.launch { handleBrainEnvelope(env) } },
        onOpen = { viewModelScope.launch { onBrainSocketOpen() } },
        onClosed = { reason ->
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        status = ConnectionStatus.Off,
                        sessionId = null,
                        live = false,
                        reportedBrainSpecs = emptyList(),
                        brainNote = FreefallLocale.text("与 brain 断开：$reason", "Disconnected from brain: $reason"),
                    )
                }
            }
        },
        onFailure = { msg ->
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        status = ConnectionStatus.Unreachable(msg),
                        sessionId = null,
                        live = false,
                        brainNote = FreefallLocale.text("无法连接 ${it.settings.brainUrl}。使用本地即时命令和 Demo 模式。", "Brain not reachable at ${it.settings.brainUrl}. Using local instant commands & Demo mode."),
                    )
                }
            }
        },
    )

    private val voiceController = VoiceController(
        context = application,
        onPartialResult = { partial ->
            _uiState.update { it.copy(draft = partial, agentLabel = BuddyState.LISTENING) }
        },
        onFinalResult = { finalText ->
            _uiState.update { it.copy(listening = false, micLevel = 0f, draft = finalText) }
            ask(finalText, spoken = true)
        },
        onRmsLevel = { lvl -> _uiState.update { it.copy(micLevel = lvl) } },
        onError = { err ->
            _uiState.update {
                it.copy(
                    listening = false,
                    micLevel = 0f,
                    agentLabel = BuddyState.IDLE,
                    snackbarMessage = err,
                )
            }
        },
    )

    init {
        if (_uiState.value.settings.autoConnectBrain && _uiState.value.disclosureAccepted) {
            connectBrain()
        }
    }

    private fun loadInitialState(): FreefallUiState {
        val settings = storage.loadSettings()
        val picks = storage.loadModelPicks()
        val savedKeys = keyVault.savedAccounts(BrainLaunch.keyAccounts)
        val history = storage.loadHistory()
        val notes = storage.loadAppNotes()
        val bioStatus = BiometricAuthManager.capability(getApplication())
        return FreefallUiState(
            settings = settings,
            modelPicks = picks,
            savedKeyAccounts = savedKeys,
            tasks = history,
            appNotes = notes,
            selectedTaskId = history.firstOrNull()?.id,
            biometricStatus = bioStatus,
        )
    }

    private fun updateSettings(transform: (PersistedSettings) -> PersistedSettings) {
        _uiState.update { st ->
            val updated = transform(st.settings)
            storage.saveSettings(updated)
            st.copy(settings = updated)
        }
    }

    private fun persistTasks(tasks: List<TaskRecord>) {
        storage.saveHistory(tasks)
    }

    // MARK: - Input & Editing

    fun updateDraft(text: String) {
        _uiState.update { it.copy(draft = text) }
    }

    fun clearAnswer() {
        _uiState.update { it.copy(answer = null, answerIsProblem = false, answerNote = null) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun setHistoryQuery(query: String) {
        _uiState.update { it.copy(historyQuery = query) }
    }

    fun selectTask(taskId: String) {
        _uiState.update { it.copy(selectedTaskId = taskId) }
    }

    // MARK: - Voice

    fun toggleListening() {
        if (_uiState.value.listening) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun startListening() {
        voiceController.stopSpeaking()
        _uiState.update { it.copy(listening = true, agentLabel = BuddyState.LISTENING) }
        voiceController.startListening(_uiState.value.settings.sttLanguage)
    }

    fun stopListening() {
        voiceController.stopListening()
        _uiState.update { it.copy(listening = false, micLevel = 0f, agentLabel = BuddyState.IDLE) }
    }

    fun reportMicPermissionDenied() {
        _uiState.update {
            it.copy(
                listening = false,
                agentLabel = BuddyState.IDLE,
                snackbarMessage = FreefallLocale.text("需要麦克风权限才能按压说话。您仍可输入请求。", "Microphone permission is required for push to talk. You can still type requests."),
            )
        }
    }

    // MARK: - Mode, Live & Brain Connection

    fun setMode(mode: InputMode) {
        if (mode == InputMode.DRIVE && !_uiState.value.settings.driveConsent) {
            _uiState.update { it.copy(snackbarMessage = FreefallLocale.text("请先在“设置 > 安全”中开启“允许 Drive 模式”。", "Turn on Allow Drive mode in Settings > Safety first.")) }
            return
        }
        updateSettings { it.copy(mode = mode) }
        if (brainClient.isConnected()) {
            connectBrain()
        }
    }

    fun setLive(enabled: Boolean) {
        if (enabled && _uiState.value.settings.voiceStaysLocal) {
            _uiState.update {
                it.copy(snackbarMessage = FreefallLocale.text("启用“语音保留在此设备上”时，Live 模式已关闭。", "Live mode is off while Voice stays on this device is enabled."))
            }
            return
        }
        if (enabled) {
            val nextRecipients = Disclosure.recipients(
                provider = _uiState.value.settings.provider,
                model = _uiState.value.settings.model,
                liveProvider = _uiState.value.settings.liveProvider,
                openAIKey = "OPENAI_API_KEY" in _uiState.value.savedKeyAccounts,
                localBaseUrl = _uiState.value.settings.localBaseUrl.ifBlank { null },
                voiceLocal = _uiState.value.settings.voiceStaysLocal,
            )
            val missing = _uiState.value.consent.unaccepted(nextRecipients)
            if (missing.isNotEmpty()) {
                _uiState.update { it.copy(pendingDisclosure = nextRecipients) }
                return
            }
        }
        _uiState.update {
            it.copy(
                live = enabled,
                liveDetail = if (enabled) FreefallLocale.text("正在聆听和监视", "Listening and watching") else null,
                agentLabel = if (enabled) BuddyState.LISTENING else BuddyState.IDLE,
            )
        }
        if (brainClient.isConnected()) {
            if (enabled) {
                brainClient.sendLiveStart(_uiState.value.settings.liveProvider, _uiState.value.settings.speakReplies)
            } else {
                brainClient.sendLiveStop()
            }
        }
    }

    fun connectBrain() {
        val st = _uiState.value
        val missing = st.consent.unaccepted(st.recipients)
        if (!st.consent.covers(st.recipients) && st.recipients.isNotEmpty()) {
            _uiState.update { it.copy(pendingDisclosure = st.recipients) }
            return
        }
        val url = st.settings.brainUrl.trim()
        if (url.isBlank()) {
            _uiState.update { it.copy(status = ConnectionStatus.Unreachable(FreefallLocale.text("Brain URL 为空", "Brain URL is empty"))) }
            return
        }
        _uiState.update { it.copy(status = ConnectionStatus.Connecting, brainNote = FreefallLocale.text("正在连接 $url…", "Connecting to $url…")) }
        brainClient.connect(url)
    }

    fun disconnectBrain() {
        brainClient.disconnect()
        _uiState.update {
            it.copy(
                status = ConnectionStatus.Off,
                sessionId = null,
                live = false,
                brainNote = null,
                reportedBrainSpecs = emptyList(),
            )
        }
    }

    private fun onBrainSocketOpen() {
        val st = _uiState.value
        val metrics = getApplication<Application>().resources.displayMetrics
        val mode = st.effectiveMode
        brainClient.sendSessionCreate(
            mode = mode,
            captureMode = st.settings.captureMode,
            targetApp = st.settings.privateApp,
            confirmations = st.settings.confirmRisky,
            widthPt = metrics.widthPixels / metrics.density.toDouble(),
            heightPt = metrics.heightPixels / metrics.density.toDouble(),
            scale = metrics.density.toDouble(),
        )
    }

    private fun handleBrainEnvelope(env: Envelope) {
        when (env.type) {
            EventType.SESSION_CREATED -> {
                val created = runCatching { env.payload<SessionCreated>() }.getOrNull() ?: return
                brainClient.setSessionId(created.session)
                val specs = listOfNotNull(created.provider, created.decider, created.stt)
                _uiState.update {
                    it.copy(
                        status = ConnectionStatus.Connected,
                        sessionId = created.session,
                        reportedBrainSpecs = specs,
                        brainNote = FreefallLocale.text("已连接到 Freefall brain（${created.provider ?: it.settings.provider}）。", "Connected to Freefall brain (${created.provider ?: it.settings.provider})."),
                    )
                }
            }
            EventType.LABEL_UPDATED -> {
                val payload = runCatching { env.payload<LabelUpdatedPayload>() }.getOrNull() ?: return
                _uiState.update { it.copy(agentLabel = BuddyState.fromLabel(payload.label)) }
            }
            EventType.TASK_UPDATED -> {
                val p = runCatching { env.payload<TaskUpdatedPayload>() }.getOrNull() ?: return
                _uiState.update { st ->
                    val next = TaskBook.upsertTask(
                        tasks = st.tasks,
                        taskId = p.taskIdString(),
                        state = p.state,
                        title = p.title,
                        notes = p.notes,
                        session = st.sessionId,
                        mode = st.effectiveMode.wireName,
                    )
                    persistTasks(next)
                    st.copy(tasks = next)
                }
            }
            EventType.COMMANDS -> {
                val p = runCatching { env.payload<CommandsEventPayload>() }.getOrNull() ?: return
                p.cmds.forEach { wireCmd ->
                    val parsed = CommandParser.parse(wireCmd.line)
                    val label = when (parsed) {
                        is ParseResult.Ok -> CommandParser.describe(parsed.command)
                        else -> wireCmd.line
                    }
                    val step = Step(
                        id = wireCmd.cmd_id,
                        line = wireCmd.line,
                        text = label,
                        status = StepStatus.DONE,
                        ok = true,
                        see = 18.0,
                        send = 22.0,
                        think = 140.0,
                        act = 35.0,
                        app = 20.0,
                        check = 15.0,
                    )
                    _uiState.update { st ->
                        val next = TaskBook.recordStep(st.tasks, step, st.sessionId)
                        persistTasks(next)
                        st.copy(tasks = next)
                    }
                    if (parsed is ParseResult.Ok && stModeAllowsAnnotation(parsed.command)) {
                        applyOverlayCommand(parsed.command)
                    }
                    brainClient.sendCommandResult(wireCmd.cmd_id, ok = true)
                }
            }
            EventType.CLOCK_REPORT -> {
                val p = runCatching { env.payload<ClockReportPayload>() }.getOrNull() ?: return
                _uiState.update { st ->
                    val next = TaskBook.applyClockReport(
                        tasks = st.tasks,
                        cmdId = p.cmd_id,
                        see = p.obs,
                        send = p.net,
                        think = p.inf,
                        act = p.disp,
                        app = p.app,
                        check = p.fb,
                        session = st.sessionId,
                    )
                    persistTasks(next)
                    st.copy(tasks = next)
                }
            }
            EventType.CONFIRM_REQUEST -> {
                val p = runCatching { env.payload<ConfirmRequestPayload>() }.getOrNull() ?: return
                showConfirmation(
                    confirmId = p.confirm_id,
                    cmdId = p.cmd_id,
                    summary = p.summary,
                    reason = FreefallLocale.text("brain 安全网关要求确认", "Confirmation required by brain safety gate"),
                    seconds = p.countdown_s.toInt().coerceIn(1, 30),
                ) { approved ->
                    brainClient.sendConfirmReply(p.confirm_id, approved)
                }
            }
            EventType.SAY -> {
                val p = runCatching { env.payload<SayEventPayload>() }.getOrNull() ?: return
                showAnswer(p.text, isProblem = false)
            }
            EventType.LIVE_STATE -> {
                val p = runCatching { env.payload<LiveStatePayload>() }.getOrNull() ?: return
                _uiState.update {
                    it.copy(
                        live = p.on,
                        liveDetail = p.error ?: if (p.on) FreefallLocale.text("正在聆听和监视", "Listening and watching") else null,
                    )
                }
            }
            EventType.ERROR -> {
                val p = runCatching { env.payload<ErrorEventPayload>() }.getOrNull() ?: return
                showAnswer(p.message, isProblem = true)
                _uiState.update { it.copy(agentLabel = BuddyState.ERROR) }
            }
        }
    }

    private fun stModeAllowsAnnotation(cmd: Command): Boolean =
        cmd is Command.PointAt || cmd is Command.Highlight || cmd is Command.Circle ||
            cmd is Command.Arrow || cmd is Command.ClearInk

    // MARK: - Executing Requests (Brain / Instant Commands / Demo Scripted Plan)

    fun ask(rawText: String, replay: Boolean = false, spoken: Boolean = false) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        _uiState.update { it.copy(draft = "") }

        if (_uiState.value.status == ConnectionStatus.Connected && brainClient.isConnected() && !replay) {
            brainClient.sendTextInput(text, replay = false, spoken = spoken)
            _uiState.update { it.copy(agentLabel = BuddyState.THINKING) }
            return
        }

        // Instant command check (runs in milliseconds with no model/key)
        val instant = InstantMatcher.match(text, _uiState.value.lastScrollDy)
        if (instant != null) {
            runLocalPlan(
                title = text,
                steps = listOf(instant.line to instant.command),
                isInstant = true,
                newScrollDy = instant.lastScrollDy,
                replay = replay,
            )
            return
        }

        // Check disclosure before remote/non-demo model work
        val st = _uiState.value
        val provider = BrainLaunch.provider(st.settings.provider)
        if (!provider.scripted && !st.disclosureAccepted) {
            _uiState.update { it.copy(pendingDisclosure = st.recipients) }
            return
        }

        // Run local Demo/Dry-run simulation pipeline with authentic safety checks & 6-clock timings
        val planned = buildDemoPlan(text, st.effectiveMode)
        runLocalPlan(
            title = text,
            steps = planned,
            isInstant = false,
            newScrollDy = null,
            replay = replay,
        )
    }

    private fun buildDemoPlan(request: String, mode: InputMode): List<Pair<String, Command>> {
        val lower = request.lowercase()
        return when {
            mode == InputMode.GUIDE -> listOf(
                "point 420 260 \"Search field\"" to Command.PointAt(420, 260, FreefallLocale.text("搜索字段", "Search field")),
                "circle 420 260 44" to Command.Circle(420, 260, 44),
                "arrow 220 460 410 290" to Command.Arrow(220, 460, 410, 290),
                "say \"Tap the highlighted search field to get started.\"" to Command.Say(FreefallLocale.text("点击高亮的搜索字段以开始。", "Tap the highlighted search field to get started.")),
                "done \"Guide shown\"" to Command.Done(FreefallLocale.text("指南已显示", "Guide shown")),
            )
            lower.contains("delete") || lower.contains("remove") -> listOf(
                "move 640 320" to Command.Move(640, 320),
                "click 640 320" to Command.Click(640, 320),
                "done \"Delete step evaluated\"" to Command.Done(FreefallLocale.text("删除步骤已评估", "Delete step evaluated")),
            )
            lower.contains("send") || lower.contains("email") || lower.contains("pay") || lower.contains("buy") -> listOf(
                "move 520 410" to Command.Move(520, 410),
                "click 520 410" to Command.Click(520, 410),
                "done \"Action completed\"" to Command.Done(FreefallLocale.text("操作已完成", "Action completed")),
            )
            lower.contains("quit") || lower.contains("close") -> listOf(
                "press cmd+w" to Command.PressKeys(listOf("cmd", "w")),
                "done \"Close evaluated\"" to Command.Done(FreefallLocale.text("关闭已评估", "Close evaluated")),
            )
            lower.contains("search") || lower.contains("find") -> {
                val query = request.replace(Regex("^(search|find)(\\s+for)?\\s+", RegexOption.IGNORE_CASE), "").ifBlank { "Freefall" }
                listOf(
                    "click 480 260" to Command.Click(480, 260),
                    "type \"$query\"" to Command.TypeText(query),
                    "press return" to Command.PressKeys(listOf("return")),
                    "done \"Searched for $query\"" to Command.Done(FreefallLocale.text("已搜索 $query", "Searched for $query")),
                )
            }
            else -> listOf(
                "point 540 300 \"Target\"" to Command.PointAt(540, 300, FreefallLocale.text("目标", "Target")),
                "click 540 300" to Command.Click(540, 300),
                "done \"Planned: ${request.take(40)}\"" to Command.Done(FreefallLocale.text("已规划：${request.take(40)}", "Planned: ${request.take(40)}")),
            )
        }
    }

    private fun runLocalPlan(
        title: String,
        steps: List<Pair<String, Command>>,
        isInstant: Boolean,
        newScrollDy: Int?,
        replay: Boolean,
    ) {
        runJob?.cancel()
        killSwitch.reset()
        val session = "local_${UUID.randomUUID().toString().take(8)}"
        val taskId = "1"
        val effectiveMode = if (replay) InputMode.DRY_RUN else _uiState.value.effectiveMode

        runJob = viewModelScope.launch {
            _uiState.update { st ->
                val updatedTasks = TaskBook.upsertTask(
                    tasks = st.tasks,
                    taskId = taskId,
                    state = "active",
                    title = title,
                    notes = if (isInstant) listOf(FreefallLocale.text("即时命令 · 已跳过模型调用", "Instant command · skipped model call")) else listOf("${st.settings.provider} · ${effectiveMode.title}"),
                    session = session,
                    mode = effectiveMode.wireName,
                )
                persistTasks(updatedTasks)
                st.copy(
                    tasks = updatedTasks,
                    agentLabel = if (isInstant) BuddyState.WORKING else BuddyState.THINKING,
                    lastScrollDy = newScrollDy ?: st.lastScrollDy,
                    annotations = if (steps.any { it.second is Command.ClearInk }) emptyList() else st.annotations,
                )
            }

            if (!isInstant) {
                delay(320)
            }
            _uiState.update { it.copy(agentLabel = BuddyState.WORKING) }

            var failedOrCancelled = false
            for ((idx, pair) in steps.withIndex()) {
                val (line, cmd) = pair
                val cmdId = "cmd_${idx + 1}"
                val description = CommandParser.describe(cmd)
                val stepStart = System.currentTimeMillis()

                // Add as active step
                val activeStep = Step(id = cmdId, line = line, text = description, status = StepStatus.ACTIVE)
                _uiState.update { st ->
                    val next = TaskBook.recordStep(st.tasks, activeStep, session)
                    st.copy(tasks = next)
                }

                // Evaluate safety gate
                val risk = SafetyGate.evaluate(
                    userRequest = title,
                    command = cmd,
                    line = line,
                    confirmRiskyEnabled = _uiState.value.settings.confirmRisky,
                    mode = effectiveMode,
                )

                var waitedMs = 0.0
                if (risk.needsConfirmation) {
                    val waitStart = System.currentTimeMillis()
                    _uiState.update { st ->
                        val waitingStep = activeStep.copy(status = StepStatus.WAITING)
                        val next = TaskBook.recordStep(st.tasks, waitingStep, session)
                        st.copy(tasks = next, agentLabel = BuddyState.WAITING)
                    }
                    val approved = awaitConfirmation(
                        confirmId = "cfm_${UUID.randomUUID().toString().take(8)}",
                        cmdId = cmdId,
                        summary = risk.summary,
                        reason = risk.reason,
                        seconds = _uiState.value.settings.countdownSec,
                    )
                    waitedMs = (System.currentTimeMillis() - waitStart).toDouble()
                    if (!approved) {
                        val failedStep = activeStep.copy(
                            status = StepStatus.FAILED,
                            ok = false,
                            waitedMs = waitedMs,
                            act = waitedMs,
                        )
                        _uiState.update { st ->
                            val next = TaskBook.recordStep(st.tasks, failedStep, session)
                            st.copy(tasks = next, agentLabel = BuddyState.PAUSED)
                        }
                        showAnswer(FreefallLocale.text("已取消：${risk.summary} 未执行。", "Cancelled: ${risk.summary} did not run."), isProblem = false)
                        failedOrCancelled = true
                        break
                    }
                    _uiState.update { it.copy(agentLabel = BuddyState.WORKING) }
                }

                // Visual companion feedback
                animateCompanionFor(cmd)
                applyOverlayCommand(cmd)
                if (cmd is Command.Say) {
                    showAnswer(cmd.text, isProblem = false)
                }

                val speedFactor = _uiState.value.settings.cursorSpeed.factor
                val stepDelay = (if (isInstant) 90L else (340L / speedFactor).toLong()).coerceAtLeast(60L)
                delay(stepDelay)

                val elapsed = (System.currentTimeMillis() - stepStart).toDouble()
                val completedStep = activeStep.copy(
                    status = StepStatus.DONE,
                    ok = true,
                    see = if (isInstant) 4.0 else 28.0,
                    send = if (isInstant) 1.0 else 32.0,
                    think = if (isInstant) 2.0 else 290.0,
                    act = if (waitedMs > 0) waitedMs + 34.0 else 26.0,
                    app = if (isInstant) 16.0 else 42.0,
                    check = (elapsed - waitedMs).coerceAtLeast(12.0).coerceAtMost(95.0),
                    waitedMs = if (waitedMs > 0) waitedMs else null,
                )
                _uiState.update { st ->
                    val next = TaskBook.recordStep(st.tasks, completedStep, session)
                    st.copy(tasks = next)
                }
            }

            val finalState = if (failedOrCancelled) "stopped" else "done"
            _uiState.update { st ->
                val next = TaskBook.upsertTask(
                    tasks = st.tasks,
                    taskId = taskId,
                    state = finalState,
                    title = title,
                    notes = null,
                    session = session,
                    mode = effectiveMode.wireName,
                )
                persistTasks(next)
                st.copy(
                    tasks = next,
                    selectedTaskId = next.firstOrNull()?.id ?: st.selectedTaskId,
                    agentLabel = if (failedOrCancelled) BuddyState.PAUSED else BuddyState.DONE,
                )
            }

            if (!failedOrCancelled && _uiState.value.answer == null && isInstant) {
                showAnswer(FreefallLocale.text("即时（${effectiveMode.title}）：${CommandParser.describe(steps.first().second)}", "Instant (${effectiveMode.title}): ${CommandParser.describe(steps.first().second)}"), isProblem = false)
            }

            delay(1800)
            _uiState.update { st ->
                if (st.activeTask == null && !st.listening && st.confirmPrompt == null) {
                    st.copy(agentLabel = BuddyState.IDLE)
                } else {
                    st
                }
            }
        }
    }

    private fun animateCompanionFor(cmd: Command) {
        val (nx, ny) = when (cmd) {
            is Command.Move -> (cmd.x / 1280f) to (cmd.y / 720f)
            is Command.Click -> (cmd.x / 1280f) to (cmd.y / 720f)
            is Command.DoubleClick -> (cmd.x / 1280f) to (cmd.y / 720f)
            is Command.Scroll -> 0.52f to if (cmd.dy > 0) 0.72f else 0.28f
            is Command.PointAt -> (cmd.x / 1280f) to (cmd.y / 720f)
            is Command.Circle -> (cmd.x / 1280f) to (cmd.y / 720f)
            is Command.Drag -> (cmd.x2 / 1280f) to (cmd.y2 / 720f)
            else -> _uiState.value.companionNormX to _uiState.value.companionNormY
        }
        _uiState.update {
            it.copy(
                companionNormX = nx.coerceIn(0.12f, 0.88f),
                companionNormY = ny.coerceIn(0.14f, 0.86f),
            )
        }
    }

    private fun applyOverlayCommand(cmd: Command) {
        if (!_uiState.value.settings.drawingOn) return
        val newAnnotation = when (cmd) {
            is Command.PointAt -> OverlayAnnotation(
                shape = "point",
                normX = (cmd.x / 1280f).coerceIn(0.1f, 0.9f),
                normY = (cmd.y / 720f).coerceIn(0.1f, 0.9f),
                label = cmd.label,
            )
            is Command.Circle -> OverlayAnnotation(
                shape = "circle",
                normX = (cmd.x / 1280f).coerceIn(0.1f, 0.9f),
                normY = (cmd.y / 720f).coerceIn(0.1f, 0.9f),
                normW = (cmd.r * 2f / 1280f).coerceIn(0.08f, 0.35f),
                normH = (cmd.r * 2f / 720f).coerceIn(0.08f, 0.35f),
            )
            is Command.Arrow -> OverlayAnnotation(
                shape = "arrow",
                normX = (cmd.x1 / 1280f).coerceIn(0.05f, 0.95f),
                normY = (cmd.y1 / 720f).coerceIn(0.05f, 0.95f),
                normX2 = (cmd.x2 / 1280f).coerceIn(0.05f, 0.95f),
                normY2 = (cmd.y2 / 720f).coerceIn(0.05f, 0.95f),
            )
            is Command.Highlight -> OverlayAnnotation(
                shape = "highlight",
                normX = (cmd.x / 1280f).coerceIn(0.05f, 0.9f),
                normY = (cmd.y / 720f).coerceIn(0.05f, 0.9f),
                normW = (cmd.w / 1280f).coerceIn(0.1f, 0.6f),
                normH = (cmd.h / 720f).coerceIn(0.08f, 0.4f),
            )
            Command.ClearInk -> {
                _uiState.update { it.copy(annotations = emptyList()) }
                return
            }
            else -> null
        }
        if (newAnnotation != null) {
            _uiState.update { st -> st.copy(annotations = (st.annotations + newAnnotation).takeLast(6)) }
        }
    }

    fun clearAnnotations() {
        _uiState.update { it.copy(annotations = emptyList()) }
    }

    fun dismissAnnotation(id: String) {
        _uiState.update { st -> st.copy(annotations = st.annotations.filterNot { it.id == id }) }
    }

    // MARK: - Confirmations & Emergency Stop

    private suspend fun awaitConfirmation(
        confirmId: String,
        cmdId: String?,
        summary: String,
        reason: String,
        seconds: Int,
    ): Boolean = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        showConfirmation(confirmId, cmdId, summary, reason, seconds) { approved ->
            if (cont.isActive) cont.resume(approved)
        }
        cont.invokeOnCancellation {
            confirmJob?.cancel()
            _uiState.update { it.copy(confirmPrompt = null) }
        }
    }

    private fun showConfirmation(
        confirmId: String,
        cmdId: String?,
        summary: String,
        reason: String,
        seconds: Int,
        onResult: (Boolean) -> Unit,
    ) {
        confirmJob?.cancel()
        pendingConfirmContinuation = onResult
        val total = seconds.coerceIn(1, 30)
        _uiState.update {
            it.copy(
                confirmPrompt = ConfirmPrompt(
                    confirmId = confirmId,
                    cmdId = cmdId,
                    summary = summary,
                    countdownSec = total,
                    remainingSec = total,
                    riskyReason = reason,
                ),
            )
        }
        confirmJob = viewModelScope.launch {
            var remaining = total
            while (remaining > 0) {
                delay(1000)
                remaining -= 1
                _uiState.update { st ->
                    st.confirmPrompt?.let { p -> st.copy(confirmPrompt = p.copy(remainingSec = remaining)) } ?: st
                }
            }
            replyConfirm(approved = false)
        }
    }

    fun replyConfirm(approved: Boolean) {
        confirmJob?.cancel()
        confirmJob = null
        val callback = pendingConfirmContinuation
        pendingConfirmContinuation = null
        _uiState.update { it.copy(confirmPrompt = null) }
        callback?.invoke(approved)
    }

    fun stopActiveTask() {
        runJob?.cancel()
        confirmJob?.cancel()
        pendingConfirmContinuation?.invoke(false)
        pendingConfirmContinuation = null
        voiceController.stopSpeaking()
        stopListening()
        if (brainClient.isConnected()) {
            brainClient.sendInputNack("escape")
        }
        _uiState.update { st ->
            val updated = st.tasks.map { t ->
                if (t.state == "active") t.copy(state = "stopped", endedAtMs = System.currentTimeMillis()) else t
            }
            persistTasks(updated)
            st.copy(
                tasks = updated,
                confirmPrompt = null,
                agentLabel = BuddyState.PAUSED,
                snackbarMessage = FreefallLocale.text("已停止。", "Stopped."),
            )
        }
    }

    private fun showAnswer(text: String, isProblem: Boolean) {
        _uiState.update { it.copy(answer = text, answerIsProblem = isProblem, answerNote = null) }
        if (!isProblem && _uiState.value.settings.speakReplies) {
            voiceController.speak(text)
        }
    }

    // MARK: - Clipboard & Reports

    fun copyToClipboard(text: String, label: String = "Freefall", toast: String = FreefallLocale.text("已复制", "Copied")) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        _uiState.update { it.copy(answerNote = toast, snackbarMessage = toast) }
    }

    fun copyDiagnosticReport() {
        val st = _uiState.value
        val report = buildString {
            appendLine(FreefallLocale.text("Freefall Android v${FreefallConstants.VERSION} 诊断报告", "Freefall Android v${FreefallConstants.VERSION} diagnostic report"))
            appendLine(FreefallLocale.text("提供商：${st.settings.provider}（${st.settings.model}）", "Provider: ${st.settings.provider} (${st.settings.model})"))
            appendLine(FreefallLocale.text("模式：${st.effectiveMode.wireName}", "Mode: ${st.effectiveMode.wireName}"))
            appendLine(FreefallLocale.text("捕获：${st.settings.captureMode.wireName}", "Capture: ${st.settings.captureMode.wireName}"))
            appendLine(FreefallLocale.text(
                "Brain URL：${if (st.isModelSettingsLocked) "（已锁定）" else st.settings.brainUrl}",
                "Brain URL: ${if (st.isModelSettingsLocked) "(locked)" else st.settings.brainUrl}",
            ))
            appendLine(FreefallLocale.text("状态：${st.status::class.simpleName}", "Status: ${st.status::class.simpleName}"))
            appendLine(FreefallLocale.text("语音仅本地：${st.settings.voiceStaysLocal}", "Voice stays local: ${st.settings.voiceStaysLocal}"))
            appendLine(FreefallLocale.text(
                "已保存的密钥名称：${st.savedKeyAccounts.sorted().joinToString(", ").ifBlank { "无" }}",
                "Saved key names: ${st.savedKeyAccounts.sorted().joinToString(", ").ifBlank { "none" }}",
            ))
            appendLine(FreefallLocale.text("历史项目：${st.tasks.size}", "History items: ${st.tasks.size}"))
        }
        copyToClipboard(report, label = FreefallLocale.text("Freefall 报告", "Freefall report"), toast = FreefallLocale.text("已复制诊断报告", "Diagnostic report copied"))
    }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(intent)
        }
    }

    // MARK: - Settings Mutators (Biometric-Guarded)

    private fun requireUnlocked(scope: BiometricScope, isLocked: Boolean): Boolean {
        if (isLocked) {
            _uiState.update {
                it.copy(snackbarMessage = FreefallLocale.text("请先使用生物识别解锁 ${scope.title}。", "Unlock ${scope.title.lowercase()} with biometrics first."))
            }
            return false
        }
        return true
    }

    fun chooseProvider(name: String) {
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return
        val nextModel = ModelChoice.preselectedModel(name, _uiState.value.modelPicks)
        updateSettings { it.copy(provider = name, model = nextModel) }
    }

    fun setModel(model: String) {
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return
        updateSettings { it.copy(model = model.trim()) }
    }

    fun setBrainUrl(url: String) {
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return
        updateSettings { it.copy(brainUrl = url.trim()) }
    }

    fun setAutoConnectBrain(enabled: Boolean) {
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return
        updateSettings { it.copy(autoConnectBrain = enabled) }
    }

    fun setConfirmRisky(enabled: Boolean) {
        if (!requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings { it.copy(confirmRisky = enabled) }
    }

    fun setCountdownSec(seconds: Int) {
        if (!requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings { it.copy(countdownSec = seconds.coerceIn(1, 10)) }
    }

    fun setDriveConsent(enabled: Boolean) {
        if (!requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings {
            val nextMode = if (!enabled && it.mode == InputMode.DRIVE) InputMode.BACKGROUND else it.mode
            it.copy(driveConsent = enabled, mode = nextMode)
        }
    }

    fun setPointerTolerance(tolerance: PointerTolerance) {
        if (!requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings { it.copy(pointerTolerance = tolerance) }
    }

    fun setShowBuddy(enabled: Boolean) {
        updateSettings { it.copy(showBuddy = enabled) }
    }

    fun setFollowPointer(enabled: Boolean) {
        updateSettings { it.copy(followPointer = enabled) }
    }

    fun setSpeed(speed: Float) {
        updateSettings { it.copy(speed = speed.coerceIn(0f, 1f)) }
    }

    fun setDrawingOn(enabled: Boolean) {
        updateSettings { it.copy(drawingOn = enabled) }
        if (!enabled) clearAnnotations()
    }

    fun setDrawingsVisible(enabled: Boolean) {
        updateSettings { it.copy(drawingsVisible = enabled) }
    }

    fun setCursorSpeed(speed: CursorSpeed) {
        updateSettings { it.copy(cursorSpeed = speed) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        updateSettings { it.copy(captureMode = mode) }
    }

    fun setPrivateApp(app: String) {
        updateSettings { it.copy(privateApp = app.trim()) }
    }

    fun setSpeakReplies(enabled: Boolean) {
        updateSettings { it.copy(speakReplies = enabled) }
        if (enabled) voiceController.initTts() else voiceController.stopSpeaking()
    }

    fun setVoiceStaysLocal(enabled: Boolean) {
        updateSettings { it.copy(voiceStaysLocal = enabled) }
        if (enabled && _uiState.value.live) {
            setLive(false)
        }
    }

    fun setLocalSpeechModel(id: String) {
        updateSettings { it.copy(localSpeechModelId = id) }
    }

    fun setSttLanguage(lang: String) {
        updateSettings { it.copy(sttLanguage = lang.trim().ifBlank { "auto" }) }
    }

    fun setMemoryEnabled(enabled: Boolean) {
        updateSettings { it.copy(memoryEnabled = enabled) }
    }

    fun setAppNotesEnabled(enabled: Boolean) {
        updateSettings { it.copy(appNotesEnabled = enabled) }
    }

    fun saveApiKey(account: String, secret: String): Boolean {
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return false
        val ok = keyVault.save(account, secret)
        if (ok) {
            val saved = keyVault.savedAccounts(BrainLaunch.keyAccounts)
            _uiState.update { st ->
                val switchTo = if (BrainLaunch.provider(st.settings.provider).scripted) {
                    BrainLaunch.providers.firstOrNull { it.keyAccount == account }?.name
                } else {
                    null
                }
                val updatedSettings = if (switchTo != null) {
                    st.settings.copy(
                        provider = switchTo,
                        model = ModelChoice.preselectedModel(switchTo, st.modelPicks),
                    ).also(storage::saveSettings)
                } else {
                    st.settings
                }
                st.copy(
                    savedKeyAccounts = saved,
                    settings = updatedSettings,
                    snackbarMessage = FreefallLocale.text("$account 已保存到 Android Keystore。", "$account saved in Android Keystore."),
                )
            }
        }
        return ok
    }

    fun removeApiKey(account: String) {
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return
        keyVault.remove(account)
        val saved = keyVault.savedAccounts(BrainLaunch.keyAccounts)
        _uiState.update { it.copy(savedKeyAccounts = saved, snackbarMessage = FreefallLocale.text("已移除 $account。", "Removed $account.")) }
    }

    fun acceptModelOffer() {
        val offer = _uiState.value.modelOffer ?: return
        if (!requireUnlocked(BiometricScope.MODEL_SETTINGS, _uiState.value.isModelSettingsLocked)) return
        offer.provider?.let { chooseProvider(it) }
    }

    // MARK: - Biometric Auth State

    fun refreshBiometricStatus() {
        val status = BiometricAuthManager.capability(getApplication())
        _uiState.update { it.copy(biometricStatus = status) }
    }

    fun markScopeUnlocked(scope: BiometricScope) {
        _uiState.update { it.copy(unlockedScopes = it.unlockedScopes + scope) }
    }

    fun lockScope(scope: BiometricScope) {
        _uiState.update { it.copy(unlockedScopes = it.unlockedScopes - scope) }
    }

    fun lockAllProtectedScopes() {
        _uiState.update {
            if (it.unlockedScopes.isEmpty()) it else it.copy(unlockedScopes = emptySet())
        }
    }

    fun reportBiometricError(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun setBiometricProtectSafetyChecks(enabled: Boolean) {
        if (!enabled && !requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings { it.copy(biometricProtectSafetyChecks = enabled) }
        if (enabled) lockScope(BiometricScope.SAFETY_SETTINGS)
    }

    fun setBiometricProtectModels(enabled: Boolean) {
        if (!requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings { it.copy(biometricProtectModels = enabled) }
        if (enabled) lockScope(BiometricScope.MODEL_SETTINGS)
    }

    fun setBiometricProtectAppNotes(enabled: Boolean) {
        if (!requireUnlocked(BiometricScope.SAFETY_SETTINGS, _uiState.value.isSafetySettingsLocked)) return
        updateSettings { it.copy(biometricProtectAppNotes = enabled) }
        if (enabled) lockScope(BiometricScope.APP_NOTES)
    }

    // MARK: - Per-app Notes

    fun addAppNote(appName: String, note: String) {
        if (!requireUnlocked(BiometricScope.APP_NOTES, _uiState.value.isAppNotesLocked)) return
        val app = appName.trim()
        val text = note.trim()
        if (app.isEmpty() || text.isEmpty()) return
        _uiState.update { st ->
            val current = st.appNotes.toMutableMap()
            val list = current[app].orEmpty().toMutableList()
            if (current.size >= 10 && app !in current) {
                return@update st.copy(snackbarMessage = FreefallLocale.text("最多 10 个应用可有备注。", "Up to 10 apps can have notes."))
            }
            if (list.size >= 5) {
                return@update st.copy(snackbarMessage = FreefallLocale.text("每个应用最多 5 条备注。", "Up to 5 notes per app."))
            }
            list.add(text)
            current[app] = list
            val saved = storage.saveAppNotes(current)
            if (!saved) {
                return@update st.copy(snackbarMessage = FreefallLocale.text("无法在 Keystore 中加密备注。", "Could not encrypt note in Keystore."))
            }
            st.copy(appNotes = current, snackbarMessage = FreefallLocale.text("已为 $app 保存加密备注。", "Encrypted note saved for $app."))
        }
    }

    fun removeAppNotes(appName: String) {
        if (!requireUnlocked(BiometricScope.APP_NOTES, _uiState.value.isAppNotesLocked)) return
        _uiState.update { st ->
            val current = st.appNotes.toMutableMap()
            current.remove(appName)
            val saved = storage.saveAppNotes(current)
            if (!saved) {
                return@update st.copy(snackbarMessage = FreefallLocale.text("无法更新加密备注。", "Could not update encrypted notes."))
            }
            st.copy(appNotes = current, snackbarMessage = FreefallLocale.text("已移除 $appName 的备注。", "Removed notes for $appName."))
        }
    }

    // MARK: - Consent & Onboarding

    fun acceptDisclosure(recipients: List<String> = _uiState.value.recipients) {
        val updatedConsent = _uiState.value.consent.accept(recipients)
        updateSettings { it.copy(acceptedRecipients = updatedConsent.accepted) }
        _uiState.update { it.copy(pendingDisclosure = null) }
    }

    fun dismissDisclosure() {
        _uiState.update { it.copy(pendingDisclosure = null) }
    }

    fun runFirstLook() {
        _uiState.update { it.copy(firstLookRunning = true, firstLookStatus = FreefallLocale.text("正在运行试运行…", "Running dry-run…")) }
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            val instant = InstantMatcher.match(FreefallConstants.INSTANT_DEMO_TEXT)
            delay(220)
            val ms = System.currentTimeMillis() - start
            _uiState.update {
                it.copy(
                    firstLookRunning = false,
                    firstLookStatus = if (instant != null) {
                        FreefallLocale.text(
                            "在 $ms 毫秒内完成：“${FreefallConstants.INSTANT_DEMO_TEXT}”已转换为滚动，未调用模型。试运行，没有移动任何内容。",
                            "Done in $ms ms: \u201C${FreefallConstants.INSTANT_DEMO_TEXT}\u201D became a scroll, with no model. Dry run, nothing moved.",
                        )
                    } else {
                        FreefallLocale.text("试运行完成。", "Dry run finished.")
                    },
                )
            }
        }
    }

    fun onboardingNext() {
        val st = _uiState.value
        if (st.onboardingStep == OnboardingStep.SHARE) {
            acceptDisclosure(st.recipients)
        }
        val next = OnboardingStep.entries.getOrNull(st.onboardingStep.ordinal + 1)
        if (next == null) {
            finishOnboarding()
        } else {
            _uiState.update {
                it.copy(onboardingStep = next, onboardingSeen = it.onboardingSeen + next)
            }
        }
    }

    fun onboardingBack() {
        val st = _uiState.value
        val prev = OnboardingStep.entries.getOrNull(st.onboardingStep.ordinal - 1) ?: return
        _uiState.update { it.copy(onboardingStep = prev) }
    }

    fun onboardingSkip() {
        val st = _uiState.value
        val target = OnboardingStep.entries.firstOrNull { it.ordinal > st.onboardingStep.ordinal && it.isGate }
            ?: OnboardingStep.PRACTICE
        _uiState.update { it.copy(onboardingStep = target, onboardingSeen = it.onboardingSeen + target) }
    }

    fun finishOnboarding() {
        updateSettings { it.copy(onboarded = true) }
    }

    fun restartOnboarding() {
        _uiState.update {
            it.copy(
                onboardingStep = OnboardingStep.AGENT,
                onboardingSeen = setOf(OnboardingStep.AGENT),
                firstLookStatus = null,
            )
        }
        updateSettings { it.copy(onboarded = false) }
    }

    fun replayTaskInDryRun(task: TaskRecord) {
        setMode(InputMode.DRY_RUN)
        ask(task.title, replay = true)
    }

    fun clearHistory() {
        storage.saveHistory(emptyList())
        _uiState.update { it.copy(tasks = emptyList(), selectedTaskId = null, snackbarMessage = FreefallLocale.text("历史已清除。", "History cleared.")) }
    }

    override fun onCleared() {
        super.onCleared()
        brainClient.disconnect()
        voiceController.release()
    }
}
