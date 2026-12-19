package io.droyagent.app.agent;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import io.droyagent.androiduse.PortalAccessibilityBridge;
import io.droyagent.app.automation.CodeRunner;
import io.droyagent.app.automation.GoogleSearchScraper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * OpenAI-compatible tool registry combining safe local tools (math, time, SQLite memory,
 * installed app inventory) with DroidRun Portal HTTP & native Accessibility fallbacks.
 * Device-mutating actions declare requiresApproval = true for HITL enforcement.
 */
public final class AgentToolRegistry {
    public static final class ToolSpec {
        public final String name;
        public final String category;
        public final String descriptionZh;
        public final String descriptionEn;
        public final boolean requiresApproval;
        public final JSONObject parametersSchema;

        ToolSpec(String name, String category, String descriptionZh, String descriptionEn,
                 boolean requiresApproval, JSONObject parametersSchema) {
            this.name = name;
            this.category = category;
            this.descriptionZh = descriptionZh;
            this.descriptionEn = descriptionEn;
            this.requiresApproval = requiresApproval;
            this.parametersSchema = parametersSchema;
        }

        public JSONObject toOpenAiSchema(boolean zh) throws JSONException {
            return new JSONObject()
                .put("type", "function")
                .put("function", new JSONObject()
                    .put("name", name)
                    .put("description", zh ? descriptionZh : descriptionEn)
                    .put("parameters", parametersSchema));
        }

        public JSONObject toMetadataJson(boolean zh) throws JSONException {
            return new JSONObject()
                .put("name", name)
                .put("category", category)
                .put("description", zh ? descriptionZh : descriptionEn)
                .put("descriptionZh", descriptionZh)
                .put("descriptionEn", descriptionEn)
                .put("requiresApproval", requiresApproval);
        }
    }

    private static final Set<String> SECRET_KEYS = Set.of(
        "password", "passwd", "secret", "token", "apikey", "api_key",
        "authorization", "credential", "pin", "otp", "passcode", "cookie"
    );
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern SK_PATTERN = Pattern.compile("\\bsk-[A-Za-z0-9_-]{12,}\\b");

    private final Context context;
    private final AgentMemoryStore memoryStore;
    private final AgentConfigStore configStore;
    private final Map<String, ToolSpec> specs = new LinkedHashMap<>();

    public AgentToolRegistry(Context context, AgentMemoryStore memoryStore, AgentConfigStore configStore) {
        this.context = context.getApplicationContext();
        this.memoryStore = memoryStore;
        this.configStore = configStore;
        registerBuiltIns();
    }

