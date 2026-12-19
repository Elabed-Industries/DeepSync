package io.droyagent.app.freefall.ui.screens
import io.droyagent.app.freefall.FreefallLocale

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.droyagent.app.freefall.R
import io.droyagent.app.freefall.core.BrainLaunch
import io.droyagent.app.freefall.core.BuddyState
import io.droyagent.app.freefall.core.Disclosure
import io.droyagent.app.freefall.core.FreefallConstants
import io.droyagent.app.freefall.core.ModelChoice
import io.droyagent.app.freefall.core.OnboardingStep
import io.droyagent.app.freefall.ui.FreefallUiState
import io.droyagent.app.freefall.ui.FreefallViewModel
import io.droyagent.app.freefall.ui.components.DropCompanionMark
import io.droyagent.app.freefall.ui.theme.FreefallThemeTokens
import io.droyagent.app.freefall.ui.theme.JetBrainsMono

@Composable
fun OnboardingScreen(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    val context = LocalContext.current
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> micGranted = granted }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(c.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
        ) {
            // Top progress pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DropCompanionMark(state = BuddyState.IDLE, size = 22.dp)
                Text("Freefall", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Spacer(Modifier.weight(1f))
                val activeTab = state.onboardingStep.stepNumber ?: 4
                listOf(1 to FreefallLocale.text("助手", "Agent"), 2 to FreefallLocale.text("权限", "Perms"), 3 to FreefallLocale.text("语音", "Voice")).forEach { (num, label) ->
                    val done = activeTab > num
                    val current = activeTab == num
                    Surface(
                        shape = CircleShape,
                        color = when {
                            current -> c.canopy
                            done -> c.canopySoft
                            else -> c.surfaceSunken
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (done) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = c.canopy, modifier = Modifier.size(12.dp))
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (current) Color.White else if (done) c.canopyDeep else c.ink2,
                            )
                        }
                    }
                }
            }

            // Hero artwork for Share / Permissions / Practice
            when (state.onboardingStep) {
                OnboardingStep.SHARE -> Image(
                    painter = painterResource(id = R.drawable.img_onboarding_shield),
                    contentDescription = stringResource(R.string.cd_onboarding_shield),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp),
                )
                OnboardingStep.PERMISSIONS, OnboardingStep.PRACTICE -> Image(
                    painter = painterResource(id = R.drawable.img_onboarding_altitude),
                    contentDescription = stringResource(R.string.cd_onboarding_altitude),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp),
                )
                else -> {}
            }

            // Step body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = state.onboardingStep.positionLabel.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.canopy,
                )

                when (state.onboardingStep) {
                    OnboardingStep.AGENT -> {
                        Text(FreefallLocale.text("选择您的助手", "Pick your agent"), style = MaterialTheme.typography.displaySmall, color = c.ink)
                        Text(
                            FreefallLocale.text("Freefall 可与任何模型或本地 brain 服务器配合使用。从 Demo 开始，零配置安全试即时命令。", "Freefall works with any model or a local brain server. Start with Demo to try instant commands safely with zero setup."),
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.ink2,
                        )
                        // "See it work first" dry-run button
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = c.canopySoft,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    onClick = viewModel::runFirstLook,
                                    enabled = !state.firstLookRunning,
                                    modifier = Modifier.testTag("first_look_button"),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = c.canopy)
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        FreefallLocale.text(
                                            "先查看效果：试用“${FreefallConstants.INSTANT_DEMO_TEXT}”",
                                            "See it work first: try \u201C${FreefallConstants.INSTANT_DEMO_TEXT}\u201D",
                                        ),
                                        color = c.canopyDeep,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                state.firstLookStatus?.let {
                                    Text(it, style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                                }
                            }
                        }

                        BrainLaunch.providers.filter { it.name in listOf("Demo", "OpenRouter", "OpenAI", "Anthropic", "Gemini", "Local") }
                            .forEach { p ->
                                val selected = state.settings.provider == p.name
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) c.canopySoft else c.surfaceSunken,
                                    border = BorderStroke(
                                        if (selected) 1.5.dp else 0.75.dp,
                                        if (selected) c.canopy else c.hairline,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.chooseProvider(p.name) }
                                        .testTag("onboarding_provider_${p.name.lowercase()}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(p.name, style = MaterialTheme.typography.titleSmall, color = c.ink)
                                            Text(
                                                text = if (p.scripted) ModelChoice.DEMO_NOTICE else p.keyHint,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = c.ink2,
                                            )
                                        }
                                        if (selected) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = c.canopy)
                                        }
                                    }
                                }
                            }
                    }

                    OnboardingStep.SHARE -> {
                        Text(FreefallLocale.text("离开设备的内容", "What leaves your device"), style = MaterialTheme.typography.displaySmall, color = c.ink)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = c.surfaceSunken,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = Disclosure.firstRun(
                                    recipients = state.recipients,
                                    voiceLocal = state.settings.voiceStaysLocal,
                                    memoryOn = state.settings.memoryEnabled,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = c.ink,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                        Text(
                            FreefallLocale.text("没有遥测数据。计时日志和历史记录仅保留在此设备上。高风险操作（发送、删除、支付、退出）始终会在执行前请求确认。", "There is no telemetry. Timing logs and history stay on this device. Risky actions (sending, deleting, paying, quitting) always ask before running."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.ink2,
                        )
                    }

                    OnboardingStep.PERMISSIONS -> {
                        Text(FreefallLocale.text("权限", "Permissions"), style = MaterialTheme.typography.displaySmall, color = c.ink)
                        Text(
                            FreefallLocale.text("Freefall 仅使用必要的 Android 权限。只有在您点击或按住说话时才会打开麦克风。", "Freefall uses minimal Android permissions. Microphone is only opened while you tap or hold to talk."),
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.ink2,
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = c.surfaceSunken,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, tint = if (micGranted) c.landed else c.canopy)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(FreefallLocale.text("麦克风", "Microphone"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                                    Text(
                                        if (micGranted) FreefallLocale.text("已允许按压说话。", "Allowed for push to talk.") else FreefallLocale.text("可选 — 点击以启用语音请求。", "Optional — tap to enable voice requests."),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.ink2,
                                    )
                                }
                                if (!micGranted) {
                                    OutlinedButton(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                                        Text(FreefallLocale.text("允许", "Allow"), color = c.ink)
                                    }
                                } else {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = c.landed)
                                }
                            }
                        }
                    }

                    OnboardingStep.VOICE -> {
                        Text(FreefallLocale.text("语音偏好", "Voice preferences"), style = MaterialTheme.typography.displaySmall, color = c.ink)
                        Text(
                            FreefallLocale.text("默认在屏幕上显示回复。您可以选择让语音识别保留在此设备上，或朗读回复。", "Replies are shown on screen by default. You can optionally keep speech recognition on this device or have replies spoken aloud."),
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.ink2,
                        )
                        Surface(shape = RoundedCornerShape(12.dp), color = c.surfaceSunken, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(FreefallLocale.text("语音保留在此设备上", "Voice stays on this device"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                                        Text(FreefallLocale.text("仅使用设备端语音识别。", "Uses on-device speech recognition only."), style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                                    }
                                    Switch(
                                        checked = state.settings.voiceStaysLocal,
                                        onCheckedChange = viewModel::setVoiceStaysLocal,
                                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = c.canopy),
                                    )
                                }
                                HorizontalDivider(color = c.hairline)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(FreefallLocale.text("朗读回复", "Speak replies aloud"), style = MaterialTheme.typography.titleSmall, color = c.ink)
                                        Text(FreefallLocale.text("使用 Android Text-to-Speech。默认关闭。", "Uses Android Text-to-Speech. Off by default."), style = MaterialTheme.typography.bodyMedium, color = c.ink2)
                                    }
                                    Switch(
                                        checked = state.settings.speakReplies,
                                        onCheckedChange = viewModel::setSpeakReplies,
                                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = c.canopy),
                                    )
                                }
                            }
                        }
                    }

                    OnboardingStep.PRACTICE -> {
                        Text(FreefallLocale.text("您已就绪", "You're ready"), style = MaterialTheme.typography.displaySmall, color = c.ink)
                        Text(
                            FreefallLocale.text(
                                "请尝试如“scroll down”“next tab”或“send email”的即时命令，查看 Safety Gate 确认 pills 的效果。随时可在“设置 > 模型”中连接 Freefall brain 服务器。",
                                "Try instant commands like \u201Cscroll down\u201D, \u201Cnext tab\u201D, or \u201Csend email\u201D to see the Safety Gate confirmation pill in action. Connect a Freefall brain server anytime in Settings > Models.",
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.ink2,
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = c.surfaceSunken,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.Security, contentDescription = null, tint = c.landed)
                                Text(
                                    text = FreefallLocale.text("已选择：${state.settings.provider}（${state.settings.model}）", "Selected: ${state.settings.provider} (${state.settings.model})"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = c.ink,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = c.hairline)

            // Footer buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.onboardingStep != OnboardingStep.AGENT) {
                    TextButton(onClick = viewModel::onboardingBack) {
                        Text(FreefallLocale.text("返回", "Back"), color = c.ink2)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (state.onboardingStep == OnboardingStep.AGENT || state.onboardingStep == OnboardingStep.VOICE) {
                    TextButton(onClick = viewModel::onboardingSkip) {
                        Text(FreefallLocale.text("跳过", "Skip"), color = c.ink2)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Button(
                    onClick = viewModel::onboardingNext,
                    modifier = Modifier.testTag("onboarding_continue_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.canopy, contentColor = Color.White),
                ) {
                    Text(
                        when (state.onboardingStep) {
                            OnboardingStep.SHARE -> FreefallLocale.text("我理解", "I understand")
                            OnboardingStep.PRACTICE -> FreefallLocale.text("完成", "Done")
                            else -> FreefallLocale.text("继续", "Continue")
                        },
                    )
                }
            }
        }
    }
}
