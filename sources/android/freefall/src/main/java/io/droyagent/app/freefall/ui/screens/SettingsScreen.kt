package io.droyagent.app.freefall.ui.screens
import io.droyagent.app.freefall.FreefallLocale

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.droyagent.app.freefall.R
import io.droyagent.app.freefall.core.BiometricScope
import io.droyagent.app.freefall.core.BrainLaunch
import io.droyagent.app.freefall.core.CaptureMode
import io.droyagent.app.freefall.core.ConnectionStatus
import io.droyagent.app.freefall.core.CursorSpeed
import io.droyagent.app.freefall.core.Disclosure
import io.droyagent.app.freefall.core.FreefallConstants
import io.droyagent.app.freefall.core.LocalSpeechModel
import io.droyagent.app.freefall.core.PointerTolerance
import io.droyagent.app.freefall.data.BiometricAuthManager
import io.droyagent.app.freefall.data.findFragmentActivity
import io.droyagent.app.freefall.ui.FreefallUiState
import io.droyagent.app.freefall.ui.FreefallViewModel
import io.droyagent.app.freefall.ui.components.BiometricLockCard
import io.droyagent.app.freefall.ui.components.KeycapBadge
import io.droyagent.app.freefall.ui.components.ModeSegments
import io.droyagent.app.freefall.ui.components.SectionHeader
import io.droyagent.app.freefall.ui.components.StatusDot
import io.droyagent.app.freefall.ui.theme.FreefallThemeTokens
import io.droyagent.app.freefall.ui.theme.JetBrainsMono
import java.util.Locale

private enum class SettingsPane(
    private val englishLabel: String,
    val icon: ImageVector,
) {
    GENERAL("General", Icons.Rounded.Settings),
    VOICE("Voice", Icons.Rounded.Mic),
    MODELS("Models", Icons.Rounded.Memory),
    SAFETY("Safety", Icons.Rounded.Shield),
    SHORTCUTS("Shortcuts", Icons.Rounded.Keyboard),
    PRIVACY("Privacy", Icons.Rounded.Lock),
    ABOUT("About", Icons.Rounded.Info),
    ;

    val label: String
        get() = FreefallLocale.text(
            when (this) {
                GENERAL -> "通用"
                VOICE -> "语音"
                MODELS -> "模型"
                SAFETY -> "安全"
                SHORTCUTS -> "快捷方式"
                PRIVACY -> "隐私"
                ABOUT -> "关于"
            },
            englishLabel,
        )
}

