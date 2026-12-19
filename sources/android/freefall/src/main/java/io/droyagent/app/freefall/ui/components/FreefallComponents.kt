package io.droyagent.app.freefall.ui.components
import io.droyagent.app.freefall.FreefallLocale

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.droyagent.app.freefall.R
import io.droyagent.app.freefall.core.BiometricCapability
import io.droyagent.app.freefall.core.BiometricScope
import io.droyagent.app.freefall.core.BuddyState
import io.droyagent.app.freefall.core.ConfirmPrompt
import io.droyagent.app.freefall.core.InputMode
import io.droyagent.app.freefall.core.Step
import io.droyagent.app.freefall.core.StepStatus
import io.droyagent.app.freefall.ui.theme.FreefallThemeTokens
import io.droyagent.app.freefall.ui.theme.JetBrainsMono
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Freefall Drop companion mark rendered with smooth breathing, voice rings,
 * shimmer/hold/error states matching the macOS companion states.
 */
@Composable
fun DropCompanionMark(
    state: BuddyState = BuddyState.IDLE,
    micLevel: Float = 0f,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    val infinite = rememberInfiniteTransition(label = "drop")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (state == BuddyState.WORKING) 900 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )
    val colors = when (state) {
        BuddyState.WAITING, BuddyState.PAUSED -> listOf(c.hold.copy(alpha = 0.85f), c.hold, c.holdDeep)
        BuddyState.ERROR -> listOf(c.cutaway.copy(alpha = 0.85f), c.cutaway, c.cutaway)
        BuddyState.DONE -> listOf(c.landed, c.landed, c.landed)
        else -> listOf(c.canopyHi, c.canopy, c.canopyDeep)
    }
    val cd = stringResource(R.string.cd_drop_mark)

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = cd },
    ) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w / 2f, h / 2f)
        val radius = minOf(w, h) * 0.38f

        // Listening expanding rings
        if (state == BuddyState.LISTENING) {
            val boost = 1f + micLevel * 0.45f
            drawCircle(
                color = c.canopy.copy(alpha = 0.22f * (1f - pulse * 0.5f)),
                radius = radius * (1.28f + pulse * 0.25f) * boost,
                center = center,
            )
            drawCircle(
                color = c.canopy.copy(alpha = 0.35f),
                radius = radius * (1.08f + micLevel * 0.22f),
                center = center,
                style = Stroke(width = w * 0.045f),
            )
        }

        // Thinking orbital shimmer ring
        if (state == BuddyState.THINKING) {
            val rad = (spin * PI / 180.0).toFloat()
            drawArc(
                color = c.canopy.copy(alpha = 0.65f),
                startAngle = spin,
                sweepAngle = 110f,
                useCenter = false,
                style = Stroke(width = w * 0.06f, cap = StrokeCap.Round),
                topLeft = Offset(center.x - radius * 1.18f, center.y - radius * 1.18f),
                size = Size(radius * 2.36f, radius * 2.36f),
            )
            drawCircle(
                color = c.canopyHi,
                radius = w * 0.055f,
                center = Offset(
                    center.x + cos(rad) * radius * 1.18f,
                    center.y + sin(rad) * radius * 1.18f,
                ),
            )
        }

        // Waiting amber halo
        if (state == BuddyState.WAITING) {
            drawCircle(
                color = c.hold.copy(alpha = 0.25f + pulse * 0.15f),
                radius = radius * (1.24f + pulse * 0.1f),
                center = center,
            )
        }

        // Stylized teardrop canopy pointer shape
        val dropPath = Path().apply {
            val tipX = w * 0.18f
            val tipY = h * 0.18f
            moveTo(tipX, tipY)
            cubicTo(
                w * 0.52f, h * 0.14f,
                w * 0.88f, h * 0.34f,
                w * 0.82f, h * 0.64f,
            )
            cubicTo(
                w * 0.76f, h * 0.88f,
                w * 0.44f, h * 0.90f,
                w * 0.26f, h * 0.70f,
            )
            cubicTo(
                w * 0.12f, h * 0.52f,
                w * 0.14f, h * 0.32f,
                tipX, tipY,
            )
            close()
        }

        drawPath(
            path = dropPath,
            brush = Brush.linearGradient(
                colors = colors,
                start = Offset(w * 0.15f, h * 0.15f),
                end = Offset(w * 0.85f, h * 0.85f),
            ),
        )
        drawPath(
            path = dropPath,
            color = Color.White.copy(alpha = 0.88f),
            style = Stroke(width = (w * 0.055f).coerceAtLeast(1.2f)),
        )
    }
}