    private void registerBuiltIns() {
        try {
            register(new ToolSpec("calculate", "local",
                "使用安全递归下降解析器计算数学表达式（不支持任意代码执行）。",
                "Evaluate an arithmetic expression safely using a bounded AST parser (no eval).",
                false,
                schema(new JSONObject().put("expression", prop("string", "Arithmetic expression, e.g. sqrt(144) + 12 * 3")), "expression")));

            register(new ToolSpec("get_current_time", "local",
                "获取当前设备日期、时间和时区。",
                "Return the current device date, time, ISO timestamp, and timezone.",
                false,
                schema(new JSONObject())));

            register(new ToolSpec("memory_save", "memory",
                "将键值对保存到本地 SQLite WAL 持久记忆库。",
                "Save a key-value fact into the persistent local SQLite WAL memory store.",
                false,
                schema(new JSONObject()
                    .put("key", prop("string", "Short descriptive memory key"))
                    .put("value", prop("string", "Value to remember"))
                    .put("kind", prop("string", "Optional kind: fact, preference, decision, task_summary")),
                    "key", "value")));

            register(new ToolSpec("memory_search", "memory",
                "在本地 SQLite 记忆库中搜索相关条目。",
                "Search saved entries in the local SQLite memory store.",
                false,
                schema(new JSONObject()
                    .put("query", prop("string", "Keyword to search; empty lists recent memories"))
                    .put("limit", prop("integer", "Max results (1-50)")))));

            register(new ToolSpec("memory_delete", "memory",
                "从本地记忆库删除指定键。",
                "Delete a saved memory entry by key.",
                false,
                schema(new JSONObject().put("key", prop("string", "Exact key to delete")), "key")));

            register(new ToolSpec("list_installed_apps", "device",
                "列出设备上的已安装应用包名和名称（支持按关键词过滤）。",
                "List installed Android apps with package names and labels, optionally filtered.",
                false,
                schema(new JSONObject()
                    .put("filter", prop("string", "Optional case-insensitive filter"))
                    .put("limit", prop("integer", "Max items (1-100)")))));

            register(new ToolSpec("portal_ping", "portal",
                "探测 DroidRun Portal（外部 HTTP 服务或本地无障碍桥接）的连通状态。",
                "Check DroidRun Portal connectivity (remote HTTP endpoint or local accessibility bridge).",
                false,
                schema(new JSONObject())));

            register(new ToolSpec("portal_get_state", "portal",
                "获取当前屏幕的无障碍 UI 状态与前景应用包名。",
                "Fetch the current foreground app and accessibility UI tree state.",
                false,
                schema(new JSONObject().put("full", prop("boolean", "Include extra node attributes")))));

            register(new ToolSpec("portal_get_packages", "portal",
                "通过 Portal 或本地 PackageManager 获取可启动应用列表。",
                "Fetch launchable app packages from DroidRun Portal or local PackageManager.",
                false,
                schema(new JSONObject())));

            register(new ToolSpec("portal_wait_for_element", "portal",
                "轮询等待指定文字、描述或资源 ID 的界面元素出现（支持超时与取消）。",
                "Wait and retry until a UI element matching text, description, or resource ID appears (with timeout and cancel support).",
                false,
                schema(new JSONObject()
                    .put("text", prop("string", "Visible text, content description, or hint to wait for"))
                    .put("resourceId", prop("string", "Optional Android view resource ID"))
                    .put("exact", prop("boolean", "Require exact case-insensitive match"))
                    .put("timeoutMs", prop("integer", "Max wait time in ms (500-30000, default 8000)"))
                    .put("pollIntervalMs", prop("integer", "Retry interval in ms (150-2000, default 400)")))));

            register(new ToolSpec("portal_tap_element", "portal_action",
                "按文字、无障碍描述或资源 ID 点击界面元素（需人工审批）。",
                "Tap a visible UI element by text, content description, or resource ID (requires approval).",
                true,
                schema(new JSONObject()
                    .put("text", prop("string", "Visible text, content description, or hint to match"))
                    .put("resourceId", prop("string", "Optional Android view resource ID to match"))
                    .put("exact", prop("boolean", "Require exact case-insensitive match"))
                    .put("index", prop("integer", "Zero-based match index when multiple nodes match")))));

            register(new ToolSpec("portal_type_element", "portal_action",
                "按文字、无障碍描述或资源 ID 定位输入框并输入文本（需人工审批）。",
                "Type text into a UI element matched by text, content description, or resource ID (requires approval).",
                true,
                schema(new JSONObject()
                    .put("text", prop("string", "Text to enter"))
                    .put("query", prop("string", "Target field label, hint, or content description"))
                    .put("resourceId", prop("string", "Optional Android view resource ID"))
                    .put("exact", prop("boolean", "Require exact match"))
                    .put("clear", prop("boolean", "Replace existing text before typing"))
                    .put("index", prop("integer", "Zero-based match index")),
                    "text")));

            register(new ToolSpec("portal_tap", "portal_action",
                "在屏幕坐标 (x, y) 执行点击手势（需人工审批）。",
                "Tap screen coordinates (x, y) via Portal or local Accessibility service (requires approval).",
                true,
                schema(new JSONObject()
                    .put("x", prop("integer", "X screen coordinate"))
                    .put("y", prop("integer", "Y screen coordinate"))
                    .put("durationMs", prop("integer", "Press duration in ms")),
                    "x", "y")));

            register(new ToolSpec("portal_swipe", "portal_action",
                "从起点滑动到终点坐标（需人工审批）。",
                "Swipe from (startX, startY) to (endX, endY) (requires approval).",
                true,
                schema(new JSONObject()
                    .put("startX", prop("integer", "Start X"))
                    .put("startY", prop("integer", "Start Y"))
                    .put("endX", prop("integer", "End X"))
                    .put("endY", prop("integer", "End Y"))
                    .put("durationMs", prop("integer", "Swipe duration in ms")),
                    "startX", "startY", "endX", "endY")));

            register(new ToolSpec("portal_input_text", "portal_action",
                "向当前焦点输入框输入文本（需人工审批）。",
                "Input text into the currently focused editable field (requires approval).",
                true,
                schema(new JSONObject()
                    .put("text", prop("string", "Text to type"))
                    .put("clear", prop("boolean", "Replace existing text before typing")),
                    "text")));

            register(new ToolSpec("portal_start_app", "portal_action",
                "启动指定包名的应用（需人工审批）。",
                "Launch an Android application by package name (requires approval).",
                true,
                schema(new JSONObject().put("packageName", prop("string", "Target package name")), "packageName")));

            register(new ToolSpec("portal_global_action", "portal_action",
                "执行系统全局导航动作：back、home、recents、notifications 等（需人工审批）。",
                "Perform global Android navigation action such as back, home, recents, notifications (requires approval).",
                true,
                schema(new JSONObject().put("action", prop("string", "back | home | recents | notifications | quick_settings")), "action")));

            register(new ToolSpec("google_web_search", "web",
                "使用隔离的移动端 WebView 搜索 Google，并提取 AI 概览与前 5 条自然结果。",
                "Search Google in an isolated mobile WebView and extract AI Overview plus top 5 organic results.",
                false,
                schema(new JSONObject().put("query", prop("string", "Search query")), "query")));

            register(new ToolSpec("run_sandboxed_js", "automation",
                "在无文件权限、无原生桥接、无网络访问的隔离 WebView 中执行 JavaScript 代码（需人工审批）。",
                "Run JavaScript in a strictly isolated WebView with no file, network, or native bridge access (requires approval).",
                true,
                schema(new JSONObject()
                    .put("code", prop("string", "JavaScript snippet to evaluate (use return for output)"))
                    .put("timeoutMs", prop("integer", "Max execution time in ms (500-15000)")),
                    "code")));
        } catch (JSONException e) {
            throw new IllegalStateException("Failed to register built-in agent tools", e);
        }
    }