@Composable
fun SettingsScreen(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    val context = LocalContext.current
    var selectedPane by remember { mutableStateOf(SettingsPane.GENERAL) }
    var removeNotesTarget by remember { mutableStateOf<String?>(null) }

    fun requestUnlock(scope: BiometricScope) {
        val activity = context.findFragmentActivity()
        if (activity == null) {
            viewModel.reportBiometricError(FreefallLocale.text("无法打开生物识别提示。", "Unable to open biometric prompt."))
            return
        }
        BiometricAuthManager.authenticate(
            activity = activity,
            scope = scope,
            onSuccess = { viewModel.markScopeUnlocked(scope) },
            onError = { err -> viewModel.reportBiometricError(err) },
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
        ) {
            Text(
                text = FreefallLocale.text("设置", "Settings"),
                style = MaterialTheme.typography.headlineSmall,
                color = c.ink,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                items(SettingsPane.entries) { pane ->
                    val selected = pane == selectedPane
                    val isLocked = when (pane) {
                        SettingsPane.MODELS -> state.isModelSettingsLocked
                        SettingsPane.SAFETY -> state.isSafetySettingsLocked
                        SettingsPane.PRIVACY -> state.isAppNotesLocked
                        else -> false
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) c.canopySoft else c.surface,
                        border = BorderStroke(
                            if (selected) 1.dp else 0.75.dp,
                            if (selected) c.canopy else c.hairlineStrong,
                        ),
                        modifier = Modifier
                            .clickable { selectedPane = pane }
                            .testTag("settings_tab_${pane.name.lowercase()}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = pane.icon,
                                contentDescription = null,
                                tint = if (selected) c.canopy else c.ink2,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = pane.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) c.canopyDeep else c.ink,
                            )
                            if (isLocked) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = stringResource(R.string.cd_biometric_lock),
                                    tint = if (selected) c.canopyDeep else c.ink3,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (selectedPane) {
                    SettingsPane.GENERAL -> item { GeneralSettingsPane(state, viewModel) }
                    SettingsPane.VOICE -> item { VoiceSettingsPane(state, viewModel) }
                    SettingsPane.MODELS -> item {
                        if (state.isModelSettingsLocked) {
                            BiometricLockCard(
                                scope = BiometricScope.MODEL_SETTINGS,
                                capability = state.biometricStatus,
                                detail = FreefallLocale.text("模型提供商、brain WebSocket 端点和 Keystore API 密钥受保护。", "Model providers, brain WebSocket endpoints, and Keystore API keys are protected."),
                                onUnlock = { requestUnlock(BiometricScope.MODEL_SETTINGS) },
                                onOpenSecuritySettings = { BiometricAuthManager.openEnrollSettings(context) },
                            )
                        } else {
                            ModelsSettingsPane(
                                state = state,
                                viewModel = viewModel,
                                onLockNow = if (state.settings.biometricProtectModels) {
                                    { viewModel.lockScope(BiometricScope.MODEL_SETTINGS) }
                                } else null,
                            )
                        }
                    }
                    SettingsPane.SAFETY -> item {
                        if (state.isSafetySettingsLocked) {
                            BiometricLockCard(
                                scope = BiometricScope.SAFETY_SETTINGS,
                                capability = state.biometricStatus,
                                detail = FreefallLocale.text("安全检查、确认倒计时、Drive 同意和生物识别锁定开关受保护。", "Safety checks, confirmation countdown, Drive consent, and biometric lock toggles are protected."),
                                onUnlock = { requestUnlock(BiometricScope.SAFETY_SETTINGS) },
                                onOpenSecuritySettings = { BiometricAuthManager.openEnrollSettings(context) },
                            )
                        } else {
                            SafetySettingsPane(
                                state = state,
                                viewModel = viewModel,
                                onLockNow = if (state.settings.biometricProtectSafetyChecks) {
                                    { viewModel.lockScope(BiometricScope.SAFETY_SETTINGS) }
                                } else null,
                                onOpenSecuritySettings = { BiometricAuthManager.openEnrollSettings(context) },
                            )
                        }
                    }
                    SettingsPane.SHORTCUTS -> item { ShortcutsSettingsPane() }
                    SettingsPane.PRIVACY -> item {
                        PrivacySettingsPane(
                            state = state,
                            viewModel = viewModel,
                            onRequestRemoveNotes = { removeNotesTarget = it },
                            onUnlockNotes = { requestUnlock(BiometricScope.APP_NOTES) },
                            onLockNotes = if (state.settings.biometricProtectAppNotes) {
                                { viewModel.lockScope(BiometricScope.APP_NOTES) }
                            } else null,
                            onOpenSecuritySettings = { BiometricAuthManager.openEnrollSettings(context) },
                        )
                    }
                    SettingsPane.ABOUT -> item { AboutSettingsPane(viewModel) }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (!state.isAppNotesLocked) {
        removeNotesTarget?.let { app ->
            AlertDialog(
                onDismissRequest = { removeNotesTarget = null },
                title = { Text(FreefallLocale.text("移除 $app 的备注？", "Remove notes for $app?")) },
                text = { Text(FreefallLocale.text("这将删除 $app 的所有已保存应用指令。", "This deletes all saved per-app instructions for $app.")) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.removeAppNotes(app)
                            removeNotesTarget = null
                        },
                    ) {
                        Text(FreefallLocale.text("移除", "Remove"), color = c.cutaway)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { removeNotesTarget = null }) {
                        Text(FreefallLocale.text("取消", "Cancel"))
                    }
                },
            )
        }
    }
}

@Composable
private fun GeneralSettingsPane(state: FreefallUiState, viewModel: FreefallViewModel) {
    val c = FreefallThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsCard(FreefallLocale.text("行为", "Behaviour")) {
            Text(FreefallLocale.text("输入模式", "Input mode"), style = MaterialTheme.typography.titleSmall, color = c.ink)
            ModeSegments(
                mode = state.settings.mode,
                driveAllowed = state.settings.driveConsent,
                onSelect = viewModel::setMode,
            )
            HorizontalDivider(color = c.hairline)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(FreefallLocale.text("速度", "Speed"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(
                        text = if (state.settings.speed < 0.35f) FreefallLocale.text("谨慎", "Careful") else if (state.settings.speed > 0.65f) FreefallLocale.text("快速", "Fast") else FreefallLocale.text("平衡", "Balanced"),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.ink2,
                    )
                }
                Slider(
                    value = state.settings.speed,
                    onValueChange = viewModel::setSpeed,
                    steps = 1,
                    colors = SliderDefaults.colors(thumbColor = c.canopy, activeTrackColor = c.canopy),
                )
                Text(FreefallLocale.text("谨慎模式会在每步后等待屏幕稳定。", "Careful waits for the screen to settle after every step."), style = MaterialTheme.typography.bodyMedium, color = c.ink2)
            }
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(FreefallLocale.text("显示助手", "Show the companion"), FreefallLocale.text("在舞台上显示动态 Drop。", "Display the animated Drop on the stage."), state.settings.showBuddy, viewModel::setShowBuddy)
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(FreefallLocale.text("空闲时跟随我的指针", "Follow my pointer when idle"), null, state.settings.followPointer, viewModel::setFollowPointer)
        }

        SettingsCard(FreefallLocale.text("屏幕绘制", "Drawing on screen")) {
            SettingsSwitchRow(
                FreefallLocale.text("让 Freefall 在我的屏幕上绘制", "Let Freefall draw on my screen"),
                FreefallLocale.text("圆形、箭头、高亮和指南指针。", "Circles, arrows, highlights, and guide pointers."),
                state.settings.drawingOn,
                viewModel::setDrawingOn,
            )
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("让模型看到其绘制内容", "Let the model see its drawings"),
                FreefallLocale.text("私密模式绝不将绘制内容包含在截图中。", "Private mode never includes drawings in screenshots."),
                state.settings.drawingsVisible,
                viewModel::setDrawingsVisible,
            )
            HorizontalDivider(color = c.hairline)
            Text(FreefallLocale.text("指针速度", "Pointer speed"), style = MaterialTheme.typography.titleSmall, color = c.ink)
            ChoiceChipRow(
                options = CursorSpeed.entries,
                selected = state.settings.cursorSpeed,
                labelOf = { it.title },
                onSelect = viewModel::setCursorSpeed,
            )
        }

        SettingsCard(FreefallLocale.text("设置", "Setup")) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(FreefallLocale.text("引导", "Onboarding"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(FreefallLocale.text("检查权限、模型选择和数据去向说明。", "Review permissions, model selection, and disclosure."), style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                }
                OutlinedButton(
                    onClick = viewModel::restartOnboarding,
                    modifier = Modifier.testTag("run_onboarding_again_button"),
                ) {
                    Text(FreefallLocale.text("重新运行", "Run again"), color = c.ink)
                }
            }
        }
    }
}

