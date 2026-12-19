package io.droyagent.app.nativeui.agent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.droyagent.app.R
import io.droyagent.app.nativeui.data.NativeLocalTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight global overlay bringing live agent tool steps, a Stop control, and the
 * in-app HITL approval sheet into Companion Chat, Workbench, and any screen outside Agent Studio.
 */
@Composable
internal fun NativeAgentOverlayHost(
    runtimeReady: Boolean,
    suppressed: Boolean,
    modifier: Modifier = Modifier
) {
    if (!runtimeReady || suppressed) return

    val transport = remember { NativeLocalTransport() }
    val scope = rememberCoroutineScope()
    var activeRun by remember { mutableStateOf<AgentRunItem?>(null) }
    var pendingDecisions by remember { mutableStateOf<List<AgentPendingDecision>>(emptyList()) }
    var dismissedDecisionId by remember { mutableStateOf<String?>(null) }
    var stopping by remember { mutableStateOf(false) }

    LaunchedEffect(runtimeReady, suppressed) {
        while (true) {
            try {
                val res = transport.json("/droy/native/agent/active").optJSONObject("result")
                if (res != null) {
                    val runObj = res.optJSONObject("run")
                    val parsedRun = runObj?.let(AgentUiJson::parseRun)
                    activeRun = parsedRun?.takeUnless { it.finished }
                    if (activeRun == null) stopping = false

                    val decArr = res.optJSONArray("decisions") ?: JSONArray()
                    pendingDecisions = (0 until decArr.length()).mapNotNull {
                        decArr.optJSONObject(it)?.let(AgentUiJson::parseDecision)
                    }
                    if (pendingDecisions.isEmpty()) dismissedDecisionId = null
                }
            } catch (_: Exception) {
                // Keep quiet while runtime transitions; retry gently below.
            }
            delay(if (activeRun != null || pendingDecisions.isNotEmpty()) 350L else 1200L)
        }
    }

    val currentDecision = pendingDecisions.firstOrNull()
    val run = activeRun

    Box(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = run != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            if (run != null) {
                val latestStep = run.steps.lastOrNull()
                val label = when {
                    currentDecision != null -> stringResource(R.string.native_agent_overlay_waiting, currentDecision.targetSummary)
                    latestStep != null -> stringResource(R.string.native_agent_overlay_step, latestStep.targetSummary)
                    else -> stringResource(R.string.native_agent_running)
                }
                ElevatedCard(
                    onClick = {
                        if (currentDecision != null) dismissedDecisionId = null
                    },
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (currentDecision != null) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("agent_live_overlay_pill")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.native_agent_trace_steps, run.steps.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            enabled = !stopping,
                            onClick = {
                                stopping = true
                                scope.launch {
                                    runCatching {
                                        transport.json("/droy/native/agent/runs/${run.runId}/cancel", "POST", JSONObject())
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("agent_overlay_stop_button")
                        ) {
                            Text(
                                stringResource(if (stopping) R.string.native_agent_stopping else R.string.native_agent_stop_action),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    if (currentDecision != null && dismissedDecisionId != currentDecision.id) {
        AgentApprovalSheet(
            decision = currentDecision,
            onApprove = {
                scope.launch {
                    runCatching {
                        transport.json(
                            "/droy/native/decisions/${currentDecision.id}/answer",
                            "POST",
                            JSONObject().put("approved", true)
                        )
                    }
                    pendingDecisions = pendingDecisions.filterNot { it.id == currentDecision.id }
                }
            },
            onDeny = {
                scope.launch {
                    runCatching {
                        transport.json(
                            "/droy/native/decisions/${currentDecision.id}/answer",
                            "POST",
                            JSONObject().put("approved", false)
                        )
                    }
                    pendingDecisions = pendingDecisions.filterNot { it.id == currentDecision.id }
                }
            },
            onDismiss = { dismissedDecisionId = currentDecision.id }
        )
    }
}