    private void register(ToolSpec spec) {
        specs.put(spec.name, spec);
    }

    public ToolSpec getSpec(String name) {
        return specs.get(name);
    }

    public List<ToolSpec> allSpecs() {
        return Collections.unmodifiableList(new ArrayList<>(specs.values()));
    }

    public JSONArray openAiToolsArray(boolean zh) throws JSONException {
        JSONArray arr = new JSONArray();
        for (ToolSpec spec : specs.values()) {
            arr.put(spec.toOpenAiSchema(zh));
        }
        return arr;
    }

    public JSONArray metadataArray(boolean zh) throws JSONException {
        JSONArray arr = new JSONArray();
        for (ToolSpec spec : specs.values()) {
            arr.put(spec.toMetadataJson(zh));
        }
        return arr;
    }

    public JSONObject execute(String name, JSONObject rawArgs) {
        return executeWithCancel(name, rawArgs, null);
    }

    public JSONObject executeWithCancel(String name, JSONObject rawArgs, java.util.function.BooleanSupplier shouldCancel) {
        JSONObject args = rawArgs != null ? rawArgs : new JSONObject();
        try {
            switch (name) {
                case "calculate": return runCalculate(args);
                case "get_current_time": return runGetCurrentTime();
                case "memory_save": return runMemorySave(args);
                case "memory_search": return runMemorySearch(args);
                case "memory_delete": return runMemoryDelete(args);
                case "list_installed_apps": return runListApps(args);
                case "portal_ping": return runPortalPing();
                case "portal_get_state": return runPortalState(args);
                case "portal_get_packages": return runPortalPackages();
                case "portal_wait_for_element": return runPortalWaitElement(args, shouldCancel);
                case "portal_tap_element": return runPortalTapElement(args);
                case "portal_type_element": return runPortalTypeElement(args);
                case "portal_tap": return runPortalTap(args);
                case "portal_swipe": return runPortalSwipe(args);
                case "portal_input_text": return runPortalInputText(args);
                case "portal_start_app": return runPortalStartApp(args);
                case "portal_global_action": return runPortalGlobal(args);
                case "google_web_search": return runGoogleWebSearch(args);
                case "run_sandboxed_js": return runSandboxedJs(args);
                default:
                    return fail("unknown_tool", "Unknown tool: " + name);
            }
        } catch (Exception e) {
            return fail("tool_error", maskText(e.getMessage()));
        }
    }

    private JSONObject runCalculate(JSONObject args) throws JSONException {
        String expr = args.optString("expression", "");
        double value = SafeMathEvaluator.evaluate(expr);
        return ok(new JSONObject()
            .put("expression", expr)
            .put("result", SafeMathEvaluator.format(value)));
    }

