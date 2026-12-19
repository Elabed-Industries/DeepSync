package io.droyagent.app.freefall.ui.screens
import io.droyagent.app.freefall.FreefallLocale
import io.droyagent.app.freefall.core.InputMode

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.droyagent.app.freefall.R
import io.droyagent.app.freefall.core.StepStatus
import io.droyagent.app.freefall.core.TaskRecord
import io.droyagent.app.freefall.core.formatDurationShort
import io.droyagent.app.freefall.ui.FreefallUiState
import io.droyagent.app.freefall.ui.FreefallViewModel
import io.droyagent.app.freefall.ui.components.SectionHeader
import io.droyagent.app.freefall.ui.components.SixClockBar
import io.droyagent.app.freefall.ui.components.StepGlyph
import io.droyagent.app.freefall.ui.theme.FreefallThemeTokens
import io.droyagent.app.freefall.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    state: FreefallUiState,
    viewModel: FreefallViewModel,
    onReplayDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    val filtered = remember(state.tasks, state.historyQuery) {
        val term = state.historyQuery.trim()
        if (term.isEmpty()) state.tasks else state.tasks.filter { it.title.contains(term, ignoreCase = true) }
    }
    val groups = remember(filtered) { groupByDay(filtered) }
    val selectedTask = filtered.firstOrNull { it.id == state.selectedTaskId } ?: filtered.firstOrNull()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val expanded = maxWidth >= 700.dp
        if (expanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                HistoryListPane(
                    state = state,
                    groups = groups,
                    selectedId = selectedTask?.id,
                    onQueryChange = viewModel::setHistoryQuery,
                    onSelect = viewModel::selectTask,
                    onClear = viewModel::clearHistory,
                    modifier = Modifier
                        .width(290.dp)
                        .fillMaxHeight(),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(c.hairline),
                )
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (selectedTask != null) {
                        HistoryDetailPane(
                            task = selectedTask,
                            onReplay = {
                                viewModel.replayTaskInDryRun(selectedTask)
                                onReplayDone()
                            },
                            onCopyLog = {
                                val log = selectedTask.steps.joinToString("\n") {
                                    "${it.line}\t${String.format(Locale.US, FreefallLocale.text("%.2f 秒", "%.2f s"), it.totalMs / 1000.0)}"
                                }
                                viewModel.copyToClipboard(log, label = FreefallLocale.text("Freefall 任务日志", "Freefall task log"), toast = FreefallLocale.text("已复制日志", "Log copied"))
                            },
                        )
                    } else {
                        EmptyHistoryState(hasQuery = state.historyQuery.isNotBlank())
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(FreefallLocale.text("历史", "History"), style = MaterialTheme.typography.headlineSmall, color = c.ink)
                        if (state.tasks.isNotEmpty()) {
                            TextButton(onClick = viewModel::clearHistory) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = c.ink3, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(FreefallLocale.text("清除", "Clear"), color = c.ink2)
                            }
                        }
                    }
                }
                item {
                    SearchInput(
                        query = state.historyQuery,
                        onQueryChange = viewModel::setHistoryQuery,
                    )
                }
                if (selectedTask != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = c.surface,
                            border = BorderStroke(0.75.dp, c.hairlineStrong),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            HistoryDetailContent(
                                task = selectedTask,
                                onReplay = {
                                    viewModel.replayTaskInDryRun(selectedTask)
                                    onReplayDone()
                                },
                                onCopyLog = {
                                    val log = selectedTask.steps.joinToString("\n") {
                                        "${it.line}\t${String.format(Locale.US, FreefallLocale.text("%.2f 秒", "%.2f s"), it.totalMs / 1000.0)}"
                                    }
                                    viewModel.copyToClipboard(log, label = FreefallLocale.text("Freefall 任务日志", "Freefall task log"), toast = FreefallLocale.text("已复制日志", "Log copied"))
                                },
                            )
                        }
                    }
                }
                if (groups.isEmpty()) {
                    item {
                        EmptyHistoryState(hasQuery = state.historyQuery.isNotBlank())
                    }
                } else {
                    groups.forEach { (heading, list) ->
                        item { SectionHeader(text = heading, modifier = Modifier.padding(top = 6.dp)) }
                        items(list, key = { it.id }) { task ->
                            HistoryTaskRow(
                                task = task,
                                selected = task.id == selectedTask?.id,
                                onClick = { viewModel.selectTask(task.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryListPane(
    state: FreefallUiState,
    groups: List<Pair<String, List<TaskRecord>>>,
    selectedId: String?,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FreefallThemeTokens.colors
    LazyColumn(
        modifier = modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(FreefallLocale.text("历史", "History"), style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f))
                if (state.tasks.isNotEmpty()) {
                    TextButton(onClick = onClear) { Text(FreefallLocale.text("清除", "Clear"), color = c.ink2) }
                }
            }
        }
        item { SearchInput(query = state.historyQuery, onQueryChange = onQueryChange) }
        groups.forEach { (heading, list) ->
            item { SectionHeader(text = heading, modifier = Modifier.padding(top = 8.dp)) }
            items(list, key = { it.id }) { task ->
                HistoryTaskRow(task = task, selected = task.id == selectedId, onClick = { onSelect(task.id) })
            }
        }
    }
}

@Composable
private fun SearchInput(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(FreefallLocale.text("搜索任务", "Search tasks")) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.cd_clear_search))
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_search_input"),
    )
}