@Composable
fun KeycapBadge(text: String, lit: Boolean = false, modifier: Modifier = Modifier) {
    val c = FreefallThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = c.surface,
        border = BorderStroke(
            width = if (lit) 1.5.dp else 0.75.dp,
            color = if (lit) c.canopy else c.hairlineStrong,
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
            color = c.ink2,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

/**
 * Dry-run | Background | Drive | Guide segmented control matching Freefall's
 * sunken track with crisp elevated white/dark selected pill.
 */
@Composable
fun ModeSegments(
    mode: InputMode,
    driveAllowed: Boolean,
    onSelect: (InputMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.surfaceSunken)
            .border(0.75.dp, c.hairline, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        InputMode.entries.forEach { m ->
            val isSelected = mode == m
            val disabled = m == InputMode.DRIVE && !driveAllowed
            val bg by animateColorAsState(
                targetValue = if (isSelected) c.surface else Color.Transparent,
                animationSpec = spring(stiffness = 480f, dampingRatio = 0.82f),
                label = "segBg",
            )
            val fg = when {
                disabled -> c.ink3
                isSelected -> c.ink
                else -> c.ink2
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .height(40.dp)
                    .then(if (isSelected) Modifier.shadow(2.dp, RoundedCornerShape(9.dp)) else Modifier)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable(
                        enabled = !disabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(m) },
                    )
                    .semantics { selected = isSelected }
                    .testTag("mode_segment_${m.wireName}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = m.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 12.sp,
                    ),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun StepGlyph(status: StepStatus, modifier: Modifier = Modifier) {
    val c = FreefallThemeTokens.colors
    Box(
        modifier = modifier.size(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            StepStatus.DONE -> {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .background(c.canopySoft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = c.canopy,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
            StepStatus.ACTIVE -> {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .background(c.canopySoft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(c.canopy, CircleShape),
                    )
                }
            }
            StepStatus.WAITING -> {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .border(2.dp, c.hold, CircleShape),
                )
            }
            StepStatus.TODO -> {
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .border(1.2.dp, c.ink3, CircleShape),
                )
            }
            StepStatus.FAILED -> {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .background(c.cutaway.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = c.cutaway,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = FreefallThemeTokens.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                letterSpacing = 0.6.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = c.ink3,
        )
        trailing?.invoke()
    }
}

@Composable
fun ConfirmActionCard(
    prompt: ConfirmPrompt,
    requireBiometrics: Boolean = false,
    onCancel: () -> Unit,
    onApprove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("confirm_action_card"),
        shape = RoundedCornerShape(14.dp),
        color = c.surface,
        border = BorderStroke(1.5.dp, c.hold),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DropCompanionMark(state = BuddyState.WAITING, size = 24.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = prompt.summary,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.ink,
                    )
                    val suffix = if (requireBiometrics) FreefallLocale.text(" · 需要生物识别检查", " · Biometric check required") else ""
                    Text(
                        text = FreefallLocale.text("${prompt.riskyReason} · ${prompt.remainingSec} 秒后自动取消$suffix", "${prompt.riskyReason} · Auto-cancels in ${prompt.remainingSec} s$suffix"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.holdDeep,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("confirm_cancel_button"),
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, c.hairlineStrong),
                ) {
                    Text(FreefallLocale.text("取消", "Cancel"), color = c.ink)
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier.testTag("confirm_now_button"),
                    shape = RoundedCornerShape(9.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.holdDeep, contentColor = Color.White),
                ) {
                    if (requireBiometrics) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(FreefallLocale.text("验证（${prompt.remainingSec} 秒）", "Verify (${prompt.remainingSec}s)"))
                    } else {
                        Text(FreefallLocale.text("现在（${prompt.remainingSec} 秒）", "Now (${prompt.remainingSec}s)"))
                    }
                }
            }
        }
    }
}

@Composable
fun BiometricLockCard(
    scope: BiometricScope,
    capability: BiometricCapability,
    detail: String,
    onUnlock: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("biometric_lock_card_${scope.name.lowercase()}"),
        shape = RoundedCornerShape(14.dp),
        color = c.surface,
        border = BorderStroke(0.75.dp, c.hairlineStrong),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(c.canopySoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (capability.isReady) Icons.Rounded.Fingerprint else Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.cd_biometric_lock),
                    tint = c.canopy,
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(
                text = FreefallLocale.text("${scope.title}已锁定", "${scope.title} locked"),
                style = MaterialTheme.typography.titleMedium,
                color = c.ink,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = c.ink2,
            )
            if (!capability.isReady) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = c.hold.copy(alpha = 0.12f),
                    border = BorderStroke(0.75.dp, c.hold.copy(alpha = 0.4f)),
                ) {
                    Text(
                        text = capability.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = c.holdDeep,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            if (capability.isReady) {
                Button(
                    onClick = onUnlock,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.canopy, contentColor = Color.White),
                    modifier = Modifier.testTag("biometric_unlock_${scope.name.lowercase()}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.biometric_unlock))
                }
            } else {
                OutlinedButton(
                    onClick = onOpenSecuritySettings,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, c.hairlineStrong),
                    modifier = Modifier.testTag("biometric_setup_button_${scope.name.lowercase()}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = null,
                        tint = c.ink,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.biometric_setup_lock), color = c.ink)
                }
            }
        }
    }
}

