package io.droyagent.app.nativeui.agent

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.droyagent.app.R
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentApprovalSheet(
    decision: AgentPendingDecision,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("agent_approval_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    stringResource(R.string.native_agent_approval_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                Badge {
                    Text(stringResource(R.string.native_agent_approval_step_badge, decision.step, decision.maxSteps))
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        decision.targetSummary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(decision.toolName, style = MaterialTheme.typography.labelSmall)
                    if (decision.description.isNotBlank()) {
                        Text(
                            decision.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Text(
                stringResource(R.string.native_agent_approval_args_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = decision.argumentsPretty,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(12.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("agent_approval_deny_button")
                ) {
                    Text(stringResource(R.string.native_agent_approval_deny))
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("agent_approval_allow_button")
                ) {
                    Text(stringResource(R.string.native_agent_approval_allow))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentMacroEditorSheet(
    macro: AgentMacroItem,
    onSave: (name: String, steps: JSONArray) -> Unit,
    onDelete: () -> Unit,
    onReplay: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(macro.id) { mutableStateOf(macro.name) }
    var steps by remember(macro.id) { mutableStateOf(macro.steps) }
    var errorMsg by remember(macro.id) { mutableStateOf<String?>(null) }
    var showToolPicker by remember(macro.id) { mutableStateOf(false) }
    val invalidJsonTemplate = stringResource(R.string.native_agent_macro_invalid_json)
    val toolTemplates = remember {
        listOf(
            "portal_wait_for_element" to "{\n  \"text\": \"Settings\",\n  \"timeoutMs\": 8000\n}",
            "portal_tap_element" to "{\n  \"text\": \"Settings\"\n}",
            "portal_type_element" to "{\n  \"query\": \"Search\",\n  \"text\": \"hello\",\n  \"clear\": false\n}",
            "portal_start_app" to "{\n  \"packageName\": \"com.android.settings\"\n}",
            "portal_global_action" to "{\n  \"action\": \"back\"\n}",
            "portal_swipe" to "{\n  \"startX\": 500,\n  \"startY\": 1400,\n  \"endX\": 500,\n  \"endY\": 400\n}",
            "calculate" to "{\n  \"expression\": \"12 * 8\"\n}",
            "memory_save" to "{\n  \"key\": \"note\",\n  \"value\": \"value\"\n}",
            "get_current_time" to "{}"
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("agent_macro_editor_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.native_agent_macro_editor_title), style = MaterialTheme.typography.titleLarge)
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.native_agent_close)) }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.native_agent_macro_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("agent_macro_name_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    stringResource(R.string.native_agent_macro_steps_header, steps.size),
                    style = MaterialTheme.typography.titleSmall
                )
                FilledTonalButton(
                    onClick = { showToolPicker = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("agent_macro_add_step_button")
                ) {
                    Text(stringResource(R.string.native_agent_add_step))
                }
            }

            steps.forEachIndexed { idx, step ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${idx + 1}. ${step.toolName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                TextButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val list = steps.toMutableList()
                                        val item = list.removeAt(idx)
                                        list.add(idx - 1, item)
                                        steps = list
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("macro_step_up_$idx")
                                ) { Text("↑") }
                                TextButton(
                                    enabled = idx < steps.lastIndex,
                                    onClick = {
                                        val list = steps.toMutableList()
                                        val item = list.removeAt(idx)
                                        list.add(idx + 1, item)
                                        steps = list
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("macro_step_down_$idx")
                                ) { Text("↓") }
                                TextButton(
                                    onClick = {
                                        steps = steps.filterIndexed { i, _ -> i != idx }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("macro_step_delete_$idx")
                                ) { Text("✕") }
                            }
                        }
                        OutlinedTextField(
                            value = step.argsJson,
                            onValueChange = { updated ->
                                steps = steps.mapIndexed { i, s -> if (i == idx) s.copy(argsJson = updated) else s }
                                errorMsg = null
                            },
                            label = { Text(stringResource(R.string.native_agent_macro_step_args)) },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth().testTag("macro_step_args_$idx")
                        )
                    }
                }
            }

            errorMsg?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val arr = JSONArray()
                        for (i in steps.indices) {
                            val parsed = try {
                                val raw = steps[i].argsJson.trim()
                                if (raw.isEmpty()) JSONObject() else JSONObject(raw)
                            } catch (_: Exception) {
                                errorMsg = String.format(invalidJsonTemplate, i + 1)
                                return@Button
                            }
                            arr.put(JSONObject().put("toolName", steps[i].toolName).put("arguments", parsed))
                        }
                        onSave(name.trim(), arr)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("agent_macro_save_button")
                ) {
                    Text(stringResource(R.string.native_agent_macro_save))
                }
                FilledTonalButton(
                    onClick = onReplay,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("agent_macro_sheet_replay_button")
                ) {
                    Text(stringResource(R.string.native_agent_replay))
                }
            }

            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("agent_macro_delete_button")
            ) {
                Text(stringResource(R.string.native_agent_macro_delete))
            }
        }
    }

    if (showToolPicker) {
        AlertDialog(
            onDismissRequest = { showToolPicker = false },
            modifier = Modifier.testTag("agent_macro_tool_picker"),
            title = { Text(stringResource(R.string.native_agent_choose_tool)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    toolTemplates.forEach { (toolName, templateJson) ->
                        OutlinedCard(
                            onClick = {
                                val nextStep = EditableMacroStep(
                                    uid = "new-${System.nanoTime()}-$toolName",
                                    toolName = toolName,
                                    argsJson = templateJson
                                )
                                steps = steps + nextStep
                                showToolPicker = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("macro_pick_$toolName")
                        ) {
                            Text(
                                text = toolName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showToolPicker = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.native_agent_close)) }
            }
        )
    }
}
