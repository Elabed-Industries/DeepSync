package io.droyagent.app.agent;

import android.content.Context;
import io.droyagent.app.NativeLocale;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Multi-step OpenAI-compatible ReAct agent loop with live streaming step snapshots,
 * HITL approval requests with step previews, schema-3 masked traces, offline local-tool
 * routing (including element tap/type), and CRUD macro replay via {@link AgentMacroStore}.
 */
public final class ReActAgentEngine {
    public static final class RunResult {
        public final String runId;
        public final String answer;
        public final String mode;
        public final boolean ok;
        public final JSONArray trace;

        RunResult(String runId, String answer, String mode, boolean ok, JSONArray trace) {
            this.runId = runId;
            this.answer = answer;
            this.mode = mode;
            this.ok = ok;
            this.trace = trace;
        }

        public JSONObject toJson() throws JSONException {
            return new JSONObject()
                .put("runId", runId)
                .put("answer", answer)
                .put("mode", mode)
                .put("ok", ok)
                .put("finished", true)
                .put("status", ok ? "completed" : "failed")
                .put("steps", trace);
        }

        public String formattedSummary(boolean zh) {
            if (trace == null || trace.length() == 0) return answer;
            StringBuilder sb = new StringBuilder(answer);
            sb.append("\n\n").append(zh ? "工具轨迹：" : "Tool trace:");
            for (int i = 0; i < trace.length(); i++) {
                JSONObject step = trace.optJSONObject(i);
                if (step == null) continue;
                String tool = step.optString("toolName");
                boolean okStep = step.optBoolean("ok", false);
                sb.append("\n• ").append(step.optInt("step", i + 1)).append(". ")
                    .append(tool).append(okStep ? " ✓" : " ✗");
            }
            return sb.toString();
        }
    }

    private static final class LiveRun {
        final String runId;
        final String goal;
        final String createdAt = Instant.now().toString();
        final JSONArray steps = new JSONArray();
        volatile String mode = "running";
        volatile String status = "running";
        volatile String answer = "";
        volatile boolean ok = false;
        volatile boolean finished = false;
        volatile boolean cancelRequested = false;
        volatile String pendingDecisionId = null;

        LiveRun(String runId, String goal) {
            this.runId = runId;
            this.goal = AgentToolRegistry.maskText(goal);
        }

        synchronized JSONObject upsertStep(int stepNum, String toolName, JSONObject maskedArgs,
                                           String status, String summary, Boolean approved,
                                           Boolean ok, JSONObject obs, String startedAt, String finishedAt) {
            try {
                JSONObject existing = null;
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject item = steps.optJSONObject(i);
                    if (item != null && item.optInt("step") == stepNum && toolName.equals(item.optString("toolName"))) {
                        existing = item;
                        break;
                    }
                }
                if (existing == null) {
                    existing = new JSONObject();
                    steps.put(existing);
                }
                existing.put("schemaVersion", 3)
                    .put("step", stepNum)
                    .put("toolName", toolName)
                    .put("targetSummary", summary)
                    .put("arguments", maskedArgs)
                    .put("status", status)
                    .put("startedAt", startedAt);
                if (approved != null) existing.put("approved", approved);
                if (ok != null) existing.put("ok", ok);
                if (obs != null) existing.put("observation", obs);
                if (finishedAt != null) existing.put("finishedAt", finishedAt);
                return existing;
            } catch (JSONException ignored) {
                return new JSONObject();
            }
        }