@Composable
private fun HistoryTaskRow(
    task: TaskRecord,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) c.canopySoft else c.surface,
        border = BorderStroke(if (selected) 1.dp else 0.75.dp, if (selected) c.canopy.copy(alpha = 0.55f) else c.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("history_row_${task.id}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StepGlyph(
                status = when {
                    task.state == "active" -> StepStatus.ACTIVE
                    task.landed -> StepStatus.DONE
                    else -> StepStatus.FAILED
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = FreefallLocale.text(
                        "${timeFmt.format(Date(task.startedAtMs))} · ${InputMode.fromWire(task.mode).title}",
                        "${timeFmt.format(Date(task.startedAtMs))} · ${task.mode}",
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.ink3,
                )
            }
            Text(
                text = formatDurationShort(task.durationSec()),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = c.ink3,
            )
        }
    }
}

@Composable
private fun HistoryDetailPane(
    task: TaskRecord,
    onReplay: () -> Unit,
    onCopyLog: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
    ) {
        item {
            HistoryDetailContent(task = task, onReplay = onReplay, onCopyLog = onCopyLog)
        }
    }
}

@Composable
private fun HistoryDetailContent(
    task: TaskRecord,
    onReplay: () -> Unit,
    onCopyLog: () -> Unit,
) {
    val c = FreefallThemeTokens.colors
    val maxMs = remember(task.steps) { task.steps.maxOfOrNull { it.totalMs }?.coerceAtLeast(1.0) ?: 1.0 }
    val waitedTotal = remember(task.steps) { task.steps.sumOf { it.waitedMs ?: 0.0 } }
    val clockNames = listOf(FreefallLocale.text("查看", "See"), FreefallLocale.text("发送", "Send"), FreefallLocale.text("思考", "Think"), FreefallLocale.text("执行", "Act"), FreefallLocale.text("应用", "App"), FreefallLocale.text("检查", "Check"))
    val clockColors = listOf(c.ink3, c.ink3.copy(alpha = 0.5f), c.canopy, c.canopyHi.copy(alpha = 0.7f), c.sky, c.sky.copy(alpha = 0.5f))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            val meta = buildString {
                append(FreefallLocale.text(
                    "${InputMode.fromWire(task.mode).title} · ${task.steps.size} 个操作 · ",
                    "${task.mode.replaceFirstChar { it.uppercase() }} · ${task.steps.size} actions · ",
                ))
                append(String.format(Locale.US, FreefallLocale.text("%.1f 秒", "%.1f s"), task.durationSec()))
                if (waitedTotal > 0.0) {
                    append(String.format(Locale.US, FreefallLocale.text("，为您等待了 %.1f 秒", ", %.1f s waiting for you"), waitedTotal / 1000.0))
                }
            }
            Text(meta, style = MaterialTheme.typography.labelMedium, color = c.ink2)
        }

        if (task.notes.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(10.dp), color = c.surfaceSunken, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = task.notes.joinToString(" "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.ink2,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Six-clock legend
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            clockNames.forEachIndexed { idx, name ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(clockColors[idx], RoundedCornerShape(2.dp)),
                    )
                    Text(name, style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp), color = c.ink2)
                }
            }
        }

        HorizontalDivider(color = c.hairline)

        task.steps.forEachIndexed { idx, step ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${idx + 1}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = c.ink3,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = step.line,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = c.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = step.text,
                            style = MaterialTheme.typography.labelMedium,
                            color = c.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StepGlyph(status = if (step.ok) StepStatus.DONE else StepStatus.FAILED)
                    Text(
                        text = String.format(Locale.US, FreefallLocale.text("%.2f 秒", "%.2f s"), step.totalMs / 1000.0),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold),
                        color = c.ink,
                    )
                }
                SixClockBar(step = step, maxTotalMs = maxMs)
            }
            if (idx < task.steps.lastIndex) {
                HorizontalDivider(color = c.hairline)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onReplay,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier.testTag("replay_dry_run_button"),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.canopy)
                Spacer(Modifier.width(6.dp))
                Text(FreefallLocale.text("在试运行中重放", "Replay in Dry-run"), color = c.ink)
            }
            OutlinedButton(
                onClick = onCopyLog,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier.testTag("copy_log_button"),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp), tint = c.ink2)
                Spacer(Modifier.width(6.dp))
                Text(FreefallLocale.text("复制日志", "Copy log"), color = c.ink)
            }
        }
    }
}