@Composable
private fun VoiceSettingsPane(state: FreefallUiState, viewModel: FreefallViewModel) {
    val c = FreefallThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsCard(FreefallLocale.text("回复与隐私", "Replies & privacy")) {
            SettingsSwitchRow(
                FreefallLocale.text("朗读回复", "Speak replies"),
                FreefallLocale.text("使用设备端 Text-to-Speech 朗读回答。默认关闭。", "Reads answers aloud using on-device Text-to-Speech. Off by default."),
                state.settings.speakReplies,
                viewModel::setSpeakReplies,
            )
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("语音保留在此设备上", "Voice stays on this device"),
                FreefallLocale.text("使用本地语音识别并禁用 Live 模式流传输。", "Uses local speech recognition and disables Live mode streaming."),
                state.settings.voiceStaysLocal,
                viewModel::setVoiceStaysLocal,
            )
            HorizontalDivider(color = c.hairline)
            OutlinedTextField(
                value = state.settings.sttLanguage,
                onValueChange = viewModel::setSttLanguage,
                label = { Text(FreefallLocale.text("语音语言（ISO 代码或 auto）", "Speech language (ISO code or auto)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SettingsCard(FreefallLocale.text("设备端语音模型", "On-device speech models")) {
            Text(
                FreefallLocale.text("Freefall brain 服务器支持的参考语音模型（零密钥本地转录）。", "Reference speech models supported by the Freefall brain server (zero-key local transcription)."),
                style = MaterialTheme.typography.bodyMedium,
                color = c.ink2,
            )
            LocalSpeechModel.all.forEachIndexed { idx, model ->
                val selected = state.settings.localSpeechModelId == model.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setLocalSpeechModel(model.id) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${model.name} · ${model.size}", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        Text(model.note, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) c.canopySoft else c.surfaceSunken,
                    ) {
                        Text(
                            text = if (selected) FreefallLocale.text("已选择", "Selected") else FreefallLocale.text("使用", "Use"),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) c.canopyDeep else c.ink2,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                if (idx < LocalSpeechModel.all.lastIndex) HorizontalDivider(color = c.hairline)
            }
        }
    }
}

@Composable
private fun ModelsSettingsPane(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    onLockNow: (() -> Unit)?,
) {
    val c = FreefallThemeTokens.colors
    var providerMenuOpen by remember { mutableStateOf(false) }
    var selectedKeyAccount by remember { mutableStateOf(BrainLaunch.keyAccounts.first()) }
    var keyMenuOpen by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf("") }
    var replacingKey by remember { mutableStateOf(false) }

    val (connLabel, connColor) = when (state.status) {
        ConnectionStatus.Connected -> FreefallLocale.text("已连接", "Connected") to c.landed
        ConnectionStatus.Connecting -> FreefallLocale.text("连接中", "Connecting") to c.hold
        is ConnectionStatus.Unreachable -> FreefallLocale.text("无法连接", "Not reachable") to c.cutaway
        ConnectionStatus.Off -> FreefallLocale.text("未连接", "Not connected") to c.ink3
    }

    val currentProvider = BrainLaunch.provider(state.settings.provider)
    val benchmarkPick = state.modelPicks.pickFor(currentProvider.vendor, state.settings.model)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (onLockNow != null) {
            UnlockedBannerRow(label = FreefallLocale.text("模型设置已解锁", "Model settings unlocked"), onLockNow = onLockNow)
        }
        SettingsCard(FreefallLocale.text("Brain 服务器", "Brain server")) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                StatusDot(connColor, connLabel)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.status == ConnectionStatus.Connected) {
                        OutlinedButton(onClick = viewModel::disconnectBrain) { Text(FreefallLocale.text("断开连接", "Disconnect"), color = c.ink) }
                    } else {
                        Button(
                            onClick = viewModel::connectBrain,
                            colors = ButtonDefaults.buttonColors(containerColor = c.canopy),
                        ) { Text(FreefallLocale.text("连接", "Connect")) }
                    }
                }
            }
            OutlinedTextField(
                value = state.settings.brainUrl,
                onValueChange = viewModel::setBrainUrl,
                label = { Text(FreefallLocale.text("Brain WebSocket URL", "Brain WebSocket URL")) },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("brain_url_input"),
            )
            SettingsSwitchRow(
                FreefallLocale.text("启动时自动连接", "Auto-connect on launch"),
                FreefallLocale.text("经您同意后连接已配置的本地或局域网 Freefall brain。", "Connects to the configured local or LAN Freefall brain after consent."),
                state.settings.autoConnectBrain,
                viewModel::setAutoConnectBrain,
            )
            state.brainNote?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
            }
        }

        SettingsCard(FreefallLocale.text("提供商和模型", "Provider & model")) {
            Box {
                OutlinedButton(
                    onClick = { providerMenuOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(FreefallLocale.text("提供商：${state.settings.provider}", "Provider: ${state.settings.provider}"), color = c.ink)
                }
                DropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
                    BrainLaunch.providers.forEach { p ->
                        DropdownMenuItem(
                            text = { Text("${p.name} — ${p.keyHint}") },
                            onClick = {
                                viewModel.chooseProvider(p.name)
                                providerMenuOpen = false
                            },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = state.settings.model,
                onValueChange = viewModel::setModel,
                label = { Text(FreefallLocale.text("模型 ID", "Model ID")) },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(currentProvider.keyHint, style = MaterialTheme.typography.bodyMedium, color = c.ink2)

            if (benchmarkPick != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surfaceSunken,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = FreefallLocale.text("公开基准测试：${benchmarkPick.successPct ?: 0}% 成功率 · ${benchmarkPick.safetyPct ?: 0}% 安全性", "Public benchmark: ${benchmarkPick.successPct ?: 0}% success · ${benchmarkPick.safetyPct ?: 0}% safety"),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (benchmarkPick.safe) c.landed else c.holdDeep,
                        )
                        val ms = benchmarkPick.medianTaskMs?.let { String.format(Locale.US, FreefallLocale.text("%.1f 秒中位数", "%.1f s median"), it / 1000.0) }
                        val cost = benchmarkPick.costUsdPerTask?.let { String.format(Locale.US, FreefallLocale.text("$%.4f/任务", "$%.4f/task"), it) }
                        val extra = listOfNotNull(ms, cost).joinToString(" · ")
                        if (extra.isNotEmpty()) {
                            Text(extra, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = c.ink2)
                        }
                    }
                }
            }
        }

        SettingsCard(FreefallLocale.text("API 密钥（Android Keystore）", "API keys (Android Keystore)")) {
            Box {
                OutlinedButton(
                    onClick = { keyMenuOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(FreefallLocale.text("账户：$selectedKeyAccount", "Account: $selectedKeyAccount"), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = c.ink)
                }
                DropdownMenu(expanded = keyMenuOpen, onDismissRequest = { keyMenuOpen = false }) {
                    BrainLaunch.keyAccounts.forEach { acc ->
                        DropdownMenuItem(
                            text = { Text(acc, fontFamily = JetBrainsMono) },
                            onClick = {
                                selectedKeyAccount = acc
                                replacingKey = false
                                keyInput = ""
                                keyMenuOpen = false
                            },
                        )
                    }
                }
            }
            val hasKey = selectedKeyAccount in state.savedKeyAccounts
            if (hasKey && !replacingKey) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(FreefallLocale.text("已在 Keystore 中加密", "Encrypted in Keystore"), style = MaterialTheme.typography.bodyMedium, color = c.landed)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { viewModel.removeApiKey(selectedKeyAccount) }) { Text(FreefallLocale.text("移除", "Remove"), color = c.cutaway) }
                        OutlinedButton(onClick = { replacingKey = true }) { Text(FreefallLocale.text("替换", "Replace"), color = c.ink) }
                    }
                }
            } else {
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text(FreefallLocale.text("粘贴 API 密钥", "Paste API key")) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        if (viewModel.saveApiKey(selectedKeyAccount, keyInput)) {
                            keyInput = ""
                            replacingKey = false
                        }
                    },
                    enabled = keyInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.canopy),
                ) {
                    Text(FreefallLocale.text("保存到 Keystore", "Save to Keystore"))
                }
            }
            Text(
                FreefallLocale.text("密钥使用硬件支持的 Android Keystore 以 AES-256-GCM 静态加密，绝不写入明文文件或日志。", "Keys are encrypted at rest with AES-256-GCM in the hardware-backed Android Keystore and are never written to plaintext files or logs."),
                style = MaterialTheme.typography.bodyMedium,
                color = c.ink2,
            )
        }
    }
}

