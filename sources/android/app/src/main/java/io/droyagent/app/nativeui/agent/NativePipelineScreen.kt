package io.droyagent.app.nativeui.agent

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.droyagent.androiduse.PortalAccessibilityBridge
import io.droyagent.app.R
import io.droyagent.app.automation.AgentForegroundService
import io.droyagent.app.automation.AutomationActions
import io.droyagent.app.automation.CodeRunner
import io.droyagent.app.automation.GoogleSearchScraper
import io.droyagent.app.automation.PipelineRunRecord
import io.droyagent.app.automation.PipelineStateStore
import io.droyagent.app.automation.PipelineStep
import io.droyagent.app.automation.SupportedAiApps
import io.droyagent.app.automation.VoiceAgentService
import io.droyagent.app.nativeui.ui.DroyIconAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NativePipelineScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val store = remember { PipelineStateStore.getInstance(context) }
    val scraper = remember { GoogleSearchScraper(context) }

    val startedMsg = stringResource(R.string.native_pipeline_started_msg)
    val stoppedMsg = stringResource(R.string.native_pipeline_stopped_msg)
    val permNeededMsg = stringResource(R.string.native_voice_loop_perm_needed)

    var queryInput by remember { mutableStateOf("") }
    var useClaude by remember { mutableStateOf(true) }
    var useGemini by remember { mutableStateOf(true) }
    var useChatGpt by remember { mutableStateOf(true) }
    var a11yConnected by remember { mutableStateOf(PortalAccessibilityBridge.isConnected(context)) }
    var runs by remember { mutableStateOf<List<PipelineRunRecord>>(emptyList()) }

    var jsInput by remember { mutableStateOf("return [1, 2, 3, 4].reduce((a, b) => a + b, 0);") }
    var jsRunning by remember { mutableStateOf(false) }
    var jsOutput by remember { mutableStateOf("") }

    var searchInput by remember { mutableStateOf("") }
    var searchRunning by remember { mutableStateOf(false) }
    var searchOutput by remember { mutableStateOf("") }

    var voiceState by remember { mutableStateOf(VoiceAgentService.currentState.name.lowercase()) }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            VoiceAgentService.start(context)
        } else {
            scope.launch { snackbar.showSnackbar(permNeededMsg) }
        }
    }

    suspend fun reloadRuns() {
        a11yConnected = PortalAccessibilityBridge.isConnected(context)
        runs = withContext(Dispatchers.IO) { store.listRecentRuns(20) }
    }

    LaunchedEffect(Unit) { reloadRuns() }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    AutomationActions.ACTION_PIPELINE_DONE -> {
                        scope.launch { reloadRuns() }
                    }
                    VoiceAgentService.ACTION_VOICE_EVENT -> {
                        intent.getStringExtra("state")?.let { voiceState = it }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(AutomationActions.ACTION_PIPELINE_DONE)
            addAction(VoiceAgentService.ACTION_VOICE_EVENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("native-agent-pipeline"),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.native_pipeline_title)) },
                navigationIcon = {
                    DroyIconAction(R.drawable.native_settings_arrow_back, stringResource(R.string.native_settings_back), onBack)
                },
                actions = {
                    DroyIconAction(
                        R.drawable.native_settings_repeat,
                        stringResource(R.string.native_agent_refresh),
                        { scope.launch { reloadRuns() } },
                        modifier = Modifier.testTag("pipeline_refresh_button")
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
            // 1. Multi-AI Sequential Pipeline Builder
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.native_pipeline_builder_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.native_pipeline_preset_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!a11yConnected) {
                            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.native_pipeline_a11y_warn), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                            }
                        }
                        OutlinedTextField(
                            value = queryInput,
                            onValueChange = { queryInput = it },
                            modifier = Modifier.fillMaxWidth().testTag("pipeline_query_input"),
                            label = { Text(stringResource(R.string.native_pipeline_query_label)) },
                            placeholder = { Text(stringResource(R.string.native_pipeline_query_hint)) },
                            maxLines = 2
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = useClaude,
                                onClick = { useClaude = !useClaude },
                                label = { Text("Claude") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_chip_claude")
                            )
                            FilterChip(
                                selected = useGemini,
                                onClick = { useGemini = !useGemini },
                                label = { Text("Gemini") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_chip_gemini")
                            )
                            FilterChip(
                                selected = useChatGpt,
                                onClick = { useChatGpt = !useChatGpt },
                                label = { Text("ChatGPT") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_chip_chatgpt")
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = queryInput.isNotBlank(),
                                onClick = {
                                    val topic = queryInput.trim()
                                    val steps = buildList {
                                        add(PipelineStep.GoogleSearch(topic))
                                        if (useClaude) add(PipelineStep.AskAiApp(SupportedAiApps.CLAUDE, "Analyze and summarize concisely:\n${PipelineStep.PREV_RESULT_TOKEN}"))
                                        if (useGemini) add(PipelineStep.AskAiApp(SupportedAiApps.GEMINI, "Fact-check and expand key points:\n${PipelineStep.PREV_RESULT_TOKEN}"))
                                        if (useChatGpt) add(PipelineStep.AskAiApp(SupportedAiApps.CHATGPT, "Produce a clear final action plan:\n${PipelineStep.PREV_RESULT_TOKEN}"))
                                    }
                                    AgentForegroundService.start(context, topic, steps)
                                    scope.launch {
                                        snackbar.showSnackbar(startedMsg)
                                        reloadRuns()
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_start_button")
                            ) { Text(stringResource(R.string.native_pipeline_start)) }
                            OutlinedButton(
                                onClick = {
                                    AgentForegroundService.stop(context)
                                    scope.launch {
                                        snackbar.showSnackbar(stoppedMsg)
                                        reloadRuns()
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_stop_button")
                            ) { Text(stringResource(R.string.native_pipeline_stop)) }
                        }
                    }
                }
            }

            // 2. Sandboxed JS Runner
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.native_js_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.native_js_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = jsInput,
                            onValueChange = { jsInput = it },
                            modifier = Modifier.fillMaxWidth().testTag("pipeline_js_input"),
                            placeholder = { Text(stringResource(R.string.native_js_hint)) },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            minLines = 2,
                            maxLines = 5
                        )
                        Button(
                            enabled = !jsRunning && jsInput.isNotBlank(),
                            onClick = {
                                jsRunning = true
                                CodeRunner.runJavaScript(context, jsInput) { res ->
                                    jsRunning = false
                                    jsOutput = if (res.ok) res.output else "Error: ${res.error}"
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_js_run_button")
                        ) {
                            Text(stringResource(if (jsRunning) R.string.native_js_running else R.string.native_js_run))
                        }
                        if (jsOutput.isNotBlank()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                                Text(jsOutput, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                }
            }

            // 3. Google Search Extractor
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.native_gsearch_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.native_gsearch_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = searchInput,
                            onValueChange = { searchInput = it },
                            modifier = Modifier.fillMaxWidth().testTag("pipeline_gsearch_input"),
                            placeholder = { Text(stringResource(R.string.native_gsearch_hint)) },
                            singleLine = true
                        )
                        Button(
                            enabled = !searchRunning && searchInput.isNotBlank(),
                            onClick = {
                                searchRunning = true
                                scraper.search(searchInput) { res ->
                                    searchRunning = false
                                    searchOutput = res.toFormattedText()
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_gsearch_run_button")
                        ) {
                            Text(stringResource(if (searchRunning) R.string.native_gsearch_running else R.string.native_gsearch_run))
                        }
                        if (searchOutput.isNotBlank()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                                Text(searchOutput, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                }
            }

            // 4. Optional Speakerphone Half-Duplex Voice Loop
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.native_voice_loop_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.native_voice_loop_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.native_voice_loop_state, voiceState), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (hasMic) {
                                        VoiceAgentService.start(context)
                                    } else {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_voice_start_button")
                            ) { Text(stringResource(R.string.native_voice_loop_start)) }
                            OutlinedButton(
                                onClick = { VoiceAgentService.stop(context) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_voice_stop_button")
                            ) { Text(stringResource(R.string.native_voice_loop_stop)) }
                        }
                    }
                }
            }

            // 5. Saved SQLite WAL Pipeline Runs
            item {
                Text(stringResource(R.string.native_pipeline_history_title, runs.size), style = MaterialTheme.typography.titleMedium)
            }
            if (runs.isEmpty()) {
                item {
                    Text(stringResource(R.string.native_pipeline_history_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(runs, key = { it.runId }) { run ->
                    val total = PipelineStep.listFromJson(run.stepsJson).size
                    val completed = run.stepResults.size
                    val canResume = completed < total && run.status != PipelineStateStore.STATUS_RUNNING
                    OutlinedCard(Modifier.fillMaxWidth().testTag("pipeline_run_card_${run.runId}")) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(run.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Badge { Text(run.status) }
                            }
                            Text(stringResource(R.string.native_pipeline_step_progress, completed, total), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            run.finalResult?.takeIf { it.isNotBlank() }?.let {
                                Text(it.take(260), style = MaterialTheme.typography.bodySmall)
                            }
                            if (canResume) {
                                TextButton(
                                    onClick = {
                                        AgentForegroundService.resume(context, run)
                                        scope.launch {
                                            snackbar.showSnackbar(startedMsg)
                                            reloadRuns()
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_resume_${run.runId}")
                                ) { Text(stringResource(R.string.native_pipeline_resume)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