@Composable
fun SixClockBar(
    step: Step,
    maxTotalMs: Double,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    val scale = maxTotalMs.coerceAtLeast(1.0)
    val values = listOf(
        step.see ?: 0.0,
        step.send ?: 0.0,
        step.think ?: 0.0,
        step.act ?: 0.0,
        step.app ?: 0.0,
        step.check ?: 0.0,
    )
    val colors = listOf(
        c.ink3,
        c.ink3.copy(alpha = 0.5f),
        c.canopy,
        c.canopyHi.copy(alpha = 0.7f),
        c.sky,
        c.sky.copy(alpha = 0.5f),
    )

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(c.surfaceSunken),
        ) {
            var x = 0f
            val totalW = size.width
            values.forEachIndexed { idx, ms ->
                if (ms > 0.0) {
                    val segW = ((ms / scale) * totalW).toFloat().coerceAtLeast(4f)
                    val clippedW = segW.coerceAtMost((totalW - x).coerceAtLeast(0f))
                    if (clippedW > 0f) {
                        drawRoundRect(
                            color = colors[idx],
                            topLeft = Offset(x, 0f),
                            size = Size(clippedW, size.height),
                            cornerRadius = CornerRadius(3f, 3f),
                        )
                        x += clippedW + 2f
                    }
                }
            }
        }
        val waited = step.waitedMs ?: 0.0
        if (waited > 0.0) {
            Text(
                text = String.format(FreefallLocale.text("为您等待了 %.1f 秒", "waited %.1f s for you"), waited / 1000.0),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = c.holdDeep,
            )
        }
    }
}

@Composable
fun StatusDot(color: Color, label: String, modifier: Modifier = Modifier) {
    val c = FreefallThemeTokens.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = c.ink2,
            maxLines = 1,
        )
    }
}
