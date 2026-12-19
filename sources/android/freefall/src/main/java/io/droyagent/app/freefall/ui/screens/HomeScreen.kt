package io.droyagent.app.freefall.ui.screens
import io.droyagent.app.freefall.FreefallLocale

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.droyagent.app.freefall.R
import io.droyagent.app.freefall.core.BiometricScope
import io.droyagent.app.freefall.core.BrainLaunch
import io.droyagent.app.freefall.core.BuddyState
import io.droyagent.app.freefall.core.ConnectionStatus
import io.droyagent.app.freefall.core.OverlayAnnotation
import io.droyagent.app.freefall.core.Step
import io.droyagent.app.freefall.core.StepStatus
import io.droyagent.app.freefall.core.TaskRecord
import io.droyagent.app.freefall.data.BiometricAuthManager
import io.droyagent.app.freefall.data.findFragmentActivity
import io.droyagent.app.freefall.core.formatDurationShort
import io.droyagent.app.freefall.core.formatElapsedClock
import io.droyagent.app.freefall.ui.FreefallUiState
import io.droyagent.app.freefall.ui.FreefallViewModel
import io.droyagent.app.freefall.ui.components.ConfirmActionCard
import io.droyagent.app.freefall.ui.components.DropCompanionMark
import io.droyagent.app.freefall.ui.components.KeycapBadge
import io.droyagent.app.freefall.ui.components.ModeSegments
import io.droyagent.app.freefall.ui.components.SectionHeader
import io.droyagent.app.freefall.ui.components.StatusDot
import io.droyagent.app.freefall.ui.components.StepGlyph
import io.droyagent.app.freefall.ui.theme.FreefallThemeTokens
import io.droyagent.app.freefall.ui.theme.JetBrainsMono
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun HomeScreen(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    val context = LocalContext.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.startListening() else viewModel.reportMicPermissionDenied()
    }

    val (statusLabel, statusColor) = when (state.status) {
        ConnectionStatus.Off -> if (state.agentLabel != BuddyState.IDLE) {
            state.agentLabel.displayWord to when (state.agentLabel) {
                BuddyState.WAITING, BuddyState.PAUSED -> c.hold
                BuddyState.ERROR -> c.cutaway
                BuddyState.DONE -> c.landed
                else -> c.canopy
            }
        } else {
            FreefallLocale.text("本地就绪", "Local Ready") to c.landed
        }
        ConnectionStatus.Connecting -> FreefallLocale.text("连接中", "Connecting") to c.hold
        is ConnectionStatus.Unreachable -> FreefallLocale.text("无法连接", "Not reachable") to c.cutaway
        ConnectionStatus.Connected -> {
            val active = state.menuBarActivity.displayLabel
            if (active == BuddyState.IDLE) FreefallLocale.text("就绪", "Ready") to c.landed else active.displayWord to when (active) {
                BuddyState.WAITING, BuddyState.PAUSED -> c.hold
                BuddyState.ERROR -> c.cutaway
                else -> c.canopy
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DropCompanionMark(state = state.agentLabel, micLevel = state.micLevel, size = 24.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Freefall",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = c.ink,
                    )
                    Spacer(Modifier.weight(1f))
                    StatusDot(color = statusColor, label = statusLabel)
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                            tint = c.ink2,
                        )
                    }
                }
            }

            // Sending disclosure pill + quick connect state
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface,
                    border = BorderStroke(0.75.dp, c.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(if (state.recipients.isEmpty()) c.landed else c.canopy, CircleShape),
                        )
                        Text(
                            text = state.shortSendingTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.ink2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.status is ConnectionStatus.Unreachable) {
                            TextButton(onClick = { viewModel.connectBrain() }) {
                                Text(FreefallLocale.text("重试", "Retry"), color = c.canopy)
                            }
                        } else if (state.status == ConnectionStatus.Off && state.settings.autoConnectBrain) {
                            TextButton(onClick = { viewModel.connectBrain() }) {
                                Text(FreefallLocale.text("连接", "Connect"), color = c.canopy)
                            }
                        }
                    }
                }
            }

            // Companion interactive stage (shows animated Drop glider & Guide ink drawings)
            if (state.settings.showBuddy || state.annotations.isNotEmpty()) {
                item {
                    CompanionStageCard(
                        state = state,
                        onClearInk = { viewModel.clearAnnotations() },
                    )
                }
            }

            // Model offer card (Demo or missing key)
            state.modelOffer?.let { offer ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surfaceSunken,
                        border = BorderStroke(1.dp, c.hold.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = c.holdDeep,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = offer.note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.ink,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (offer.provider != null) viewModel.acceptModelOffer()
                                        else onOpenSettings()
                                    },
                                    modifier = Modifier.testTag("model_offer_button"),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = c.canopy),
                                ) {
                                    Text(offer.title)
                                }
                                if (offer.provider != null) {
                                    TextButton(onClick = onOpenSettings) {
                                        Text(FreefallLocale.text("其他模型", "Other models"), color = c.ink2)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ask field + Push-to-Talk mic button
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surface)
                            .border(1.dp, if (state.listening) c.canopy else c.hairlineStrong, RoundedCornerShape(14.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                if (state.listening) {
                                    viewModel.stopListening()
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) viewModel.startListening()
                                    else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier.testTag("talk_mic_button"),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(if (state.listening) c.canopy else c.canopySoft, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (state.listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                    contentDescription = if (state.listening) {
                                        stringResource(R.string.cd_stop_listening)
                                    } else {
                                        stringResource(R.string.cd_talk_button)
                                    },
                                    tint = if (state.listening) Color.White else c.canopy,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.draft,
                            onValueChange = viewModel::updateDraft,
                            placeholder = {
                                Text(
                                    text = if (state.listening) FreefallLocale.text("聆听中…", "Listening…") else FreefallLocale.text("让 Freefall 帮您做点什么", "Ask Freefall to do something"),
                                    color = c.ink3,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { viewModel.ask(state.draft) }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ask_input_field"),
                        )

                        IconButton(
                            onClick = { viewModel.ask(state.draft) },
                            enabled = state.draft.isNotBlank(),
                            modifier = Modifier.testTag("ask_send_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.cd_send_request),
                                tint = if (state.draft.isNotBlank()) c.canopy else c.ink3,
                            )
                        }
                    }

                    // Instant command quick chips
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item {
                            Text(
                                text = FreefallLocale.text("即时命令：", "Instant:"),
                                style = MaterialTheme.typography.labelMedium,
                                color = c.ink3,
                                modifier = Modifier.padding(end = 2.dp),
                            )
                        }
                        val quickCommands = listOf(
                            "scroll down",
                            "next tab",
                            "zoom in",
                            "search for Jev",
                            "send email",
                        )
                        items(quickCommands) { cmd ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = c.surface,
                                border = BorderStroke(0.75.dp, c.hairlineStrong),
                                modifier = Modifier
                                    .clickable { viewModel.ask(cmd) }
                                    .testTag("instant_chip_${cmd.replace(" ", "_")}"),
                            ) {
                                Text(
                                    text = FreefallLocale.instantCommand(cmd),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = c.ink2,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Live mode toggle + Mode Segments
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.surface,
                    border = BorderStroke(0.75.dp, c.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(if (state.live) c.canopy else c.ink3, CircleShape),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(FreefallLocale.text("实时", "Live"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                                Text(
                                    text = if (state.live) (state.liveDetail ?: FreefallLocale.text("正在聆听和监视", "Listening and watching"))
                                    else FreefallLocale.text("边说边让它监视和执行", "Talk while it watches and acts"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.ink2,
                                )
                            }
                            Switch(
                                checked = state.live,
                                onCheckedChange = viewModel::setLive,
                                modifier = Modifier.testTag("live_mode_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = c.canopy,
                                ),
                            )
                        }

                        HorizontalDivider(color = c.hairline)

                        ModeSegments(
                            mode = state.settings.mode,
                            driveAllowed = state.settings.driveConsent,
                            onSelect = viewModel::setMode,
                        )

                        Text(
                            text = if (BrainLaunch.provider(state.settings.provider).scripted && state.settings.mode != io.droyagent.app.freefall.core.InputMode.GUIDE) {
                                FreefallLocale.text("Demo 模型始终以试运行（或指南）模式运行：只制定计划，不点击任何内容。", "The Demo model always runs as a dry run (or Guide): it plans and clicks nothing.")
                            } else {
                                state.settings.mode.note
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.ink2,
                        )
                    }
                }
            }

            // Confirmation card when Safety Gate holds a risky action
            state.confirmPrompt?.let { prompt ->
                item {
                    ConfirmActionCard(
                        prompt = prompt,
                        requireBiometrics = state.settings.biometricProtectSafetyChecks,
                        onCancel = { viewModel.replyConfirm(false) },
                        onApprove = {
                            if (!state.settings.biometricProtectSafetyChecks) {
                                viewModel.replyConfirm(true)
                            } else {
                                val activity = context.findFragmentActivity()
                                if (activity == null) {
                                    viewModel.reportBiometricError(FreefallLocale.text("无法打开生物识别提示。", "Unable to open biometric prompt."))
                                } else {
                                    BiometricAuthManager.authenticate(
                                        activity = activity,
                                        scope = BiometricScope.SAFETY_ACTIONS,
                                        description = prompt.summary,
                                        onSuccess = { viewModel.replyConfirm(true) },
                                        onError = { err -> viewModel.reportBiometricError(err) },
                                    )
                                }
                            }
                        },
                    )
                }
            }

            // Answer card
            state.answer?.let { text ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surfaceSunken,
                        border = BorderStroke(
                            0.75.dp,
                            if (state.answerIsProblem) c.cutaway.copy(alpha = 0.5f) else c.hairlineStrong,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SectionHeader(
                                text = if (state.answerIsProblem) FreefallLocale.text("发生了什么", "What happened") else FreefallLocale.text("回答", "Answer"),
                                trailing = {
                                    TextButton(onClick = viewModel::clearAnswer) {
                                        Text(FreefallLocale.text("关闭", "Dismiss"), color = c.ink2)
                                    }
                                },
                            )
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = c.ink,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.copyToClipboard(text) },
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(FreefallLocale.text("复制", "Copy"), color = c.ink)
                                }
                                if (state.answerIsProblem) {
                                    OutlinedButton(
                                        onClick = viewModel::copyDiagnosticReport,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Text(FreefallLocale.text("复制报告", "Copy report"), color = c.ink)
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                state.answerNote?.let {
                                    Text(it, style = MaterialTheme.typography.labelMedium, color = c.ink2)
                                }
                            }
                        }
                    }
                }
            }

            // Active Task ("Now")
            state.activeTask?.let { task ->
                item {
                    ActiveTaskCard(task = task, onStop = viewModel::stopActiveTask)
                }
            }

            // Recent Tasks
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        text = FreefallLocale.text("最近", "Recent"),
                        trailing = {
                            TextButton(onClick = onOpenHistory, modifier = Modifier.testTag("see_all_history_button")) {
                                Text(FreefallLocale.text("查看全部", "See all"), color = c.canopy)
                            }
                        },
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = c.surface,
                        border = BorderStroke(0.75.dp, c.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.recentTasks.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 22.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = c.ink3,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = FreefallLocale.text("暂无内容。在上方提出请求或点击即时命令。", "Nothing yet. Ask for something above or tap an instant command."),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.ink2,
                                )
                            }
                        } else {
                            Column {
                                state.recentTasks.forEachIndexed { idx, task ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                viewModel.selectTask(task.id)
                                                onOpenHistory()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        StepGlyph(status = if (task.landed) StepStatus.DONE else StepStatus.FAILED)
                                        Text(
                                            text = task.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = c.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = formatDurationShort(task.durationSec()),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = c.ink3,
                                        )
                                    }
                                    if (idx < state.recentTasks.lastIndex) {
                                        HorizontalDivider(color = c.hairline)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom subtle talk shortcut reminder
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(FreefallLocale.text("提示：", "Tip:"), style = MaterialTheme.typography.labelMedium, color = c.ink3)
                    KeycapBadge(text = FreefallLocale.text("点击麦克风", "Tap Mic"))
                    Text(FreefallLocale.text("或尝试", "or try"), style = MaterialTheme.typography.labelMedium, color = c.ink3)
                    KeycapBadge(text = FreefallLocale.instantCommand("scroll down"))
                }
            }
        }
    }
}