@Composable
private fun EmptyHistoryState(hasQuery: Boolean) {
    val c = FreefallThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.History, contentDescription = null, tint = c.ink3, modifier = Modifier.size(32.dp))
        Text(
            text = if (hasQuery) FreefallLocale.text("没有符合搜索的任务", "No tasks match your search") else FreefallLocale.text("暂无任务", "No tasks yet"),
            style = MaterialTheme.typography.titleMedium,
            color = c.ink,
        )
        Text(
            text = if (hasQuery) FreefallLocale.text("请清除搜索条件。", "Try clearing the search query.") else FreefallLocale.text("已完成的任务及其六时钟计时将显示在这里。", "Completed tasks and their six-clock timings appear here."),
            style = MaterialTheme.typography.bodyMedium,
            color = c.ink2,
        )
    }
}

private fun groupByDay(tasks: List<TaskRecord>): List<Pair<String, List<TaskRecord>>> {
    val cal = Calendar.getInstance()
    val todayYear = cal.get(Calendar.YEAR)
    val todayDay = cal.get(Calendar.DAY_OF_YEAR)
    val today = mutableListOf<TaskRecord>()
    val yesterday = mutableListOf<TaskRecord>()
    val earlier = mutableListOf<TaskRecord>()

    tasks.forEach { t ->
        cal.timeInMillis = t.startedAtMs
        val y = cal.get(Calendar.YEAR)
        val d = cal.get(Calendar.DAY_OF_YEAR)
        when {
            y == todayYear && d == todayDay -> today.add(t)
            y == todayYear && d == todayDay - 1 -> yesterday.add(t)
            else -> earlier.add(t)
        }
    }
    return listOf(FreefallLocale.text("今天", "Today") to today, FreefallLocale.text("昨天", "Yesterday") to yesterday, FreefallLocale.text("更早", "Earlier") to earlier).filter { it.second.isNotEmpty() }
}