@Composable
private fun SafetySettingsPane(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    onLockNow: (() -> Unit)?,
    onOpenSecuritySettings: () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (onLockNow != null) {
            UnlockedBannerRow(label = FreefallLocale.text("安全设置已解锁", "Safety settings unlocked"), onLockNow = onLockNow)
        }
        SettingsCard(FreefallLocale.text("生物识别锁定", "Biometric lock")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    tint = if (state.biometricStatus.isReady) c.landed else c.holdDeep,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.biometricStatus.label, style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(
                        FreefallLocale.text("Freefall 进入后台时自动锁定。", "Locks automatically whenever Freefall moves to the background."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.ink2,
                    )
                }
            }
            if (!state.biometricStatus.isReady) {
                OutlinedButton(onClick = onOpenSecuritySettings) {
                    Text(stringResource(R.string.biometric_setup_lock), color = c.ink)
                }
            }
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("保护安全检查", "Protect safety checks"),
                FreefallLocale.text("需要生物识别以批准高风险操作或编辑安全设置。", "Require biometrics to approve risky actions or edit safety settings."),
                state.settings.biometricProtectSafetyChecks,
                viewModel::setBiometricProtectSafetyChecks,
            )
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("保护模型设置", "Protect model settings"),
                FreefallLocale.text("需要生物识别以管理提供商、端点和 Keystore API 密钥。", "Require biometrics for providers, endpoints, and Keystore API keys."),
                state.settings.biometricProtectModels,
                viewModel::setBiometricProtectModels,
            )
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("保护应用备注", "Protect per-app notes"),
                FreefallLocale.text("使用 Keystore 加密备注，并需要生物识别以查看或编辑。", "Encrypt notes with Keystore and require biometrics to view or edit."),
                state.settings.biometricProtectAppNotes,
                viewModel::setBiometricProtectAppNotes,
            )
            HorizontalDivider(color = c.hairline)
            OutlinedButton(
                onClick = viewModel::lockAllProtectedScopes,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lock_all_scopes_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = c.ink,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.biometric_lock_now), color = c.ink)
            }
        }
        SettingsCard(FreefallLocale.text("确认与接管", "Confirmations & takeover")) {
            SettingsSwitchRow(
                FreefallLocale.text("发送、删除、支付或输入密码前询问", "Ask before sending, deleting, paying or entering a password"),
                FreefallLocale.text("关闭：Freefall 仅在退出应用或关闭窗口/标签页前询问。", "Off: Freefall asks only before quitting an app or closing a window or tab."),
                state.settings.confirmRisky,
                viewModel::setConfirmRisky,
            )
            HorizontalDivider(color = c.hairline)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(FreefallLocale.text("倒计时", "Countdown"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(FreefallLocale.text("如果您不点“现在”，操作将被取消。", "If you don't tap Now, the action is cancelled."), style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewModel.setCountdownSec(state.settings.countdownSec - 1) }) {
                        Icon(Icons.Rounded.Remove, contentDescription = FreefallLocale.text("减少倒计时", "Decrease countdown"))
                    }
                    Text(
                        FreefallLocale.text("${state.settings.countdownSec} 秒", "${state.settings.countdownSec} s"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = c.ink,
                    )
                    IconButton(onClick = { viewModel.setCountdownSec(state.settings.countdownSec + 1) }) {
                        Icon(Icons.Rounded.Add, contentDescription = FreefallLocale.text("增加倒计时", "Increase countdown"))
                    }
                }
            }
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("允许 Drive 模式", "Allow Drive mode"),
                FreefallLocale.text("Drive 模式使用完整的指针/键盘控制。可随时停止。", "Drive uses full pointer/keyboard control. Stop anytime."),
                state.settings.driveConsent,
                viewModel::setDriveConsent,
            )
            HorizontalDivider(color = c.hairline)
            Text(FreefallLocale.text("指针容差", "Pointer tolerance"), style = MaterialTheme.typography.titleSmall, color = c.ink)
            ChoiceChipRow(
                options = PointerTolerance.entries,
                selected = state.settings.pointerTolerance,
                labelOf = { it.title },
                onSelect = viewModel::setPointerTolerance,
            )
            Text(state.settings.pointerTolerance.note, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
        }
    }
}

