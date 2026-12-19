package io.droyagent.app.nativeui.agent

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.droyagent.app.R
import io.droyagent.app.nativeui.data.NativeLocalTransport
import io.droyagent.app.nativeui.ui.DroyIconAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NativeAgentScreen(onBack: () -> Unit, onOpenPipeline: () -> Unit = {}) {
    val transport = remember { NativeLocalTransport() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val savedOkMessage = stringResource(R.string.native_agent_saved_ok)
    val macroDeletedMessage = stringResource(R.string.native_agent_macro_deleted)

    var loading by remember { mutableStateOf(true) }
    var llmConfigured by remember { mutableStateOf(false) }
    var accessibilityConnected by remember { mutableStateOf(false) }

    var agentMode by remember { mutableStateOf(true) }
    var requireApproval by remember { mutableStateOf(true) }
    var localPortalApi by remember { mutableStateOf(true) }
    var maxSteps by remember { mutableIntStateOf(10) }
    var portalUrl by remember { mutableStateOf("") }
    var portalTokenInput by remember { mutableStateOf("") }
    var portalTokenConfigured by remember { mutableStateOf(false) }

    var goalInput by remember { mutableStateOf("") }
    var activeRunId by remember { mutableStateOf<String?>(null) }
    var lastResult by remember { mutableStateOf<AgentRunItem?>(null) }
    var pendingDecisions by remember { mutableStateOf<List<AgentPendingDecision>>(emptyList()) }
    var approvalSheetDismissedId by remember { mutableStateOf<String?>(null) }
    var editingMacro by remember { mutableStateOf<AgentMacroItem?>(null) }

    var tools by remember { mutableStateOf<List<AgentToolItem>>(emptyList()) }
    var runs by remember { mutableStateOf<List<AgentRunItem>>(emptyList()) }
    var macros by remember { mutableStateOf<List<AgentMacroItem>>(emptyList()) }
    var memories by remember { mutableStateOf<List<AgentMemoryItem>>(emptyList()) }
    var memKey by remember { mutableStateOf("") }
    var memValue by remember { mutableStateOf("") }

    suspend fun refreshAll() {
        loading = true
        try {
            val health = transport.json("/droy/native/agent/health").optJSONObject("result")
            if (health != null) {
                llmConfigured = health.optBoolean("llmConfigured", false)
                accessibilityConnected = health.optBoolean("accessibilityConnected", false)
            }
            val cfg = transport.json("/droy/native/agent/config").optJSONObject("result")
            if (cfg != null) {
                agentMode = cfg.optBoolean("agentMode", true)
                requireApproval = cfg.optBoolean("requireApproval", true)
                localPortalApi = cfg.optBoolean("localPortalApiEnabled", true)
                maxSteps = cfg.optInt("maxSteps", 10).coerceIn(1, 30)
                portalUrl = cfg.optString("portalBaseUrl", "")
                portalTokenConfigured = cfg.optBoolean("portalTokenConfigured", false)
            }
            val decArr = transport.json("/droy/native/agent/decisions").optJSONObject("result")?.optJSONArray("decisions") ?: JSONArray()
            pendingDecisions = (0 until decArr.length()).mapNotNull { decArr.optJSONObject(it)?.let(AgentUiJson::parseDecision) }
            val toolArr = transport.json("/droy/native/agent/tools").optJSONObject("result")?.optJSONArray("tools") ?: JSONArray()
            tools = (0 until toolArr.length()).mapNotNull { toolArr.optJSONObject(it)?.let { t ->
                AgentToolItem(t.optString("name"), t.optString("category"), t.optString("description"), t.optBoolean("requiresApproval"))
            } }
            val runsArr = transport.json("/droy/native/agent/runs").optJSONObject("result")?.optJSONArray("runs") ?: JSONArray()
            runs = (0 until runsArr.length()).mapNotNull { runsArr.optJSONObject(it)?.let(AgentUiJson::parseRun) }
            val macrosArr = transport.json("/droy/native/agent/macros").optJSONObject("result")?.optJSONArray("macros") ?: JSONArray()
            macros = (0 until macrosArr.length()).mapNotNull { macrosArr.optJSONObject(it)?.let(AgentUiJson::parseMacro) }
            val memArr = transport.json("/droy/native/agent/memory").optJSONObject("result")?.optJSONArray("items") ?: JSONArray()
            memories = (0 until memArr.length()).mapNotNull { memArr.optJSONObject(it)?.let { m ->
                AgentMemoryItem(m.optString("key"), m.optString("value"), m.optString("kind"))
            } }
        } catch (e: Exception) {
            e.message?.let { snackbar.showSnackbar(it) }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refreshAll() }

    // Stream live tool steps & pending approvals while a run or macro replay is active.
    LaunchedEffect(activeRunId) {
        val runId = activeRunId ?: return@LaunchedEffect
        while (activeRunId == runId) {
            try {
                val snap = transport.json("/droy/native/agent/runs/$runId").optJSONObject("result")
                if (snap != null) {
                    val parsed = AgentUiJson.parseRun(snap)
                    lastResult = parsed
                    val decArr = transport.json("/droy/native/agent/decisions").optJSONObject("result")?.optJSONArray("decisions") ?: JSONArray()
                    pendingDecisions = (0 until decArr.length()).mapNotNull { decArr.optJSONObject(it)?.let(AgentUiJson::parseDecision) }
                    if (parsed.finished) {
                        activeRunId = null
                        refreshAll()
                        break
                    }
                }
            } catch (_: Exception) {
                activeRunId = null
                break
            }
            delay(300L)
        }
    }

    val currentDecision = pendingDecisions.firstOrNull()
    val running = activeRunId != null

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("native-agent-studio"),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.native_agent_studio_title)) },
                navigationIcon = {
                    DroyIconAction(R.drawable.native_settings_arrow_back, stringResource(R.string.native_settings_back), onBack)
                },
                actions = {
                    DroyIconAction(
                        R.drawable.native_settings_repeat,
                        stringResource(R.string.native_agent_refresh),
                        { scope.launch { refreshAll() } },
                        modifier = Modifier.testTag("agent_refresh_button")
                    )
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (loading) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }

            if (currentDecision != null && approvalSheetDismissedId == currentDecision.id) {
                item {
                    Surface(
                        onClick = { approvalSheetDismissedId = null },
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("agent_approval_banner")
                    ) {
                        Text(
                            stringResource(R.string.native_agent_approval_banner),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Status Overview
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.native_agent_status_title), style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = {}, modifier = Modifier.weight(1f), label = {
                                Text(stringResource(if (llmConfigured) R.string.native_agent_status_llm_on else R.string.native_agent_status_llm_off))
                            })
                            AssistChip(onClick = {}, modifier = Modifier.weight(1f), label = {
                                Text(stringResource(if (accessibilityConnected) R.string.native_agent_status_a11y_on else R.string.native_agent_status_a11y_off))
                            })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(stringResource(R.string.native_agent_status_memory, memories.size), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.native_agent_status_pending, pendingDecisions.size), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            // Entry to Multi-AI Pipeline, Sandboxed JS, Google Search & Voice Loop
            item {
                OutlinedCard(
                    onClick = onOpenPipeline,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("agent_open_pipeline_card")
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.native_pipeline_entry), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.native_pipeline_entry_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Live Streaming Quick Agent Run
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.native_agent_run_title), style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = goalInput,
                            onValueChange = { goalInput = it },
                            modifier = Modifier.fillMaxWidth().testTag("agent_goal_input"),
                            placeholder = { Text(stringResource(R.string.native_agent_run_hint)) },
                            maxLines = 3
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !running && goalInput.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        try {
                                            approvalSheetDismissedId = null
                                            val resp = transport.json(
                                                "/droy/native/agent/run/start", "POST",
                                                JSONObject().put("goal", goalInput.trim()).put("allowApproval", true)
                                            ).optJSONObject("result")
                                            if (resp != null) {
                                                val parsed = AgentUiJson.parseRun(resp)
                                                lastResult = parsed
                                                activeRunId = parsed.runId
                                            }
                                        } catch (e: Exception) {
                                            e.message?.let { snackbar.showSnackbar(it) }
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("agent_run_button")
                            ) {
                                Text(stringResource(when {
                                    lastResult?.status == "waiting_approval" && running -> R.string.native_agent_waiting_approval
                                    running -> R.string.native_agent_running
                                    else -> R.string.native_agent_run_action
                                }))
                            }
                            if (running) {
                                OutlinedButton(
                                    onClick = {
                                        val runId = activeRunId
                                        if (runId != null) {
                                            scope.launch {
                                                runCatching {
                                                    transport.json("/droy/native/agent/runs/$runId/cancel", "POST", JSONObject())
                                                }
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("agent_stop_button")
                                ) { Text(stringResource(R.string.native_agent_stop_action)) }
                            }
                            val result = lastResult
                            if (result != null && result.finished && result.steps.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val name = goalInput.trim().ifEmpty { result.runId }.take(32)
                                                transport.json(
                                                    "/droy/native/agent/macros", "POST",
                                                    JSONObject().put("name", name).put("steps", result.stepsJson)
                                                )
                                                refreshAll()
                                            } catch (e: Exception) {
                                                e.message?.let { snackbar.showSnackbar(it) }
                                            }
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("agent_save_macro_button")
                                ) { Text(stringResource(R.string.native_agent_save_macro)) }
                            }
                        }

                        lastResult?.let { res ->
                            if (res.steps.isNotEmpty()) {
                                Text(stringResource(R.string.native_agent_live_steps), style = MaterialTheme.typography.labelMedium)
                                res.steps.forEach { step ->
                                    LiveStepRow(step)
                                }
                            }
                            if (res.finished && res.answer.isNotBlank()) {
                                Surface(
                                    color = if (res.ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(res.answer, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${res.mode} • ${stringResource(R.string.native_agent_trace_steps, res.steps.size)}",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Config Card
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.native_agent_config_title), style = MaterialTheme.typography.titleMedium)
                        AgentToggleRow(stringResource(R.string.native_agent_mode_label), agentMode, "agent_mode_switch") { agentMode = it }
                        AgentToggleRow(stringResource(R.string.native_agent_approval_label), requireApproval, "agent_approval_switch") { requireApproval = it }
                        AgentToggleRow(stringResource(R.string.native_agent_local_portal_label), localPortalApi, "agent_local_portal_switch") { localPortalApi = it }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.native_agent_max_steps, maxSteps), style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilledTonalButton(onClick = { maxSteps = (maxSteps - 1).coerceAtLeast(1) }, modifier = Modifier.heightIn(min = 48.dp).testTag("agent_steps_minus")) { Text("−") }
                                FilledTonalButton(onClick = { maxSteps = (maxSteps + 1).coerceAtMost(30) }, modifier = Modifier.heightIn(min = 48.dp).testTag("agent_steps_plus")) { Text("+") }
                            }
                        }
                        OutlinedTextField(
                            value = portalUrl, onValueChange = { portalUrl = it },
                            modifier = Modifier.fillMaxWidth().testTag("agent_portal_url_input"),
                            label = { Text(stringResource(R.string.native_agent_portal_url_label)) }, singleLine = true
                        )
                        OutlinedTextField(
                            value = portalTokenInput, onValueChange = { portalTokenInput = it },
                            modifier = Modifier.fillMaxWidth().testTag("agent_portal_token_input"),
                            label = {
                                Text(stringResource(if (portalTokenConfigured) R.string.native_agent_portal_token_configured else R.string.native_agent_portal_token_label))
                            },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val payload = JSONObject()
                                                .put("agentMode", agentMode)
                                                .put("requireApproval", requireApproval)
                                                .put("localPortalApiEnabled", localPortalApi)
                                                .put("maxSteps", maxSteps)
                                                .put("portalBaseUrl", portalUrl.trim())
                                            if (portalTokenInput.isNotBlank()) payload.put("portalToken", portalTokenInput.trim())
                                            transport.json("/droy/native/agent/config", "POST", payload)
                                            portalTokenInput = ""
                                            snackbar.showSnackbar(savedOkMessage)
                                            refreshAll()
                                        } catch (e: Exception) {
                                            e.message?.let { snackbar.showSnackbar(it) }
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("agent_save_config_button")
                            ) { Text(stringResource(R.string.native_agent_save_config)) }
                            if (portalTokenConfigured) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            transport.json("/droy/native/agent/config", "POST", JSONObject().put("clearPortalToken", true))
                                            refreshAll()
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("agent_clear_token_button")
                                ) { Text(stringResource(R.string.native_agent_clear_token)) }
                            }
                        }
                    }
                }
            }

            // Saved Macros with Edit / Replay
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.native_agent_macros_title, macros.size), style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(
                        onClick = {
                            editingMacro = AgentMacroItem(
                                id = "__new__",
                                name = "",
                                steps = emptyList()
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("agent_new_macro_button")
                    ) { Text(stringResource(R.string.native_agent_new_macro)) }
                }
            }
            if (macros.isEmpty()) {
                item {
                    Text(stringResource(R.string.native_agent_macros_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(macros, key = { it.id }) { macro ->
                    OutlinedCard(onClick = { editingMacro = macro }, modifier = Modifier.fillMaxWidth().testTag("agent_macro_card_${macro.id}")) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(macro.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(stringResource(R.string.native_agent_trace_steps, macro.steps.size), style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { editingMacro = macro }, modifier = Modifier.heightIn(min = 48.dp).testTag("agent_edit_${macro.id}")) {
                                Text(stringResource(R.string.native_agent_edit_macro))
                            }
                            FilledTonalButton(
                                enabled = !running,
                                onClick = {
                                    scope.launch {
                                        approvalSheetDismissedId = null
                                        val resp = transport.json("/droy/native/agent/macros/${macro.id}/replay/start", "POST",
                                            JSONObject().put("allowApproval", true)).optJSONObject("result")
                                        if (resp != null) {
                                            val parsed = AgentUiJson.parseRun(resp)
                                            lastResult = parsed
                                            activeRunId = parsed.runId
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("agent_replay_${macro.id}")
                            ) { Text(stringResource(R.string.native_agent_replay)) }
                        }
                    }
                }
            }

            // Registered Tools
            item { Text(stringResource(R.string.native_agent_tools_title, tools.size), style = MaterialTheme.typography.titleMedium) }
            items(tools, key = { it.name }) { tool ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tool.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (tool.requiresApproval) Badge { Text(stringResource(R.string.native_agent_tool_approval)) }
                        }
                        Text(tool.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // SQLite Memory Quick Manager
            item { Text(stringResource(R.string.native_agent_memory_title, memories.size), style = MaterialTheme.typography.titleMedium) }
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = memKey, onValueChange = { memKey = it }, modifier = Modifier.weight(1f).testTag("agent_memory_key_input"),
                                label = { Text(stringResource(R.string.native_agent_memory_key)) }, singleLine = true)
                            OutlinedTextField(value = memValue, onValueChange = { memValue = it }, modifier = Modifier.weight(1f).testTag("agent_memory_value_input"),
                                label = { Text(stringResource(R.string.native_agent_memory_value)) }, singleLine = true)
                        }
                        Button(
                            enabled = memKey.isNotBlank() && memValue.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    transport.json("/droy/native/agent/memory", "POST", JSONObject().put("key", memKey.trim()).put("value", memValue.trim()))
                                    memKey = ""; memValue = ""
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("agent_memory_save_button")
                        ) { Text(stringResource(R.string.native_agent_memory_add)) }
                    }
                }
            }
            items(memories, key = { it.key }) { item ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.key, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(item.value, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    transport.json("/droy/native/agent/memory", "DELETE", JSONObject().put("key", item.key))
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("agent_memory_delete_${item.key}")
                        ) { Text(stringResource(R.string.native_agent_memory_delete)) }
                    }
                }
            }

            // Recent Run Traces
            item { Text(stringResource(R.string.native_agent_runs_title, runs.size), style = MaterialTheme.typography.titleMedium) }
            if (runs.isEmpty()) {
                item { Text(stringResource(R.string.native_agent_runs_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(runs.take(10), key = { it.runId }) { run ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(run.goal, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("${if (run.ok) "✓" else "✗"} ${run.mode} • ${stringResource(R.string.native_agent_trace_steps, run.steps.size)}",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(run.answer, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (currentDecision != null && approvalSheetDismissedId != currentDecision.id) {
        AgentApprovalSheet(
            decision = currentDecision,
            onApprove = {
                scope.launch {
                    transport.json("/droy/native/decisions/${currentDecision.id}/answer", "POST", JSONObject().put("approved", true))
                    pendingDecisions = pendingDecisions.filterNot { it.id == currentDecision.id }
                }
            },
            onDeny = {
                scope.launch {
                    transport.json("/droy/native/decisions/${currentDecision.id}/answer", "POST", JSONObject().put("approved", false))
                    pendingDecisions = pendingDecisions.filterNot { it.id == currentDecision.id }
                }
            },
            onDismiss = { approvalSheetDismissedId = currentDecision.id }
        )
    }

    editingMacro?.let { macro ->
        val isNewMacro = macro.id == "__new__"
        AgentMacroEditorSheet(
            macro = macro,
            onSave = { newName, newSteps ->
                scope.launch {
                    try {
                        if (isNewMacro) {
                            transport.json("/droy/native/agent/macros", "POST", JSONObject().put("name", newName).put("steps", newSteps))
                        } else {
                            transport.json("/droy/native/agent/macros/${macro.id}", "PATCH", JSONObject().put("name", newName).put("steps", newSteps))
                        }
                        editingMacro = null
                        snackbar.showSnackbar(savedOkMessage)
                        refreshAll()
                    } catch (e: Exception) {
                        e.message?.let { snackbar.showSnackbar(it) }
                    }
                }
            },
            onDelete = {
                if (isNewMacro) {
                    editingMacro = null
                } else {
                    scope.launch {
                        try {
                            transport.json("/droy/native/agent/macros/${macro.id}", "DELETE")
                            editingMacro = null
                            snackbar.showSnackbar(macroDeletedMessage)
                            refreshAll()
                        } catch (e: Exception) {
                            e.message?.let { snackbar.showSnackbar(it) }
                        }
                    }
                }
            },
            onReplay = {
                if (isNewMacro) return@AgentMacroEditorSheet
                editingMacro = null
                scope.launch {
                    approvalSheetDismissedId = null
                    val resp = transport.json("/droy/native/agent/macros/${macro.id}/replay/start", "POST",
                        JSONObject().put("allowApproval", true)).optJSONObject("result")
                    if (resp != null) {
                        val parsed = AgentUiJson.parseRun(resp)
                        lastResult = parsed
                        activeRunId = parsed.runId
                    }
                }
            },
            onDismiss = { editingMacro = null }
        )
    }
}

@Composable
private fun LiveStepRow(step: AgentStepItem) {
    val statusLabel = stringResource(when (step.status) {
        "waiting_approval" -> R.string.native_agent_step_status_waiting
        "done" -> R.string.native_agent_step_status_done
        "denied" -> R.string.native_agent_step_status_denied
        "failed" -> R.string.native_agent_step_status_failed
        else -> R.string.native_agent_step_status_running
    })
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("${step.step}. ${step.targetSummary}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(step.toolName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Badge { Text(statusLabel) }
        }
    }
}

@Composable
private fun AgentToggleRow(label: String, checked: Boolean, tag: String, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(tag))
    }
}