@Composable
private fun CompanionStageCard(
    state: FreefallUiState,
    onClearInk: () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    val targetX by animateFloatAsState(
        targetValue = state.companionNormX,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "companionX",
    )
    val targetY by animateFloatAsState(
        targetValue = state.companionNormY,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "companionY",
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.75.dp, c.hairlineStrong),
        modifier = Modifier
            .fillMaxWidth()
            .height(152.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(c.altitudeTop.copy(alpha = 0.25f), c.altitudeMid2.copy(alpha = 0.18f), c.surface),
                    ),
                ),
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()

            // Minimal miniature screen window wireframe inside stage
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padX = size.width * 0.08f
                val padY = size.height * 0.14f
                val winW = size.width - padX * 2
                val winH = size.height - padY * 1.8f
                drawRoundRect(
                    color = c.surface.copy(alpha = 0.72f),
                    topLeft = Offset(padX, padY),
                    size = Size(winW, winH),
                    cornerRadius = CornerRadius(18f, 18f),
                )
                drawRoundRect(
                    color = c.hairlineStrong,
                    topLeft = Offset(padX, padY),
                    size = Size(winW, winH),
                    cornerRadius = CornerRadius(18f, 18f),
                    style = Stroke(width = 1.5f),
                )
                // Fake search bar & rows inside window wireframe
                drawRoundRect(
                    color = c.surfaceSunken,
                    topLeft = Offset(padX + 18f, padY + 28f),
                    size = Size(winW * 0.52f, 22f),
                    cornerRadius = CornerRadius(8f, 8f),
                )
                drawRoundRect(
                    color = c.hairline,
                    topLeft = Offset(padX + 18f, padY + 64f),
                    size = Size(winW * 0.75f, 10f),
                    cornerRadius = CornerRadius(5f, 5f),
                )
                drawRoundRect(
                    color = c.hairline,
                    topLeft = Offset(padX + 18f, padY + 86f),
                    size = Size(winW * 0.62f, 10f),
                    cornerRadius = CornerRadius(5f, 5f),
                )

                // Draw Guide / Ink annotations
                state.annotations.forEach { ann: OverlayAnnotation ->
                    when (ann.shape) {
                        "circle" -> drawCircle(
                            color = c.canopy,
                            radius = (ann.normW * size.width * 0.45f).coerceIn(18f, 48f),
                            center = Offset(ann.normX * size.width, ann.normY * size.height),
                            style = Stroke(width = 3.5f),
                        )
                        "highlight" -> drawRoundRect(
                            color = c.hold.copy(alpha = 0.25f),
                            topLeft = Offset(ann.normX * size.width, ann.normY * size.height),
                            size = Size(ann.normW * size.width, ann.normH * size.height),
                            cornerRadius = CornerRadius(10f, 10f),
                        )
                        "arrow" -> {
                            val p1 = Offset(ann.normX * size.width, ann.normY * size.height)
                            val p2 = Offset(ann.normX2 * size.width, ann.normY2 * size.height)
                            drawLine(color = c.canopy, start = p1, end = p2, strokeWidth = 3.5f)
                            val angle = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
                            val head = 14.0
                            val arrowPath = Path().apply {
                                moveTo(p2.x, p2.y)
                                lineTo(
                                    (p2.x - head * cos(angle - 0.5)).toFloat(),
                                    (p2.y - head * sin(angle - 0.5)).toFloat(),
                                )
                                moveTo(p2.x, p2.y)
                                lineTo(
                                    (p2.x - head * cos(angle + 0.5)).toFloat(),
                                    (p2.y - head * sin(angle + 0.5)).toFloat(),
                                )
                            }
                            drawPath(arrowPath, color = c.canopy, style = Stroke(width = 3.5f))
                        }
                    }
                }
            }

            // State badge top-left
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = c.surface.copy(alpha = 0.9f),
                    border = BorderStroke(0.5.dp, c.hairlineStrong),
                ) {
                    Text(
                        text = if (state.agentLabel == BuddyState.IDLE) FreefallLocale.text("助手舞台", "Companion stage") else state.agentLabel.displayWord,
                        style = MaterialTheme.typography.labelMedium,
                        color = c.ink,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Clear ink button if drawings exist
            AnimatedVisibility(
                visible = state.annotations.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            ) {
                IconButton(onClick = onClearInk) {
                    Surface(shape = CircleShape, color = c.surface.copy(alpha = 0.9f)) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = FreefallLocale.text("清除绘制", "Clear drawings"),
                            tint = c.ink2,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(16.dp),
                        )
                    }
                }
            }

            // Gliding companion Drop
            DropCompanionMark(
                state = state.agentLabel,
                micLevel = state.micLevel,
                size = 32.dp,
                modifier = Modifier.offset {
                    IntOffset(
                        x = ((wPx * targetX) - 16.dp.toPx()).roundToInt(),
                        y = ((hPx * targetY) - 16.dp.toPx()).roundToInt(),
                    )
                },
            )
        }
    }
}

@Composable
private fun ActiveTaskCard(
    task: TaskRecord,
    onStop: () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(text = FreefallLocale.text("现在", "Now"))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface,
            border = BorderStroke(1.dp, c.canopy.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatElapsedClock(task.durationSec()),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = c.ink2,
                    )
                    OutlinedButton(
                        onClick = onStop,
                        modifier = Modifier.testTag("stop_task_button"),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(0.75.dp, c.cutaway.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(c.cutaway, RoundedCornerShape(1.5.dp)),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(FreefallLocale.text("停止", "Stop"), color = c.ink, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    task.steps.forEach { step -> ActiveStepRow(step) }
                }
            }
        }
    }
}

@Composable
private fun ActiveStepRow(step: Step) {
    val c = FreefallThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StepGlyph(status = step.status)
        Text(
            text = step.text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (step.status == StepStatus.ACTIVE || step.status == StepStatus.WAITING) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Normal
                },
            ),
            color = if (step.status == StepStatus.TODO) c.ink3 else c.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (step.totalMs > 0.0) {
            Text(
                text = String.format(FreefallLocale.text("%.1f 秒", "%.1f s"), step.totalMs / 1000.0),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = c.ink3,
            )
        }
    }
}