    private JSONObject runGetCurrentTime() throws JSONException {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
        return ok(new JSONObject()
            .put("iso", Instant.now().toString())
            .put("local", now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.US)))
            .put("timezone", now.getZone().getId()));
    }

    private JSONObject runMemorySave(JSONObject args) throws JSONException {
        String key = args.optString("key", "").trim();
        String value = maskText(args.optString("value", ""));
        String kind = args.optString("kind", "fact");
        AgentMemoryStore.MemoryEntry entry = memoryStore.set(key, value, kind);
        return ok(entry.toJson());
    }

    private JSONObject runMemorySearch(JSONObject args) throws JSONException {
        String query = args.optString("query", "");
        int limit = args.optInt("limit", 10);
        List<AgentMemoryStore.MemoryEntry> found = memoryStore.search(query, limit);
        JSONArray items = new JSONArray();
        for (AgentMemoryStore.MemoryEntry entry : found) items.put(entry.toJson());
        return ok(new JSONObject().put("count", items.length()).put("items", items));
    }

    private JSONObject runMemoryDelete(JSONObject args) throws JSONException {
        String key = args.optString("key", "");
        boolean deleted = memoryStore.delete(key);
        return ok(new JSONObject().put("key", key).put("deleted", deleted));
    }

    private JSONObject runListApps(JSONObject args) throws JSONException {
        String filter = args.optString("filter", "").trim().toLowerCase(Locale.US);
        int limit = Math.max(1, Math.min(args.optInt("limit", 40), 100));
        PackageManager pm = context.getPackageManager();
        JSONArray apps = new JSONArray();
        List<ApplicationInfo> installed = pm.getInstalledApplications(0);
        for (ApplicationInfo info : installed) {
            if (pm.getLaunchIntentForPackage(info.packageName) == null) continue;
            String label = String.valueOf(pm.getApplicationLabel(info));
            if (!filter.isEmpty()
                    && !info.packageName.toLowerCase(Locale.US).contains(filter)
                    && !label.toLowerCase(Locale.US).contains(filter)) {
                continue;
            }
            apps.put(new JSONObject().put("packageName", info.packageName).put("label", label));
            if (apps.length() >= limit) break;
        }
        return ok(new JSONObject().put("count", apps.length()).put("apps", apps));
    }

    private JSONObject runPortalPing() throws JSONException {
        String url = configStore.getPortalBaseUrl();
        if (!url.isEmpty()) {
            try {
                JSONObject remote = portalHttp("GET", "/ping", null);
                return ok(new JSONObject().put("mode", "remote_portal").put("url", url).put("response", remote));
            } catch (Exception e) {
                return fail("portal_unreachable", maskText(e.getMessage()));
            }
        }
        boolean connected = PortalAccessibilityBridge.isConnected(context);
        return ok(new JSONObject()
            .put("mode", "local_accessibility")
            .put("accessibilityConnected", connected)
            .put("status", connected ? "ready" : "accessibility_permission_required"));
    }

    private JSONObject runPortalState(JSONObject args) throws JSONException {
        boolean full = args.optBoolean("full", false);
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("GET", full ? "/state_full" : "/state", null));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        JSONObject state = PortalAccessibilityBridge.phoneState(context);
        JSONObject tree = PortalAccessibilityBridge.dumpTree(context, full);
        state.put("tree", tree);
        return tree.optBoolean("connected", false)
            ? ok(state)
            : fail("accessibility_not_connected", "Enable Droy Accessibility Service or configure a Portal URL.");
    }

    private JSONObject runPortalPackages() throws JSONException {
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("GET", "/packages", null));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        return runListApps(new JSONObject().put("limit", 80));
    }

    private JSONObject runPortalWaitElement(JSONObject args, java.util.function.BooleanSupplier shouldCancel) throws JSONException {
        String query = args.optString("text", args.optString("query", "")).trim();
        String rid = args.optString("resourceId", "").trim();
        boolean exact = args.optBoolean("exact", false);
        long timeoutMs = args.optLong("timeoutMs", 8000L);
        long pollMs = args.optLong("pollIntervalMs", 400L);
        if (query.isEmpty() && rid.isEmpty()) {
            return fail("invalid_target", "Provide text or resourceId to wait for.");
        }
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/wait_element", new JSONObject()
                    .put("text", query).put("resourceId", rid).put("exact", exact)
                    .put("timeoutMs", timeoutMs).put("pollIntervalMs", pollMs)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        JSONObject res = PortalAccessibilityBridge.waitForElement(context, query, rid, exact, timeoutMs, pollMs, shouldCancel);
        return res.optBoolean("ok", false)
            ? ok(res)
            : fail(res.optString("error", "element_timeout"),
                "Element wait ended: " + res.optString("error", "timeout"));
    }

    private JSONObject runPortalTapElement(JSONObject args) throws JSONException {
        String query = args.optString("text", args.optString("query", "")).trim();
        String rid = args.optString("resourceId", "").trim();
        boolean exact = args.optBoolean("exact", false);
        int index = args.optInt("index", 0);
        if (query.isEmpty() && rid.isEmpty()) {
            return fail("invalid_target", "Provide text or resourceId to match an element.");
        }
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/tap_element", new JSONObject()
                    .put("text", query).put("resourceId", rid).put("exact", exact).put("index", index)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        JSONObject res = PortalAccessibilityBridge.tapElement(context, query, rid, exact, index, 100L);
        return res.optBoolean("ok", false)
            ? ok(res)
            : fail(res.optString("error", "tap_element_failed"),
                "Could not tap matching element" + (query.isEmpty() ? "" : ": " + query));
    }

    private JSONObject runPortalTypeElement(JSONObject args) throws JSONException {
        String text = args.optString("text", "");
        String query = args.optString("query", "").trim();
        String rid = args.optString("resourceId", "").trim();
        boolean exact = args.optBoolean("exact", false);
        boolean clear = args.optBoolean("clear", false);
        int index = args.optInt("index", 0);
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/type_element", new JSONObject()
                    .put("text", text).put("query", query).put("resourceId", rid)
                    .put("exact", exact).put("clear", clear).put("index", index)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        JSONObject res = PortalAccessibilityBridge.inputTextInElement(context, query, rid, exact, index, text, clear);
        return res.optBoolean("ok", false)
            ? ok(res)
            : fail(res.optString("error", "type_element_failed"),
                "Could not type into matching element" + (query.isEmpty() ? "" : ": " + query));
    }

    private JSONObject runPortalTap(JSONObject args) throws JSONException {
        int x = args.optInt("x", -1);
        int y = args.optInt("y", -1);
        long dur = args.optLong("durationMs", 100L);
        if (x < 0 || y < 0) return fail("invalid_coordinates", "x and y must be >= 0");
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/tap", new JSONObject().put("x", x).put("y", y).put("duration", dur)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        boolean done = PortalAccessibilityBridge.tap(context, x, y, dur);
        return done
            ? ok(new JSONObject().put("tapped", true).put("x", x).put("y", y))
            : fail("tap_failed", "Accessibility gesture failed or service not enabled.");
    }

    private JSONObject runPortalSwipe(JSONObject args) throws JSONException {
        int sx = args.optInt("startX", -1);
        int sy = args.optInt("startY", -1);
        int ex = args.optInt("endX", -1);
        int ey = args.optInt("endY", -1);
        long dur = args.optLong("durationMs", 350L);
        if (sx < 0 || sy < 0 || ex < 0 || ey < 0) return fail("invalid_coordinates", "Coordinates must be >= 0");
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/swipe", new JSONObject()
                    .put("startX", sx).put("startY", sy).put("endX", ex).put("endY", ey).put("duration", dur)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        boolean done = PortalAccessibilityBridge.swipe(context, sx, sy, ex, ey, dur);
        return done
            ? ok(new JSONObject().put("swiped", true).put("startX", sx).put("startY", sy).put("endX", ex).put("endY", ey))
            : fail("swipe_failed", "Accessibility swipe failed or service not enabled.");
    }

    private JSONObject runPortalInputText(JSONObject args) throws JSONException {
        String text = args.optString("text", "");
        boolean clear = args.optBoolean("clear", false);
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/keyboard/input", new JSONObject().put("text", text).put("clear", clear)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        boolean done = PortalAccessibilityBridge.inputText(context, text, clear);
        return done
            ? ok(new JSONObject().put("typed", true).put("length", text.length()).put("clear", clear))
            : fail("input_failed", "No focused editable field or accessibility service not enabled.");
    }

    private JSONObject runPortalStartApp(JSONObject args) throws JSONException {
        String pkg = args.optString("packageName", "").trim();
        if (pkg.isEmpty()) return fail("invalid_package", "packageName is required");
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/app", new JSONObject().put("package", pkg)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) return fail("app_not_found", "Launchable app not found: " + pkg);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
        return ok(new JSONObject().put("started", true).put("packageName", pkg));
    }

    private JSONObject runPortalGlobal(JSONObject args) throws JSONException {
        String action = args.optString("action", "").trim();
        if (!configStore.getPortalBaseUrl().isEmpty()) {
            try {
                return ok(portalHttp("POST", "/global", new JSONObject().put("action", action)));
            } catch (Exception e) {
                return fail("portal_error", maskText(e.getMessage()));
            }
        }
        boolean done = PortalAccessibilityBridge.performGlobal(context, action);
        return done
            ? ok(new JSONObject().put("action", action).put("executed", true))
            : fail("global_action_failed", "Unsupported action or accessibility service not enabled.");
    }

    private JSONObject runGoogleWebSearch(JSONObject args) throws JSONException {
        String query = args.optString("query", "").trim();
        if (query.isEmpty()) return fail("invalid_query", "query is required");
        GoogleSearchScraper scraper = new GoogleSearchScraper(context);
        GoogleSearchScraper.SearchResult res = scraper.searchBlocking(query, 15000L);
        return res.getOk() ? ok(res.toJson()) : fail(res.getError() != null ? res.getError() : "search_failed", res.toFormattedText());
    }

    private JSONObject runSandboxedJs(JSONObject args) throws JSONException {
        String code = args.optString("code", "").trim();
        long timeoutMs = args.optLong("timeoutMs", 5000L);
        if (code.isEmpty()) return fail("invalid_code", "code is required");
        CodeRunner.ExecutionResult res = CodeRunner.INSTANCE.runJavaScriptBlocking(context, code, timeoutMs);
        return res.getOk()
            ? ok(new JSONObject().put("output", res.getOutput()))
            : fail(res.getError() != null ? res.getError() : "js_error", res.getError() != null ? res.getError() : "JavaScript execution failed");
    }

    private JSONObject portalHttp(String method, String path, JSONObject payload) throws IOException, JSONException {
        String base = configStore.getPortalBaseUrl();
        HttpURLConnection conn = (HttpURLConnection) new URL(base + path).openConnection();
        conn.setConnectTimeout(configStore.getPortalTimeoutMs());
        conn.setReadTimeout(configStore.getPortalTimeoutMs());
        conn.setRequestMethod(method);
        String tok = configStore.getPortalToken();
        if (!tok.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + tok);
        }
        if (payload != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.getOutputStream().write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            in.close();
        }
        String raw = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (code < 200 || code >= 300) {
            throw new IOException("Portal HTTP " + code);
        }
        return raw.trim().startsWith("{") ? new JSONObject(raw) : new JSONObject().put("raw", raw);
    }

    public static JSONObject maskSecrets(JSONObject input) {
        if (input == null) return new JSONObject();
        JSONObject out = new JSONObject();
        Iterator<String> keys = input.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object val = input.opt(key);
            try {
                if (SECRET_KEYS.contains(key.toLowerCase(Locale.US))) {
                    out.put(key, "***");
                } else if (val instanceof JSONObject) {
                    out.put(key, maskSecrets((JSONObject) val));
                } else if (val instanceof String) {
                    out.put(key, maskText((String) val));
                } else {
                    out.put(key, val);
                }
            } catch (JSONException ignored) { }
        }
        return out;
    }

    public static String maskText(String text) {
        if (text == null || text.isEmpty()) return "";
        String masked = BEARER_PATTERN.matcher(text).replaceAll("$1***");
        return SK_PATTERN.matcher(masked).replaceAll("sk-***");
    }

    private static JSONObject schema(JSONObject props, String... required) throws JSONException {
        JSONObject obj = new JSONObject().put("type", "object").put("properties", props);
        if (required != null && required.length > 0) {
            JSONArray req = new JSONArray();
            for (String r : required) req.put(r);
            obj.put("required", req);
        }
        return obj;
    }

    private static JSONObject prop(String type, String desc) throws JSONException {
        return new JSONObject().put("type", type).put("description", desc);
    }

    private static JSONObject ok(JSONObject data) throws JSONException {
        return new JSONObject().put("ok", true).put("data", data);
    }

    private static JSONObject fail(String code, String message) {
        try {
            return new JSONObject().put("ok", false).put("error", code).put("message", message);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }
}