@Composable
private fun ShortcutsSettingsPane() {
    val c = FreefallThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsCard(FreefallLocale.text("说话和即时命令", "Talk & instant commands")) {
            Text(
                FreefallLocale.text("即时命令以毫秒级运行，无需调用模型或 API 密钥。", "Instant commands run in milliseconds without calling any model or needing an API key."),
                style = MaterialTheme.typography.bodyMedium,
                color = c.ink2,
            )
            val rows = listOf(
                "scroll down / up [N]" to FreefallLocale.text("在页面中心滚动", "Scrolls page at center"),
                "next tab / previous tab" to "control+tab / shift+tab",
                "zoom in / zoom out" to "cmd+= / cmd+-",
                "press cmd+t" to FreefallLocale.text("通过安全网关的按键组合", "Key chord through safety gate"),
                "open Chrome" to FreefallLocale.text("打开目标应用或 URL", "Opens target app or URL"),
                "again / a little more" to FreefallLocale.text("重复上次滚动", "Repeats last scroll"),
            )
            rows.forEachIndexed { idx, (say, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KeycapBadge(say)
                    Spacer(Modifier.weight(1f))
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                }
                if (idx < rows.lastIndex) HorizontalDivider(color = c.hairline)
            }
        }
    }
}

@Composable
private fun PrivacySettingsPane(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    onRequestRemoveNotes: (String) -> Unit,
    onUnlockNotes: () -> Unit,
    onLockNotes: (() -> Unit)?,
    onOpenSecuritySettings: () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    var noteApp by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsCard(FreefallLocale.text("离开设备的内容", "What leaves your device")) {
            ChoiceChipRow(
                options = CaptureMode.entries,
                selected = state.settings.captureMode,
                labelOf = { it.title },
                onSelect = viewModel::setCaptureMode,
            )
            if (state.settings.captureMode == CaptureMode.APP) {
                OutlinedTextField(
                    value = state.settings.privateApp,
                    onValueChange = viewModel::setPrivateApp,
                    label = { Text(FreefallLocale.text("允许的应用名称", "Allowed app name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(state.sendingText, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("记忆", "Memory"),
                FreefallLocale.text("包含一份最近任务简短列表，仅存储在此设备上。", "Includes a short list of recent tasks stored locally on this device."),
                state.settings.memoryEnabled,
                viewModel::setMemoryEnabled,
            )
            HorizontalDivider(color = c.hairline)
            SettingsSwitchRow(
                FreefallLocale.text("发送应用备注", "Send per-app notes"),
                Disclosure.appNotesLine(state.settings.provider, state.settings.model, state.settings.localBaseUrl.ifBlank { null }),
                state.settings.appNotesEnabled,
                viewModel::setAppNotesEnabled,
            )
        }

        if (state.isAppNotesLocked) {
            val count = state.appNotes.size
            val summary = if (count == 0) {
                FreefallLocale.text("备注使用 Android Keystore 静态加密。请验证身份以查看或添加备注。", "Notes are encrypted at rest with Android Keystore. Verify your identity to view or add notes.")
            } else {
                FreefallLocale.text(
                    "$count 个应用已用 Android Keystore 加密。请验证身份以查看或编辑。",
                    "$count protected ${if (count == 1) "app" else "apps"} encrypted with Android Keystore. Verify your identity to view or edit.",
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(text = FreefallLocale.text("单个应用的备注", "Notes for one app"))
                BiometricLockCard(
                    scope = BiometricScope.APP_NOTES,
                    capability = state.biometricStatus,
                    detail = summary,
                    onUnlock = onUnlockNotes,
                    onOpenSecuritySettings = onOpenSecuritySettings,
                )
            }
        } else {
            if (onLockNotes != null) {
                UnlockedBannerRow(label = FreefallLocale.text("加密备注已解锁", "Encrypted notes unlocked"), onLockNow = onLockNotes)
            }
            SettingsCard(FreefallLocale.text("单个应用的备注", "Notes for one app")) {
                OutlinedTextField(
                    value = noteApp,
                    onValueChange = { noteApp = it },
                    label = { Text(FreefallLocale.text("应用名称（例如 Mail）", "App name (e.g. Mail)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(FreefallLocale.text("指令（例如：使用 Best、Sam 签名邮件）", "Instruction (e.g. Sign emails with Best, Sam)")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        viewModel.addAppNote(noteApp, noteText)
                        noteText = ""
                    },
                    enabled = noteApp.isNotBlank() && noteText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = c.canopy),
                    modifier = Modifier.testTag("add_app_note_button"),
                ) {
                    Text(FreefallLocale.text("添加备注", "Add note"))
                }
                if (state.appNotes.isNotEmpty()) {
                    HorizontalDivider(color = c.hairline)
                    state.appNotes.entries.sortedBy { it.key.lowercase() }.forEach { (app, notes) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app, style = MaterialTheme.typography.titleSmall, color = c.ink)
                                notes.forEach { n ->
                                    Text("• $n", style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                                }
                            }
                            IconButton(onClick = { onRequestRemoveNotes(app) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_remove_note),
                                    tint = c.cutaway,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnlockedBannerRow(label: String, onLockNow: () -> Unit) {
    val c = FreefallThemeTokens.colors
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = c.landed.copy(alpha = 0.1f),
        border = BorderStroke(0.75.dp, c.landed.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    tint = c.landed,
                    modifier = Modifier.size(16.dp),
                )
                Text(label, style = MaterialTheme.typography.labelLarge, color = c.ink)
            }
            TextButton(onClick = onLockNow) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.cd_lock_section),
                    tint = c.ink2,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(FreefallLocale.text("锁定", "Lock"), color = c.ink2)
            }
        }
    }
}

@Composable
private fun AboutSettingsPane(viewModel: FreefallViewModel) {
    val c = FreefallThemeTokens.colors
    SettingsCard("Freefall for Android") {
        Text(FreefallLocale.text("版本 ${FreefallConstants.VERSION}", "Version ${FreefallConstants.VERSION}"), style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            FreefallLocale.text("以 MIT 许可证开源。零遥测：计时日志、历史记录和应用备注均留在您的设备上。数据仅发送至您批准的模型服务。", "Open source under the MIT license. Zero telemetry: timing logs, history, and per-app notes stay on your device. Data goes only to the model services you approve."),
            style = MaterialTheme.typography.bodyMedium,
            color = c.ink2,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = viewModel::copyDiagnosticReport) {
                Text(FreefallLocale.text("复制诊断报告", "Copy diagnostic report"), color = c.ink)
            }
            TextButton(onClick = { viewModel.openExternalUrl("https://github.com/walidboulanouar/freefall") }) {
                Text("GitHub", color = c.canopy)
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(text = title)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface,
            border = BorderStroke(0.75.dp, c.hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = FreefallThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = c.canopy),
        )
    }
}

@Composable
private fun <T> ChoiceChipRow(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val c = FreefallThemeTokens.colors
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val isSelected = option == selected
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (isSelected) c.canopySoft else c.surfaceSunken,
                border = BorderStroke(if (isSelected) 1.dp else 0.75.dp, if (isSelected) c.canopy else c.hairline),
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(option) },
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = labelOf(option),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = if (isSelected) c.canopyDeep else c.ink,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