        synchronized JSONObject snapshot() throws JSONException {
            return new JSONObject()
                .put("runId", runId)
                .put("goal", goal)
                .put("mode", mode)
                .put("status", status)
                .put("answer", answer)
                .put("ok", ok)
                .put("finished", finished)
                .put("pendingDecisionId", pendingDecisionId != null ? pendingDecisionId : JSONObject.NULL)
                .put("createdAt", createdAt)
                .put("steps", new JSONArray(steps.toString()));
        }
    }

    private static final class PendingDecision {
        final String id;
        final String runId;
        final int step;
        final int maxSteps;
        final String toolName;
        final String targetSummary;
        final String description;
        final JSONObject maskedArgs;
        final String createdAt;
        final String expiresAt;
        final CountDownLatch latch = new CountDownLatch(1);
        volatile boolean approved = false;
        volatile boolean answered = false;

        PendingDecision(String id, String runId, int step, int maxSteps, String toolName,
                        String targetSummary, String description, JSONObject maskedArgs) {
            this.id = id;
            this.runId = runId;
            this.step = step;
            this.maxSteps = maxSteps;
            this.toolName = toolName;
            this.targetSummary = targetSummary;
            this.description = description;
            this.maskedArgs = maskedArgs;
            Instant now = Instant.now();
            this.createdAt = now.toString();
            this.expiresAt = now.plusSeconds(APPROVAL_TIMEOUT_SECONDS).toString();
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject()
                .put("id", id)
                .put("runId", runId)
                .put("step", step)
                .put("maxSteps", maxSteps)
                .put("kind", "agent_tool_approval")
                .put("title", toolName)
                .put("toolName", toolName)
                .put("targetSummary", targetSummary)
                .put("description", description)
                .put("arguments", maskedArgs)
                .put("createdAt", createdAt)
                .put("expiresAt", expiresAt);
        }
    }

    private static final String RUNS_FILE = "agent-runs.json";
    private static final int MAX_STORED_RUNS = 40;
    private static final long APPROVAL_TIMEOUT_SECONDS = 90L;

    private static final Pattern CALC_PATTERN = Pattern.compile("(?i)(?:calc|calculate|compute|math|计算|算一下)\\s*[:：]?\\s*(.+)");
    private static final Pattern REMEMBER_PATTERN = Pattern.compile("(?i)(?:remember|save memory|记住|保存记忆)\\s*[:：]?\\s*([^=：:]+?)\\s*(?:=|为|是|:|：)\\s*(.+)");
    private static final Pattern RECALL_PATTERN = Pattern.compile("(?i)(?:recall|search memory|查找记忆|回忆|搜索记忆)\\s*[:：]?\\s*(.*)");
    private static final Pattern TAP_ELEM_PATTERN = Pattern.compile("(?i)(?:tap|click|点击)\\s+[\"'“”]?([^\"'“”]+)[\"'“”]?");
    private static final Pattern WAIT_ELEM_PATTERN = Pattern.compile("(?i)(?:wait(?:\\s+for)?|等待)\\s+[\"'“”]?([^\"'“”]+)[\"'“”]?");
    private static final Pattern TYPE_ELEM_PATTERN = Pattern.compile("(?i)(?:type|enter)\\s+[\"'“”]([^\"'“”]+)[\"'“”]\\s+(?:in|into)\\s+[\"'“”]([^\"'“”]+)[\"'“”]");
    private static final Pattern TYPE_ELEM_ZH_PATTERN = Pattern.compile("(?:在)\\s*[\"'“”]?([^\"'“”输入]+?)[\"'“”]?\\s*(?:输入)\\s*[\"'“”]?([^\"'“”]+)[\"'“”]?");

    private final File runsFile;
    private final AgentToolRegistry registry;
    private final AgentConfigStore configStore;
    private final AgentMacroStore macroStore;
    private final Object fileLock = new Object();
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, PendingDecision> pendingDecisions = new ConcurrentHashMap<>();
    private final Map<String, LiveRun> liveRuns = new ConcurrentHashMap<>();
    private volatile String latestRunId = null;

    public ReActAgentEngine(Context context, AgentToolRegistry registry, AgentConfigStore configStore) {
        this.runsFile = new File(context.getApplicationContext().getFilesDir(), RUNS_FILE);
        this.registry = registry;
        this.configStore = configStore;
        this.macroStore = new AgentMacroStore(context);
    }

    public AgentMacroStore macros() {
        return macroStore;
    }

    public JSONArray pendingDecisionsJson() throws JSONException {
        JSONArray arr = new JSONArray();
        for (PendingDecision d : pendingDecisions.values()) {
            if (!d.answered) arr.put(d.toJson());
        }
        return arr;
    }

    public boolean answerDecision(String id, boolean allow) {
        PendingDecision d = pendingDecisions.get(id);
        if (d == null) return false;
        d.approved = allow;
        d.answered = true;
        d.latch.countDown();
        return true;
    }

    public JSONObject startAsyncRun(String goal, String companionName, JSONObject providerConfig, boolean allowInteractiveApproval)
            throws JSONException {
        String runId = "run-" + UUID.randomUUID().toString().substring(0, 8);
        LiveRun live = new LiveRun(runId, goal == null ? "" : goal.trim());
        registerLiveRun(live);
        executor.execute(() -> executeRunInternal(live, companionName, providerConfig, allowInteractiveApproval));
        return live.snapshot();
    }

    public JSONObject startAsyncReplay(String macroId, boolean allowInteractiveApproval) throws JSONException {
        JSONObject macro = macroStore.find(macroId);
        String runId = "replay-" + UUID.randomUUID().toString().substring(0, 8);
        String goal = macro != null ? "macro:" + macro.optString("name") : "macro:" + macroId;
        LiveRun live = new LiveRun(runId, goal);
        live.mode = "macro_replay";
        registerLiveRun(live);
        executor.execute(() -> executeReplayInternal(live, macro, allowInteractiveApproval));
        return live.snapshot();
    }

    public JSONObject getLiveRunSnapshot(String runId) throws JSONException {
        String id = (runId == null || runId.isEmpty()) ? latestRunId : runId;
        if (id == null) return null;
        LiveRun live = liveRuns.get(id);
        return live != null ? live.snapshot() : null;
    }

    public JSONObject getActiveRunSnapshot() throws JSONException {
        for (LiveRun live : liveRuns.values()) {
            if (!live.finished) return live.snapshot();
        }
        return null;
    }

    public boolean cancelRun(String runId) {
        LiveRun target = (runId == null || runId.isEmpty()) ? findActiveRun() : liveRuns.get(runId);
        if (target == null || target.finished) return false;
        target.cancelRequested = true;
        target.status = "cancelling";
        String decId = target.pendingDecisionId;
        if (decId != null) {
            answerDecision(decId, false);
        }
        return true;
    }

    private LiveRun findActiveRun() {
        for (LiveRun live : liveRuns.values()) {
            if (!live.finished) return live;
        }
        return null;
    }

    public RunResult run(String goal, String companionName, JSONObject providerConfig, boolean allowInteractiveApproval) {
        String runId = "run-" + UUID.randomUUID().toString().substring(0, 8);
        LiveRun live = new LiveRun(runId, goal == null ? "" : goal.trim());
        registerLiveRun(live);
        return executeRunInternal(live, companionName, providerConfig, allowInteractiveApproval);
    }

    public RunResult replayMacro(String macroId, boolean allowInteractiveApproval) {
        JSONObject macro = macroStore.find(macroId);
        String runId = "replay-" + UUID.randomUUID().toString().substring(0, 8);
        LiveRun live = new LiveRun(runId, macro != null ? "macro:" + macro.optString("name") : "macro:" + macroId);
        live.mode = "macro_replay";
        registerLiveRun(live);
        return executeReplayInternal(live, macro, allowInteractiveApproval);
    }

    private void registerLiveRun(LiveRun live) {
        liveRuns.put(live.runId, live);
        latestRunId = live.runId;
        if (liveRuns.size() > 20) {
            for (Map.Entry<String, LiveRun> e : liveRuns.entrySet()) {
                if (e.getValue().finished && !e.getKey().equals(latestRunId)) {
                    liveRuns.remove(e.getKey());
                    if (liveRuns.size() <= 15) break;
                }
            }
        }
    }

    private RunResult executeRunInternal(LiveRun live, String companionName, JSONObject providerConfig,
                                         boolean allowInteractiveApproval) {
        boolean zh = "zh".equals(NativeLocale.active());
        if (live.goal.isEmpty()) {
            return finishLive(live, "empty", false, NativeLocale.text("请输入任务内容。", "Please enter a task."), false);
        }
        if (configStore.isAgentModeEnabled() && hasLiveProvider(providerConfig)) {
            try {
                live.mode = "react_llm";
                RunResult llm = runOpenAiReAct(live, companionName, providerConfig, zh, allowInteractiveApproval);
                return finishLive(live, llm.mode, llm.ok, llm.answer, true);
            } catch (Exception e) {
                String msg = NativeLocale.text(
                    "模型请求失败：" + AgentToolRegistry.maskText(e.getMessage()),
                    "Model request failed: " + AgentToolRegistry.maskText(e.getMessage()));
                return finishLive(live, "llm_error", false, msg, true);
            }
        }
        RunResult local = runLocalDeterministic(live, companionName, zh, allowInteractiveApproval);
        return finishLive(live, local.mode, local.ok, local.answer, true);
    }

    private RunResult executeReplayInternal(LiveRun live, JSONObject macro, boolean allowInteractiveApproval) {
        if (macro == null) {
            return finishLive(live, "macro_replay", false, NativeLocale.text("未找到指定宏。", "Macro not found."), false);
        }
        JSONArray steps = macro.optJSONArray("steps");
        int total = steps != null ? steps.length() : 0;
        boolean allOk = true;
        if (steps != null) {
            for (int i = 0; i < steps.length(); i++) {
                if (live.cancelRequested) {
                    return finishLive(live, "cancelled", false,
                        NativeLocale.text("已停止执行。", "Run stopped by user."), true);
                }
                JSONObject s = steps.optJSONObject(i);
                if (s == null) continue;
                String tool = s.optString("toolName");
                JSONObject args = s.optJSONObject("arguments");
                JSONObject obs = executeWithGate(live, i + 1, total, tool, args != null ? args : new JSONObject(), allowInteractiveApproval);
                if (live.cancelRequested) {
                    return finishLive(live, "cancelled", false,
                        NativeLocale.text("已停止执行。", "Run stopped by user."), true);
                }
                if (!obs.optBoolean("ok", false)) {
                    allOk = false;
                    break;
                }
            }
        }
        String msg = allOk
            ? NativeLocale.text("宏回放完成（无需模型调用）。", "Macro replay completed (no LLM call).")
            : NativeLocale.text("宏回放中断：某一步骤失败或被拒绝。", "Macro replay stopped: a step failed or was denied.");
        return finishLive(live, "macro_replay", allOk, msg, true);
    }

    private RunResult finishLive(LiveRun live, String mode, boolean ok, String answer, boolean persist) {
        live.mode = mode;
        live.ok = ok;
        live.answer = AgentToolRegistry.maskText(answer);
        live.status = ok ? "completed" : "failed";
        live.pendingDecisionId = null;
        live.finished = true;
        if (persist) {
            persistRun(live.runId, live.goal, mode, ok, live.answer, live.steps);
        }
        return new RunResult(live.runId, live.answer, mode, ok, live.steps);
    }

    private RunResult runOpenAiReAct(LiveRun live, String companionName, JSONObject provider,
                                     boolean zh, boolean allowInteractiveApproval) throws Exception {
        String baseUrl = provider.optString("baseURL", "").replaceAll("/+$", "");
        String apiKey = provider.optString("apiKey", "");
        String model = provider.optString("model", "");
        String endpoint = baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        int maxSteps = configStore.getMaxSteps();

        String sysPrompt = zh
            ? "你是 " + companionName + "，一个严谨高效的 Android 智能体。默认使用中文回答。优先使用 portal_tap_element 和 portal_type_element 按文字/描述/资源 ID 操作界面，避免脆弱像素坐标。"
            : "You are " + companionName + ", a careful Android agent. Reply in English by default. Prefer portal_tap_element and portal_type_element by text, description, or resource ID instead of brittle raw coordinates.";

        JSONArray messages = new JSONArray()
            .put(new JSONObject().put("role", "system").put("content", sysPrompt))
            .put(new JSONObject().put("role", "user").put("content", live.goal));
        JSONArray tools = registry.openAiToolsArray(zh);

        for (int step = 1; step <= maxSteps; step++) {
            if (live.cancelRequested) {
                return new RunResult(live.runId,
                    NativeLocale.text("已停止执行。", "Run stopped by user."),
                    "cancelled", false, live.steps);
            }
            JSONObject payload = new JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("tools", tools)
                .put("tool_choice", "auto");

            JSONObject resp = postJson(endpoint, apiKey, payload);
            if (live.cancelRequested) {
                return new RunResult(live.runId,
                    NativeLocale.text("已停止执行。", "Run stopped by user."),
                    "cancelled", false, live.steps);
            }
            JSONObject msg = resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message");
            JSONArray toolCalls = msg.optJSONArray("tool_calls");
            if (toolCalls == null || toolCalls.length() == 0) {
                String content = msg.optString("content", "").trim();
                return new RunResult(live.runId, content.isEmpty() ? (zh ? "已完成。" : "Done.") : content, "react_llm", true, live.steps);
            }
            messages.put(msg);
            for (int i = 0; i < toolCalls.length(); i++) {
                if (live.cancelRequested) {
                    return new RunResult(live.runId,
                        NativeLocale.text("已停止执行。", "Run stopped by user."),
                        "cancelled", false, live.steps);
                }
                JSONObject call = toolCalls.getJSONObject(i);
                String callId = call.optString("id", "call-" + step + "-" + i);
                JSONObject fn = call.getJSONObject("function");
                JSONObject obs = executeWithGate(live, step, maxSteps, fn.getString("name"),
                    parseArgs(fn.optString("arguments", "{}")), allowInteractiveApproval);
                messages.put(new JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", callId)
                    .put("content", obs.toString()));
            }
        }
        return new RunResult(live.runId,
            NativeLocale.text("已达到最大推理步数上限（" + maxSteps + "），已停止执行。",
                "Reached maximum reasoning step limit (" + maxSteps + "); execution stopped."),
            "react_max_steps", false, live.steps);
    }

    private RunResult runLocalDeterministic(LiveRun live, String companionName, boolean zh, boolean allowInteractiveApproval) {
        String goal = live.goal;
        String lower = goal.toLowerCase();

        Matcher calc = CALC_PATTERN.matcher(goal);
        if (calc.matches()) {
            JSONObject obs = executeWithGate(live, 1, 1, "calculate", safeJson("expression", calc.group(1).trim()), allowInteractiveApproval);
            String answer = obs.optBoolean("ok")
                ? (zh ? "计算结果：" : "Result: ") + obs.optJSONObject("data").optString("result")
                : obs.optString("message", "Calculation failed");
            return new RunResult(live.runId, answer, "local_tool", obs.optBoolean("ok"), live.steps);
        }

        if (lower.contains("time") || lower.contains("date") || lower.contains("几点") || lower.contains("时间") || lower.contains("日期")) {
            JSONObject obs = executeWithGate(live, 1, 1, "get_current_time", new JSONObject(), allowInteractiveApproval);
            String local = obs.optJSONObject("data") != null ? obs.optJSONObject("data").optString("local") : "";
            return new RunResult(live.runId, (zh ? "当前时间：" : "Current time: ") + local, "local_tool", true, live.steps);
        }

        Matcher rem = REMEMBER_PATTERN.matcher(goal);
        if (rem.matches()) {
            JSONObject obs = executeWithGate(live, 1, 1, "memory_save",
                safeJson("key", rem.group(1).trim(), "value", rem.group(2).trim()), allowInteractiveApproval);
            return new RunResult(live.runId, obs.optBoolean("ok")
                ? NativeLocale.text("已保存到本地记忆库。", "Saved to local SQLite memory.")
                : obs.optString("message", "Memory save failed"), "local_tool", obs.optBoolean("ok"), live.steps);
        }

        Matcher rec = RECALL_PATTERN.matcher(goal);
        if (rec.matches()) {
            JSONObject obs = executeWithGate(live, 1, 1, "memory_search",
                safeJson("query", rec.group(1).trim()), allowInteractiveApproval);
            JSONObject data = obs.optJSONObject("data");
            int count = data != null ? data.optInt("count", 0) : 0;
            return new RunResult(live.runId, count == 0
                ? NativeLocale.text("未找到匹配的记忆。", "No matching memories found.")
                : formatMemories(data.optJSONArray("items"), zh), "local_tool", true, live.steps);
        }

        Matcher typeEn = TYPE_ELEM_PATTERN.matcher(goal);
        if (typeEn.matches()) {
            JSONObject args = safeJson("text", typeEn.group(1).trim(), "query", typeEn.group(2).trim(), "clear", false);
            JSONObject obs = executeWithGate(live, 1, 1, "portal_type_element", args, allowInteractiveApproval);
            return new RunResult(live.runId, obs.optBoolean("ok")
                ? NativeLocale.text("已输入文本。", "Text entered into element.")
                : obs.optString("message", "Type action failed"), "local_tool", obs.optBoolean("ok"), live.steps);
        }

        Matcher typeZh = TYPE_ELEM_ZH_PATTERN.matcher(goal);
        if (typeZh.matches()) {
            JSONObject args = safeJson("query", typeZh.group(1).trim(), "text", typeZh.group(2).trim(), "clear", false);
            JSONObject obs = executeWithGate(live, 1, 1, "portal_type_element", args, allowInteractiveApproval);
            return new RunResult(live.runId, obs.optBoolean("ok")
                ? NativeLocale.text("已输入文本。", "Text entered into element.")
                : obs.optString("message", "Type action failed"), "local_tool", obs.optBoolean("ok"), live.steps);
        }

        Matcher waitEl = WAIT_ELEM_PATTERN.matcher(goal);
        if (waitEl.matches()) {
            JSONObject args = safeJson("text", waitEl.group(1).trim(), "timeoutMs", 8000, "pollIntervalMs", 400);
            JSONObject obs = executeWithGate(live, 1, 1, "portal_wait_for_element", args, allowInteractiveApproval);
            return new RunResult(live.runId, obs.optBoolean("ok")
                ? NativeLocale.text("已找到元素：" + waitEl.group(1).trim(), "Found element: " + waitEl.group(1).trim())
                : obs.optString("message", "Element wait timed out"), "local_tool", obs.optBoolean("ok"), live.steps);
        }

        Matcher tapEl = TAP_ELEM_PATTERN.matcher(goal);
        if (tapEl.matches()) {
            JSONObject args = safeJson("text", tapEl.group(1).trim());
            JSONObject obs = executeWithGate(live, 1, 1, "portal_tap_element", args, allowInteractiveApproval);
            return new RunResult(live.runId, obs.optBoolean("ok")
                ? NativeLocale.text("已点击元素：" + tapEl.group(1).trim(), "Tapped element: " + tapEl.group(1).trim())
                : obs.optString("message", "Tap action failed"), "local_tool", obs.optBoolean("ok"), live.steps);
        }

        if (lower.contains("list apps") || lower.contains("installed apps") || lower.contains("已安装应用") || lower.contains("应用列表")) {
            JSONObject obs = executeWithGate(live, 1, 1, "list_installed_apps", safeJson("limit", 15), allowInteractiveApproval);
            int count = obs.optJSONObject("data") != null ? obs.optJSONObject("data").optInt("count", 0) : 0;
            return new RunResult(live.runId,
                NativeLocale.text("已列出 " + count + " 个可启动应用。", "Found " + count + " launchable apps."), "local_tool", true, live.steps);
        }

        if (lower.contains("portal") && (lower.contains("ping") || lower.contains("status") || lower.contains("状态"))) {
            JSONObject obs = executeWithGate(live, 1, 1, "portal_ping", new JSONObject(), allowInteractiveApproval);
            return new RunResult(live.runId, obs.toString(), "local_tool", obs.optBoolean("ok"), live.steps);
        }

        return new RunResult(live.runId, NativeLocale.text(
            "我是 " + companionName + "。未配置模型密钥时也可直接测试「计算 12*8」、「当前时间」、「记住 城市=上海」、「查找记忆」、「点击 设置」、「在 搜索 输入 hello」、「应用列表」或「portal ping」。",
            "I'm " + companionName + ". Without a model key you can try 'calculate 12*8', 'current time', 'remember city=Boston', 'recall memory', 'tap Settings', 'type \"hello\" in \"Search\"', 'list apps', or 'portal ping'."),
            "local_hint", true, live.steps);
    }

    private JSONObject executeWithGate(LiveRun live, int step, int maxSteps, String toolName,
                                       JSONObject args, boolean allowInteractiveApproval) {
        String startedAt = Instant.now().toString();
        JSONObject maskedArgs = AgentToolRegistry.maskSecrets(args);
        AgentToolRegistry.ToolSpec spec = registry.getSpec(toolName);
        boolean zh = "zh".equals(NativeLocale.active());
        String summary = summarizeTarget(toolName, maskedArgs, zh);
        String desc = spec != null ? (zh ? spec.descriptionZh : spec.descriptionEn) : toolName;
        boolean approved = true;
        JSONObject result;

        live.upsertStep(step, toolName, maskedArgs, "running", summary, null, null, null, startedAt, null);

        if (spec != null && spec.requiresApproval && configStore.isRequireApproval()) {
            if (!allowInteractiveApproval) {
                approved = false;
            } else {
                live.status = "waiting_approval";
                live.upsertStep(step, toolName, maskedArgs, "waiting_approval", summary, null, null, null, startedAt, null);
                approved = requestApproval(live, step, maxSteps, toolName, summary, desc, maskedArgs);
                live.status = "running";
            }
            if (!approved) {
                result = safeJson("ok", false, "error", "approval_denied",
                    "message", NativeLocale.text("操作未获人工审批，已拒绝执行。", "Action denied or timed out waiting for approval."));
                live.upsertStep(step, toolName, maskedArgs, "denied", summary, false, false,
                    AgentToolRegistry.maskSecrets(result), startedAt, Instant.now().toString());
                return result;
            }
        }

        result = registry.executeWithCancel(toolName, args, () -> live.cancelRequested);
        boolean okStep = result.optBoolean("ok", false);
        String finalStatus = live.cancelRequested ? "denied" : (okStep ? "done" : "failed");
        live.upsertStep(step, toolName, maskedArgs, finalStatus, summary, approved, okStep,
            AgentToolRegistry.maskSecrets(result), startedAt, Instant.now().toString());
        return result;
    }

    private boolean requestApproval(LiveRun live, int step, int maxSteps, String toolName,
                                    String summary, String desc, JSONObject maskedArgs) {
        String id = "dec-" + UUID.randomUUID().toString().substring(0, 8);
        PendingDecision decision = new PendingDecision(id, live.runId, step, maxSteps, toolName, summary, desc, maskedArgs);
        pendingDecisions.put(id, decision);
        live.pendingDecisionId = id;
        try {
            boolean signaled = decision.latch.await(APPROVAL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return signaled && decision.approved;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            live.pendingDecisionId = null;
            pendingDecisions.remove(id);
        }
    }

    private static String summarizeTarget(String toolName, JSONObject args, boolean zh) {
        if (args == null) return toolName;
        switch (toolName) {
            case "portal_wait_for_element": {
                String t = args.optString("text", args.optString("query", args.optString("resourceId", "")));
                return (zh ? "等待元素：" : "Wait for element: ") + t;
            }
            case "portal_tap_element": {
                String t = args.optString("text", args.optString("query", args.optString("resourceId", "")));
                return (zh ? "点击元素：" : "Tap element: ") + t;
            }
            case "portal_type_element": {
                String q = args.optString("query", args.optString("resourceId", zh ? "输入框" : "field"));
                return (zh ? "输入到 " : "Type into ") + q + " (" + args.optString("text", "").length() + " chars)";
            }
            case "portal_tap":
                return (zh ? "点击坐标 (" : "Tap (") + args.optInt("x") + ", " + args.optInt("y") + ")";
            case "portal_swipe":
                return (zh ? "滑动 " : "Swipe ") + "(" + args.optInt("startX") + "," + args.optInt("startY")
                    + ") → (" + args.optInt("endX") + "," + args.optInt("endY") + ")";
            case "portal_input_text":
                return (zh ? "输入文本（" : "Input text (") + args.optString("text", "").length() + " chars)";
            case "portal_start_app":
                return (zh ? "启动应用：" : "Launch app: ") + args.optString("packageName");
            case "portal_global_action":
                return (zh ? "系统动作：" : "Global action: ") + args.optString("action");
            default:
                return toolName;
        }
    }

    public JSONArray listRuns() {
        synchronized (fileLock) { return readJsonArray(runsFile); }
    }

    public JSONArray listMacros() { return macroStore.list(); }

    public JSONObject saveMacro(String name, JSONArray steps) throws JSONException { return macroStore.create(name, steps); }

    public JSONObject updateMacro(String macroId, String name, JSONArray steps) throws JSONException {
        return macroStore.update(macroId, name, steps);
    }

    public boolean deleteMacro(String macroId) { return macroStore.delete(macroId); }

    private void persistRun(String runId, String goal, String mode, boolean ok, String answer, JSONArray trace) {
        try {
            JSONObject entry = new JSONObject()
                .put("schemaVersion", 3)
                .put("runId", runId)
                .put("goal", AgentToolRegistry.maskText(goal))
                .put("mode", mode)
                .put("ok", ok)
                .put("answer", AgentToolRegistry.maskText(answer))
                .put("steps", new JSONArray(trace.toString()))
                .put("createdAt", Instant.now().toString());
            synchronized (fileLock) {
                JSONArray runs = readJsonArray(runsFile);
                JSONArray next = new JSONArray().put(entry);
                for (int i = 0; i < runs.length() && next.length() < MAX_STORED_RUNS; i++) next.put(runs.optJSONObject(i));
                writeJsonArray(runsFile, next);
            }
        } catch (JSONException ignored) { }
    }

    private JSONObject postJson(String endpoint, String apiKey, JSONObject payload) throws IOException, JSONException {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.getOutputStream().write(payload.toString().getBytes(StandardCharsets.UTF_8));
        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (stream != null) {
            byte[] buf = new byte[4096];
            int read;
            while ((read = stream.read(buf)) != -1) out.write(buf, 0, read);
            stream.close();
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        return new JSONObject(text);
    }

    private static boolean hasLiveProvider(JSONObject p) {
        return p != null && !p.optString("apiKey").isEmpty() && !p.optString("baseURL").isEmpty() && !p.optString("model").isEmpty();
    }

    private static JSONObject parseArgs(String raw) {
        try { return (raw == null || raw.trim().isEmpty()) ? new JSONObject() : new JSONObject(raw); }
        catch (JSONException e) { return new JSONObject(); }
    }

    private static String formatMemories(JSONArray items, boolean zh) {
        if (items == null) return "";
        StringBuilder sb = new StringBuilder(zh ? "找到记忆：" : "Saved memories:");
        for (int i = 0; i < Math.min(items.length(), 8); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row != null) sb.append("\n• ").append(row.optString("key")).append(": ").append(row.optString("value"));
        }
        return sb.toString();
    }

    private static JSONObject safeJson(Object... kv) {
        JSONObject obj = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            try { obj.put(String.valueOf(kv[i]), kv[i + 1]); } catch (JSONException ignored) { }
        }
        return obj;
    }

    private static JSONArray readJsonArray(File file) {
        if (!file.isFile()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new JSONArray(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception ignored) { return new JSONArray(); }
    }

    private static void writeJsonArray(File file, JSONArray array) {
        try {
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(array.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(array.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (IOException ignored) { }
    }
}
