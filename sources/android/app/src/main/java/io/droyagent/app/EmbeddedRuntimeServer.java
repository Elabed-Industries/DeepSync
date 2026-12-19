package io.droyagent.app;

import android.content.Context;
import android.os.Process;
import fi.iki.elonen.NanoHTTPD;
import io.droyagent.androiduse.PortalAccessibilityBridge;
import io.droyagent.app.agent.AgentConfigStore;
import io.droyagent.app.agent.AgentMemoryStore;
import io.droyagent.app.agent.AgentToolRegistry;
import io.droyagent.app.agent.PortalLocalApi;
import io.droyagent.app.agent.ReActAgentEngine;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * In-process local HTTP/SSE runtime server used when the external Node.js DSH payload
 * (libdroy_node.so) is not bundled. Persists companions, messages, sessions, workspaces,
 * schedules, memory, and settings to filesDir/embedded-state.json.
 */
final class EmbeddedRuntimeServer extends NanoHTTPD {
    private static final String STATE_FILE = "embedded-state.json";
    private static final String DEFAULT_COMPANION_ID = "kaka";
    private static final String DEFAULT_WORKSPACE_ID = "default-workspace";

    private final Context context;
    private final String token;
    private final File stateFile;
    private final Object lock = new Object();
    private final CopyOnWriteArrayList<String> pendingEvents = new CopyOnWriteArrayList<>();
    private final AgentMemoryStore memoryStore;
    private final AgentConfigStore agentConfig;
    private final AgentToolRegistry toolRegistry;
    private final ReActAgentEngine agentEngine;
    private final PortalLocalApi portalApi;
    private JSONObject state;

    EmbeddedRuntimeServer(Context context, int port, String token) {
        super("127.0.0.1", port);
        this.context = context.getApplicationContext();
        this.token = token;
        this.stateFile = new File(this.context.getFilesDir(), STATE_FILE);
        this.memoryStore = new AgentMemoryStore(this.context);
        this.agentConfig = new AgentConfigStore(this.context);
        this.toolRegistry = new AgentToolRegistry(this.context, this.memoryStore, this.agentConfig);
        this.agentEngine = new ReActAgentEngine(this.context, this.toolRegistry, this.agentConfig);
        this.portalApi = new PortalLocalApi(this.context);
        synchronized (lock) {
            this.state = loadOrCreateState();
        }
    }

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri();
        String method = session.getMethod().name();

        if ("/ping".equals(uri) && agentConfig.isLocalPortalApiEnabled()) {
            try {
                return portalApi.handle(uri, method, new JSONObject());
            } catch (Exception e) {
                return jsonResponse(Response.Status.INTERNAL_ERROR, errorObj("internal_error", e.getMessage()));
            }
        }

        if (!authorized(session, PortalLocalApi.isPortalPath(uri))) {
            return jsonResponse(Response.Status.UNAUTHORIZED,
                errorObj("unauthorized", "Invalid session token"));
        }

        try {
            String body = readBody(session);
            JSONObject jsonBody = (body != null && !body.trim().isEmpty())
                ? new JSONObject(body) : new JSONObject();

            if (PortalLocalApi.isPortalPath(uri)) {
                if (!agentConfig.isLocalPortalApiEnabled()) {
                    return jsonResponse(Response.Status.FORBIDDEN,
                        errorObj("portal_disabled", "Local Portal API is disabled in Agent settings."));
                }
                return portalApi.handle(uri, method, jsonBody);
            }

            if ("/droy/ready".equals(uri)) {
                return jsonResponse(Response.Status.OK, new JSONObject()
                    .put("ok", true)
                    .put("hostPid", Process.myPid())
                    .put("embedded", true)
                    .put("agentic", true)
                    .put("droyVersion", BuildConfig.VERSION_NAME));
            }

            if (uri.startsWith("/droy/native/agent")) {
                return handleAgentApi(uri, method, session.getParms(), jsonBody);
            }
            if (uri.startsWith("/droy/setup/")) {
                return handleSetup(uri, method, jsonBody);
            }
            if (uri.startsWith("/droy/companions")) {
                return handleCompanions(uri, method, session.getParms(), jsonBody);
            }
            if (uri.startsWith("/droy/native/settings")) {
                return handleSettings(uri, method, jsonBody);
            }
            if (uri.equals("/droy/native/models")) {
                return jsonResponse(Response.Status.OK, okEnvelope(modelsCatalogJson()));
            }
            if (uri.equals("/droy/native/workspaces")) {
                return handleWorkspaces(method, jsonBody);
            }
            if (uri.startsWith("/droy/native/session/")) {
                return handleSessions(uri, method, session.getParms(), jsonBody);
            }
            if (uri.equals("/droy/native/decisions")) {
                return sseOnce(new JSONObject().put("type", "snapshot").put("decisions", agentEngine.pendingDecisionsJson()));
            }
            if (uri.startsWith("/droy/native/decisions/") && uri.endsWith("/answer") && "POST".equals(method)) {
                String decId = uri.substring("/droy/native/decisions/".length(), uri.length() - "/answer".length());
                boolean allow = jsonBody.optBoolean("approved",
                    "allow".equalsIgnoreCase(jsonBody.optString("decision"))
                        || "approve".equalsIgnoreCase(jsonBody.optString("action")));
                boolean found = agentEngine.answerDecision(decId, allow);
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("id", decId).put("answered", found).put("approved", allow)));
            }
            if (uri.startsWith("/droy/native/schedules")) {
                return handleSchedules(method, jsonBody);
            }
            if (uri.startsWith("/droy/native/memory")) {
                return handleMemory(method, jsonBody);
            }
            if (uri.startsWith("/droy/native/tools")) {
                return handleTools(uri);
            }
            if (uri.startsWith("/droy/native/voice") || uri.equals("/droy/voice")) {
                return jsonResponse(Response.Status.OK, new JSONObject()
                    .put("ok", true)
                    .put("available", false)
                    .put("enabled", false)
                    .put("voices", new JSONArray())
                    .put("sessions", new JSONArray()));
            }
            if (uri.startsWith("/droy/native/speech")) {
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("state", "not_prepared")
                    .put("ready", false)));
            }
            if (uri.startsWith("/droy/pets")) {
                return handlePets(uri);
            }
            if (uri.equals("/droy/notify/plugin")) {
                return jsonResponse(Response.Status.OK, new JSONObject().put("ok", true).put("enabled", false));
            }
            if (uri.startsWith("/droy/native/engine")) {
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("running", true)
                    .put("embedded", true)
                    .put("agentic", true)
                    .put("locale", NativeLocale.active())
                    .put("skills", new JSONArray())
                    .put("plugins", new JSONArray())
                    .put("mcpServers", new JSONArray())));
            }
            if (uri.startsWith("/droy/native/advanced")) {
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("namespaces", new JSONArray())
                    .put("plugins", new JSONArray())));
            }
            if (uri.equals("/droy/native/navigation/resolve")) {
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("resolved", false)));
            }
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()));
        } catch (Exception e) {
            return jsonResponse(Response.Status.INTERNAL_ERROR, errorObj("internal_error", e.getMessage()));
        }
    }

    private boolean authorized(IHTTPSession session, boolean allowBearer) {
        String cookie = session.getHeaders().get("cookie");
        if (cookie != null) {
            for (String part : cookie.split(";")) {
                String trimmed = part.trim();
                if (trimmed.equals("droy_session=" + token)) return true;
            }
        }
        if (allowBearer) {
            String auth = session.getHeaders().get("authorization");
            if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
                String bearer = auth.substring(7).trim();
                if (!bearer.isEmpty() && (bearer.equals(token)
                        || (agentConfig.hasPortalToken() && bearer.equals(agentConfig.getPortalToken())))) {
                    return true;
                }
            }
        }
        return false;
    }

    private String readBody(IHTTPSession session) throws IOException, ResponseException {
        String method = session.getMethod().name();
        if (!"POST".equals(method) && !"PATCH".equals(method) && !"PUT".equals(method)) {
            return "";
        }
        Map<String, String> files = new HashMap<>();
        session.parseBody(files);
        String postData = files.get("postData");
        return postData != null ? postData : "";
    }

    private Response handleSetup(String uri, String method, JSONObject body) throws Exception {
        synchronized (lock) {
            if ("/droy/setup/status".equals(uri)) {
                JSONObject def = defaultModelJson();
                return jsonResponse(Response.Status.OK, new JSONObject()
                    .put("ok", true)
                    .put("modelConfigured", def != null)
                    .put("toolsVerified", def != null)
                    .put("selection", def != null ? def : JSONObject.NULL));
            }
            if ("/droy/setup/model-test".equals(uri)) {
                JSONObject provider = activeProviderConfig();
                if (provider == null || provider.optString("apiKey").isEmpty() || provider.optString("baseURL").isEmpty()) {
                    return jsonResponse(Response.Status.OK, new JSONObject()
                        .put("ok", true)
                        .put("passed", false)
                        .put("toolsPassed", false)
                        .put("message", NativeLocale.text(
                            "请先在设置 → 模型中添加 OpenAI 兼容服务和 API 密钥",
                            "Add an OpenAI-compatible provider and API key in Settings → Models first")));
                }
                try {
                    String probeReply = callOpenAiCompatible(
                        provider.optString("baseURL").replaceAll("/+$", ""),
                        provider.optString("apiKey"),
                        provider.optString("model"),
                        "Reply with OK",
                        "Droy");
                    boolean okProbe = probeReply != null && !probeReply.trim().isEmpty();
                    return jsonResponse(Response.Status.OK, new JSONObject()
                        .put("ok", true)
                        .put("passed", okProbe)
                        .put("toolsPassed", okProbe)
                        .put("message", okProbe
                            ? NativeLocale.text("模型连通测试通过", "Model connection test passed")
                            : NativeLocale.text("模型返回为空", "Model returned an empty reply")));
                } catch (Exception e) {
                    return jsonResponse(Response.Status.OK, new JSONObject()
                        .put("ok", true)
                        .put("passed", false)
                        .put("toolsPassed", false)
                        .put("message", NativeLocale.text(
                            "模型测试失败：" + AgentToolRegistry.maskText(e.getMessage()),
                            "Model test failed: " + AgentToolRegistry.maskText(e.getMessage()))));
                }
            }
            if ("/droy/setup/native/identity-confirm".equals(uri) && "POST".equals(method)) {
                JSONObject profile = body.optJSONObject("expectedProfile");
                if (profile != null) {
                    JSONObject user = new JSONObject()
                        .put("name", profile.optString("name", ""))
                        .put("avatarUrl", profile.optString("avatarUrl", "/droy/companions/assets/user-default.png"))
                        .put("bio", profile.optString("bio", ""));
                    state.put("userProfile", user);
                    state.put("identityConfirmed", true);
                    saveState();
                }
            }
            if ("/droy/setup/native/complete".equals(uri) && "POST".equals(method)) {
                state.put("setupCompleted", true);
                saveState();
                context.getSharedPreferences("installation", Context.MODE_PRIVATE)
                    .edit().putBoolean("completed", true).putInt("step", 6).apply();
            }
            return jsonResponse(Response.Status.OK, buildSetupLiveEnvelope());
        }
    }

    private JSONObject buildSetupLiveEnvelope() throws Exception {
        JSONObject base = SetupManager.nativeRouteState(context);
        JSONObject profile = state.getJSONObject("userProfile");
        boolean saved = !profile.optString("name").isEmpty();
        boolean confirmed = state.optBoolean("identityConfirmed", false) && saved;
        JSONObject def = defaultModelJson();
        boolean hasModel = def != null;

        JSONArray checks = new JSONArray()
            .put(new JSONObject().put("id", "runtime").put("required", true).put("passed", true))
            .put(new JSONObject().put("id", "model").put("required", false).put("passed", hasModel))
            .put(new JSONObject().put("id", "modelTools").put("required", false).put("passed", hasModel))
            .put(new JSONObject().put("id", "identity").put("required", false).put("passed", confirmed))
            .put(new JSONObject().put("id", "permissionPolicy").put("required", false)
                .put("passed", base.getJSONObject("permissionPolicy").getBoolean("selected")));

        base.put("checks", checks);
        base.put("canComplete", true);
        base.put("identity", new JSONObject()
            .put("profile", profile)
            .put("saved", saved)
            .put("confirmed", confirmed));

        return new JSONObject()
            .put("ok", true)
            .put("state", base)
            .put("selection", hasModel ? def : JSONObject.NULL);
    }

    private Response handleCompanions(String uri, String method, Map<String, String> parms, JSONObject body)
            throws Exception {
        if (uri.equals("/droy/companions/events")) {
            return sseOnce(new JSONObject().put("type", "ready").put("companions", state.getJSONArray("companions")));
        }
        if (uri.startsWith("/droy/companions/assets/")) {
            return serveCompanionAsset(uri);
        }
        if (uri.equals("/droy/companions/user-profile") && "PATCH".equals(method)) {
            synchronized (lock) {
                JSONObject user = state.getJSONObject("userProfile");
                if (body.has("name")) user.put("name", body.getString("name").trim());
                if (body.has("avatarUrl") && !body.isNull("avatarUrl")) user.put("avatarUrl", body.getString("avatarUrl"));
                if (body.has("bio") && !body.isNull("bio")) user.put("bio", body.getString("bio").trim());
                saveState();
                return jsonResponse(Response.Status.OK, user);
            }
        }
        if (uri.equals("/droy/companions") && "GET".equals(method)) {
            synchronized (lock) {
                JSONObject def = defaultModelJson();
                return jsonResponse(Response.Status.OK, new JSONObject()
                    .put("companions", state.getJSONArray("companions"))
                    .put("userProfile", state.getJSONObject("userProfile"))
                    .put("models", flatModelsArray())
                    .put("defaultModel", def != null ? def : JSONObject.NULL)
                    .put("stickers", new JSONArray())
                    .put("stickerPacks", new JSONArray()));
            }
        }
        if (uri.equals("/droy/companions") && "POST".equals(method)) {
            synchronized (lock) {
                String id = "companion-" + UUID.randomUUID().toString().substring(0, 8);
                JSONObject profile = createCompanionJson(
                    id,
                    body.optString("name", "Droy"),
                    body.optString("avatarUrl", "/droy/companions/assets/kaka.png"),
                    body.optString("personality", "")
                );
                state.getJSONArray("companions").put(profile);
                state.getJSONObject("companionMessages").put(id, new JSONArray());
                saveState();
                return jsonResponse(Response.Status.OK, profile);
            }
        }

        String rest = uri.substring("/droy/companions/".length());
        String[] parts = rest.split("/");
        if (parts.length == 0) return jsonResponse(Response.Status.NOT_FOUND, errorObj("COMPANION_NOT_FOUND", "Not found"));
        String id = parts[0];

        if (parts.length == 1 && "PATCH".equals(method)) {
            synchronized (lock) {
                JSONObject companion = findCompanion(id);
                if (companion == null) return jsonResponse(Response.Status.NOT_FOUND, errorObj("COMPANION_NOT_FOUND", "Not found"));
                if (body.has("name")) companion.put("name", body.getString("name"));
                if (body.has("avatarUrl")) companion.put("avatarUrl", body.getString("avatarUrl"));
                if (body.has("personalityOverride")) companion.put("personalityOverride", body.getString("personalityOverride"));
                if (body.has("behaviorStyleOverride")) companion.put("behaviorStyleOverride", body.getString("behaviorStyleOverride"));
                if (body.has("replyStyleOverride")) companion.put("replyStyleOverride", body.getString("replyStyleOverride"));
                if (body.has("settings") && body.optJSONObject("settings") != null) {
                    companion.put("settings", body.getJSONObject("settings"));
                }
                if (body.has("chatBackground") && !body.isNull("chatBackground")) {
                    companion.put("chatBackground", body.getJSONObject("chatBackground"));
                }
                if (body.has("model")) {
                    if (body.isNull("model")) {
                        companion.put("model", JSONObject.NULL);
                        companion.put("modelInherited", true);
                    } else {
                        companion.put("model", body.getJSONObject("model"));
                        companion.put("modelInherited", false);
                    }
                }
                saveState();
                return jsonResponse(Response.Status.OK, companion);
            }
        }

        if (parts.length >= 2 && "messages".equals(parts[1])) {
            if (parts.length == 3 && "DELETE".equals(method)) {
                synchronized (lock) {
                    deleteCompanionMessage(id, parts[2]);
                    saveState();
                    return jsonResponse(Response.Status.OK, new JSONObject().put("ok", true));
                }
            }
            if ("GET".equals(method)) {
                synchronized (lock) {
                    JSONArray messages = getOrCreateMessages(id);
                    return jsonResponse(Response.Status.OK, new JSONObject()
                        .put("messages", messages)
                        .put("hasMore", false)
                        .put("nextBefore", JSONObject.NULL)
                        .put("nextAfter", String.valueOf(messages.length()))
                        .put("status", idleStatus()));
                }
            }
            if ("POST".equals(method)) {
                return handleSendCompanionMessage(id, body);
            }
        }

        if (parts.length == 2 && ("read".equals(parts[1]) || "cancel".equals(parts[1]) || "retry".equals(parts[1]) || "conversation".equals(parts[1]))) {
            if ("cancel".equals(parts[1])) {
                agentEngine.cancelRun(null);
            }
            synchronized (lock) {
                JSONObject companion = findCompanion(id);
                if (companion != null && "read".equals(parts[1])) companion.put("unread", 0);
                saveState();
                return jsonResponse(Response.Status.OK, new JSONObject().put("ok", true).put("status", idleStatus()));
            }
        }

        return jsonResponse(Response.Status.OK, new JSONObject().put("ok", true));
    }

    private Response handleSendCompanionMessage(String companionId, JSONObject body) throws Exception {
        String userText = body.optString("text", "").trim();
        String clientId = body.optString("clientId", UUID.randomUUID().toString());
        String now = Instant.now().toString();
        JSONObject userMessage = new JSONObject()
            .put("id", clientId)
            .put("clientId", clientId)
            .put("role", "user")
            .put("type", "text")
            .put("text", userText)
            .put("createdAt", now)
            .put("status", "sent")
            .put("attachments", new JSONArray());

        String replyText;
        JSONObject companionCopy;
        synchronized (lock) {
            JSONArray messages = getOrCreateMessages(companionId);
            messages.put(userMessage);
            companionCopy = findCompanion(companionId);
            if (companionCopy != null) {
                companionCopy.put("lastMessage", userMessage);
                companionCopy.put("lastActivityAt", now);
            }
            saveState();
        }

        replyText = generateReply(userText, companionCopy != null ? companionCopy.optString("name", "Kaka") : "Kaka");
        String replyTime = Instant.now().toString();
        JSONObject assistantMessage = new JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("role", "assistant")
            .put("type", "text")
            .put("text", replyText)
            .put("createdAt", replyTime)
            .put("status", "sent")
            .put("attachments", new JSONArray());

        synchronized (lock) {
            JSONArray messages = getOrCreateMessages(companionId);
            messages.put(assistantMessage);
            JSONObject companion = findCompanion(companionId);
            if (companion != null) {
                companion.put("lastMessage", assistantMessage);
                companion.put("lastActivityAt", replyTime);
            }
            saveState();
        }
        return jsonResponse(Response.Status.OK, userMessage);
    }

    private String generateReply(String prompt, String companionName) {
        JSONObject providerConfig = activeProviderConfig();
        ReActAgentEngine.RunResult result = agentEngine.run(prompt, companionName, providerConfig, true);
        return result.formattedSummary("zh".equals(NativeLocale.active()));
    }

    private String callOpenAiCompatible(String baseUrl, String apiKey, String model, String prompt, String companionName)
            throws Exception {
        String endpoint = baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");

        String sysPrompt = "zh".equals(NativeLocale.active())
            ? "你是 " + companionName + "，一个友善简洁的手机 AI 伙伴。默认使用中文回答。"
            : "You are " + companionName + ", a helpful and concise mobile AI companion. Reply in English by default.";

        JSONObject payload = new JSONObject()
            .put("model", model)
            .put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", sysPrompt))
                .put(new JSONObject().put("role", "user").put("content", prompt)));
        conn.getOutputStream().write(payload.toString().getBytes(StandardCharsets.UTF_8));
        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int read;
        if (stream != null) {
            while ((read = stream.read(buf)) != -1) out.write(buf, 0, read);
            stream.close();
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        JSONObject parsed = new JSONObject(text);
        return parsed.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content").trim();
    }

    private Response serveCompanionAsset(String uri) {
        String filename = uri.substring("/droy/companions/assets/".length());
        int query = filename.indexOf('?');
        if (query >= 0) filename = filename.substring(0, query);
        try {
            InputStream asset = context.getAssets().open("pet/brand-logo.png");
            return newChunkedResponse(Response.Status.OK, "image/png", asset);
        } catch (IOException e) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found");
        }
    }

    private Response handleSettings(String uri, String method, JSONObject body) throws Exception {
        String sub = uri.substring("/droy/native/settings".length());
        synchronized (lock) {
            if (sub.isEmpty()) {
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("namespaces", new JSONArray()
                        .put(new JSONObject()
                            .put("ns", "llm-pi-ai")
                            .put("revision", state.optLong("settingsRevision", 1))
                            .put("value", state.getJSONObject("providersNs"))
                            .put("user", state.getJSONObject("providersNs"))))));
            }
            if ("/providers".equals(sub)) {
                JSONObject providersObj = state.getJSONObject("providersNs").optJSONObject("providers");
                JSONArray active = new JSONArray();
                JSONArray configurable = new JSONArray();
                if (providersObj != null) {
                    JSONArray names = providersObj.names();
                    if (names != null) {
                        for (int i = 0; i < names.length(); i++) {
                            String id = names.getString(i);
                            JSONObject p = providersObj.getJSONObject(id);
                            active.put(new JSONObject().put("id", id));
                            configurable.put(new JSONObject()
                                .put("provider", id)
                                .put("displayName", p.optString("displayName", id))
                                .put("settingsNs", "llm-pi-ai")
                                .put("settingsPath", new JSONArray().put("providers").put(id))
                                .put("declared", true)
                                .put("defaultBaseURL", p.optString("baseURL", "")));
                        }
                    }
                }
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("active", active)
                    .put("configurable", configurable)));
            }
            if ("/credentials/describe".equals(sub)) {
                JSONObject creds = state.getJSONObject("credentials");
                JSONObject out = new JSONObject();
                JSONArray refs = body.optJSONArray("refs");
                if (refs != null) {
                    for (int i = 0; i < refs.length(); i++) {
                        String ref = refs.getString(i);
                        boolean configured = !creds.optString(ref, "").isEmpty();
                        out.put(ref, new JSONObject().put("configured", configured).put("writable", true));
                    }
                }
                return jsonResponse(Response.Status.OK, okEnvelope(out));
            }
            if ("/credentials/set".equals(sub)) {
                String ref = body.optString("ref", "");
                String value = body.optString("value", "");
                if (!ref.isEmpty()) state.getJSONObject("credentials").put(ref, value);
                saveState();
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("configured", !value.isEmpty())));
            }
            if ("/credentials/unset".equals(sub)) {
                String ref = body.optString("ref", "");
                state.getJSONObject("credentials").remove(ref);
                saveState();
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("configured", false)));
            }
            if ("/mutate".equals(sub)) {
                long rev = state.optLong("settingsRevision", 1) + 1;
                state.put("settingsRevision", rev);
                JSONObject value = body.optJSONObject("value");
                if (value != null && "llm-pi-ai".equals(body.optString("ns"))) {
                    state.put("providersNs", value);
                }
                saveState();
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("revision", rev)));
            }
            if ("/default-model".equals(sub)) {
                String provider = body.optString("provider", "");
                String model = body.optString("model", "");
                if (!provider.isEmpty() && !model.isEmpty()) {
                    state.put("defaultModel", new JSONObject().put("provider", provider).put("model", model));
                    saveState();
                }
                return jsonResponse(Response.Status.OK, okEnvelope(state.optJSONObject("defaultModel") != null
                    ? state.getJSONObject("defaultModel") : new JSONObject()));
            }
            if ("/discover-models".equals(sub)) {
                return handleDiscoverModels(body);
            }
            if ("/providers/remove".equals(sub)) {
                String provider = body.optString("provider", "");
                JSONObject providersObj = state.getJSONObject("providersNs").optJSONObject("providers");
                if (providersObj != null) providersObj.remove(provider);
                saveState();
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("removed", true)));
            }
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()));
        }
    }

    private Response handleWorkspaces(String method, JSONObject body) throws Exception {
        synchronized (lock) {
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("workspaces", state.getJSONArray("workspaces"))
                .put("sessions", state.getJSONArray("sessions"))
                .put("defaultWorkspaceId", DEFAULT_WORKSPACE_ID)
                .put("pinnedSessionIds", new JSONArray())
                .put("archivedSessionIds", new JSONArray())
                .put("directoryBrowsingAvailable", false)
                .put("managedWorkspaceIds", new JSONArray())
                .put("managedSessionIds", new JSONArray())));
        }
    }

    private Response handleSessions(String uri, String method, Map<String, String> parms, JSONObject body)
            throws Exception {
        String sub = uri.substring("/droy/native/session/".length());
        if ("control".equals(sub)) {
            return sseOnce(new JSONObject().put("type", "snapshot").put("running", new JSONArray()));
        }
        if (sub.endsWith("/follow")) {
            String sessionId = sub.substring(0, sub.length() - "/follow".length());
            synchronized (lock) {
                return sseOnce(new JSONObject()
                    .put("type", "snapshot")
                    .put("sessionId", sessionId)
                    .put("messages", getOrCreateSessionMessages(sessionId)));
            }
        }
        synchronized (lock) {
            if ("list".equals(sub)) {
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("sessions", state.getJSONArray("sessions"))));
            }
            if ("create".equals(sub)) {
                String id = "session-" + UUID.randomUUID().toString().substring(0, 8);
                JSONObject session = new JSONObject()
                    .put("id", id)
                    .put("title", body.optString("title", NativeLocale.text("新任务", "New task")))
                    .put("running", false)
                    .put("blank", true)
                    .put("readOnly", false)
                    .put("workspaceId", body.optString("workspaceId", DEFAULT_WORKSPACE_ID))
                    .put("needsMigration", false);
                state.getJSONArray("sessions").put(session);
                saveState();
                return jsonResponse(Response.Status.OK, okEnvelope(session));
            }
            if ("page".equals(sub)) {
                String sessionId = body.optString("sessionId", parms.getOrDefault("sessionId", ""));
                JSONArray msgs = sessionId.isEmpty() ? new JSONArray() : getOrCreateSessionMessages(sessionId);
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("messages", msgs)
                    .put("hasMore", false)));
            }
            if ("send".equals(sub)) {
                String sessionId = body.optString("sessionId", "");
                String prompt = body.optString("text", body.optString("prompt", "")).trim();
                if (sessionId.isEmpty()) {
                    sessionId = "session-" + UUID.randomUUID().toString().substring(0, 8);
                }
                String now = Instant.now().toString();
                JSONArray msgs = getOrCreateSessionMessages(sessionId);
                JSONObject userMsg = new JSONObject()
                    .put("id", UUID.randomUUID().toString())
                    .put("seq", msgs.length() + 1)
                    .put("role", "user")
                    .put("text", prompt)
                    .put("createdAt", now);
                msgs.put(userMsg);
                saveState();

                ReActAgentEngine.RunResult res = agentEngine.run(prompt, "Droy", activeProviderConfig(), true);
                JSONObject assistantMsg = new JSONObject()
                    .put("id", res.runId)
                    .put("seq", msgs.length() + 1)
                    .put("role", "assistant")
                    .put("text", res.formattedSummary("zh".equals(NativeLocale.active())))
                    .put("createdAt", Instant.now().toString())
                    .put("steps", res.trace);
                msgs.put(assistantMsg);
                saveState();
                return jsonResponse(Response.Status.OK, okEnvelope(assistantMsg));
            }
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()));
        }
    }

    private Response handleAgentApi(String uri, String method, Map<String, String> parms, JSONObject body) throws Exception {
        String sub = uri.substring("/droy/native/agent".length());
        boolean zh = "zh".equals(NativeLocale.active());

        if (sub.isEmpty() || "/health".equals(sub)) {
            JSONObject def = activeProviderConfig();
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("ok", true)
                .put("agentMode", agentConfig.isAgentModeEnabled())
                .put("requireApproval", agentConfig.isRequireApproval())
                .put("maxSteps", agentConfig.getMaxSteps())
                .put("llmConfigured", def != null && !def.optString("apiKey").isEmpty())
                .put("accessibilityConnected", PortalAccessibilityBridge.isConnected(context))
                .put("portalBaseUrl", agentConfig.getPortalBaseUrl())
                .put("portalTokenConfigured", agentConfig.hasPortalToken())
                .put("memoryCount", memoryStore.count())
                .put("pendingDecisions", agentEngine.pendingDecisionsJson().length())));
        }
        if ("/tools".equals(sub)) {
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("tools", toolRegistry.metadataArray(zh))));
        }
        if ("/config".equals(sub)) {
            if ("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method)) {
                agentConfig.update(body);
            }
            return jsonResponse(Response.Status.OK, okEnvelope(agentConfig.publicSnapshot()));
        }
        if ("/active".equals(sub)) {
            JSONObject active = agentEngine.getActiveRunSnapshot();
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("run", active != null ? active : JSONObject.NULL)
                .put("decisions", agentEngine.pendingDecisionsJson())));
        }
        if ("/decisions".equals(sub)) {
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("decisions", agentEngine.pendingDecisionsJson())));
        }
        if (sub.startsWith("/runs/") && sub.endsWith("/cancel") && "POST".equals(method)) {
            String runId = sub.substring("/runs/".length(), sub.length() - "/cancel".length());
            boolean cancelled = agentEngine.cancelRun(runId);
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("runId", runId)
                .put("cancelled", cancelled)));
        }
        if ("/cancel".equals(sub) && "POST".equals(method)) {
            boolean cancelled = agentEngine.cancelRun(body.optString("runId", null));
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("cancelled", cancelled)));
        }
        if ("/stream".equals(sub)) {
            String runId = parms.getOrDefault("runId", "");
            JSONObject live = agentEngine.getLiveRunSnapshot(runId);
            return sseOnce(new JSONObject()
                .put("type", "agent_snapshot")
                .put("run", live != null ? live : JSONObject.NULL)
                .put("decisions", agentEngine.pendingDecisionsJson()));
        }
        if ("/run/start".equals(sub) && "POST".equals(method)) {
            String goal = body.optString("goal", body.optString("prompt", "")).trim();
            boolean allowApproval = body.optBoolean("allowApproval", true);
            JSONObject live = agentEngine.startAsyncRun(goal, "Droy", activeProviderConfig(), allowApproval);
            return jsonResponse(Response.Status.OK, okEnvelope(live));
        }
        if ("/run".equals(sub) && "POST".equals(method)) {
            String goal = body.optString("goal", body.optString("prompt", "")).trim();
            boolean allowApproval = body.optBoolean("allowApproval", false);
            ReActAgentEngine.RunResult result = agentEngine.run(goal, "Droy", activeProviderConfig(), allowApproval);
            return jsonResponse(Response.Status.OK, okEnvelope(result.toJson()));
        }
        if (sub.startsWith("/runs/")) {
            String runId = sub.substring("/runs/".length());
            JSONObject live = agentEngine.getLiveRunSnapshot(runId);
            if (live != null) {
                return jsonResponse(Response.Status.OK, okEnvelope(live));
            }
            JSONArray runs = agentEngine.listRuns();
            for (int i = 0; i < runs.length(); i++) {
                JSONObject r = runs.optJSONObject(i);
                if (r != null && runId.equals(r.optString("runId"))) {
                    return jsonResponse(Response.Status.OK, okEnvelope(r.put("finished", true).put("status", r.optBoolean("ok") ? "completed" : "failed")));
                }
            }
            return jsonResponse(Response.Status.NOT_FOUND, errorObj("run_not_found", "Run not found"));
        }
        if ("/runs".equals(sub)) {
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("runs", agentEngine.listRuns())));
        }
        if ("/macros".equals(sub)) {
            if ("POST".equals(method)) {
                JSONObject saved = agentEngine.saveMacro(body.optString("name", "Macro"), body.optJSONArray("steps"));
                return jsonResponse(Response.Status.OK, okEnvelope(saved));
            }
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("macros", agentEngine.listMacros())));
        }
        if (sub.startsWith("/macros/") && sub.endsWith("/replay/start") && "POST".equals(method)) {
            String macroId = sub.substring("/macros/".length(), sub.length() - "/replay/start".length());
            boolean allowApproval = body.optBoolean("allowApproval", true);
            JSONObject live = agentEngine.startAsyncReplay(macroId, allowApproval);
            return jsonResponse(Response.Status.OK, okEnvelope(live));
        }
        if (sub.startsWith("/macros/") && sub.endsWith("/replay") && "POST".equals(method)) {
            String macroId = sub.substring("/macros/".length(), sub.length() - "/replay".length());
            boolean allowApproval = body.optBoolean("allowApproval", false);
            ReActAgentEngine.RunResult result = agentEngine.replayMacro(macroId, allowApproval);
            return jsonResponse(Response.Status.OK, okEnvelope(result.toJson()));
        }
        if (sub.startsWith("/macros/") && !sub.substring("/macros/".length()).contains("/")) {
            String macroId = sub.substring("/macros/".length());
            if ("DELETE".equals(method)) {
                boolean deleted = agentEngine.deleteMacro(macroId);
                return jsonResponse(deleted ? Response.Status.OK : Response.Status.NOT_FOUND,
                    okEnvelope(new JSONObject().put("id", macroId).put("deleted", deleted)));
            }
            if ("PATCH".equals(method) || "PUT".equals(method) || "POST".equals(method)) {
                JSONObject updated = agentEngine.updateMacro(
                    macroId,
                    body.has("name") ? body.optString("name") : null,
                    body.has("steps") ? body.optJSONArray("steps") : null);
                if (updated == null) {
                    return jsonResponse(Response.Status.NOT_FOUND, errorObj("macro_not_found", "Macro not found"));
                }
                return jsonResponse(Response.Status.OK, okEnvelope(updated));
            }
            JSONObject found = agentEngine.macros().find(macroId);
            if (found == null) {
                return jsonResponse(Response.Status.NOT_FOUND, errorObj("macro_not_found", "Macro not found"));
            }
            return jsonResponse(Response.Status.OK, okEnvelope(found));
        }
        if ("/memory".equals(sub)) {
            if ("POST".equals(method)) {
                AgentMemoryStore.MemoryEntry saved = memoryStore.set(
                    body.optString("key"), body.optString("value"), body.optString("kind", "fact"));
                return jsonResponse(Response.Status.OK, okEnvelope(saved.toJson()));
            }
            if ("DELETE".equals(method)) {
                String key = body.optString("key", parms.getOrDefault("key", ""));
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("deleted", memoryStore.delete(key))));
            }
            String q = parms.getOrDefault("q", "");
            JSONArray items = new JSONArray();
            for (AgentMemoryStore.MemoryEntry e : memoryStore.search(q, 50)) items.put(e.toJson());
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("count", items.length())
                .put("items", items)));
        }
        return jsonResponse(Response.Status.NOT_FOUND, errorObj("not_found", "Unknown agent endpoint"));
    }

    private Response handleSchedules(String method, JSONObject body) throws Exception {
        synchronized (lock) {
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("schedules", state.optJSONArray("schedules") != null
                    ? state.getJSONArray("schedules") : new JSONArray())));
        }
    }

    private Response handleMemory(String method, JSONObject body) throws Exception {
        if ("GET".equals(method)) {
            long total = memoryStore.count();
            return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                .put("available", true)
                .put("managementAvailable", true)
                .put("maintenanceAvailable", false)
                .put("gate", new JSONObject().put("ready", true).put("reason", "local_sqlite_wal"))
                .put("settings", new JSONObject()
                    .put("enabled", true)
                    .put("recallEnabled", true)
                    .put("automaticExtraction", false))
                .put("store", new JSONObject()
                    .put("counts", new JSONObject().put("fact", total))
                    .put("storage", new JSONObject().put("limited", false).put("bytes", memoryStore.storageBytes())))));
        }
        String op = body.optString("operation", "");
        JSONObject args = body.optJSONObject("args") != null ? body.optJSONObject("args") : new JSONObject();
        switch (op) {
            case "endpoints":
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONArray()));
            case "capture":
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("items", new JSONArray()).put("truncated", false)));
            case "query": {
                String text = args.optString("text", "");
                JSONArray items = new JSONArray();
                for (AgentMemoryStore.MemoryEntry entry : memoryStore.search(text, 50)) {
                    items.put(entry.toNativeMemoryRecord());
                }
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
                    .put("items", items)
                    .put("total", items.length())
                    .put("nextCursor", JSONObject.NULL)
                    .put("revision", 1)
                    .put("truncated", false)
                    .put("coverage", new JSONObject()
                        .put("gaps", 0)
                        .put("unresolvedLocations", 0)
                        .put("mockLocations", 0)
                        .put("continuousObservationVerified", false))));
            }
            case "get": {
                AgentMemoryStore.MemoryEntry entry = memoryStore.get(args.optString("recordId", ""));
                return jsonResponse(Response.Status.OK, okEnvelope(entry != null ? entry.toNativeMemoryRecord() : JSONObject.NULL));
            }
            case "record": {
                String kind = args.optString("kind", "fact");
                String text = args.optString("text", "");
                String key = "mem-" + UUID.randomUUID().toString().substring(0, 8);
                return jsonResponse(Response.Status.OK, okEnvelope(memoryStore.set(key, text, kind).toNativeMemoryRecord()));
            }
            case "revise": {
                String key = args.optString("recordId", "");
                JSONObject patch = args.optJSONObject("patch");
                JSONObject payload = patch != null ? patch.optJSONObject("payload") : null;
                String text = payload != null ? payload.optString("text", "") : "";
                return jsonResponse(Response.Status.OK, okEnvelope(memoryStore.set(key, text, "fact").toNativeMemoryRecord()));
            }
            case "delete": {
                boolean deleted = memoryStore.delete(args.optString("recordId", ""));
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject().put("deleted", deleted)));
            }
            default:
                return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()));
        }
    }

    private JSONArray getOrCreateSessionMessages(String sessionId) throws JSONException {
        JSONObject map = state.optJSONObject("sessionMessages");
        if (map == null) {
            map = new JSONObject();
            state.put("sessionMessages", map);
        }
        JSONArray arr = map.optJSONArray(sessionId);
        if (arr == null) {
            arr = new JSONArray();
            map.put(sessionId, arr);
        }
        return arr;
    }

    private Response handleDiscoverModels(JSONObject body) throws Exception {
        JSONObject req = body.optJSONObject("request");
        if (req == null) req = body;
        String baseUrl = req.optString("baseURL", "").trim().replaceAll("/+$", "");
        String apiKey = req.optString("apiKey", "").trim();
        String providerId = req.optString("provider", "").trim();

        synchronized (lock) {
            if (!providerId.isEmpty()) {
                JSONObject providersObj = state.optJSONObject("providersNs") != null
                    ? state.optJSONObject("providersNs").optJSONObject("providers") : null;
                JSONObject p = providersObj != null ? providersObj.optJSONObject(providerId) : null;
                if (p != null) {
                    if (baseUrl.isEmpty()) baseUrl = p.optString("baseURL", "").trim().replaceAll("/+$", "");
                    if (apiKey.isEmpty()) {
                        String envRef = p.optString("apiKeyEnv", "");
                        JSONObject creds = state.optJSONObject("credentials");
                        if (creds != null && !envRef.isEmpty()) apiKey = creds.optString(envRef, "").trim();
                    }
                }
            }
        }

        if (baseUrl.isEmpty() || (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://"))) {
            return jsonResponse(Response.Status.BAD_REQUEST,
                errorObj("invalid_base_url", NativeLocale.text("请先填写有效的服务地址。", "Enter a valid provider Base URL first.")));
        }

        String modelsUrl = baseUrl.endsWith("/models") ? baseUrl : baseUrl + "/models";
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(modelsUrl).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setRequestMethod("GET");
            if (!apiKey.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (stream != null) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = stream.read(buf)) != -1) out.write(buf, 0, n);
                stream.close();
            }
            String raw = new String(out.toByteArray(), StandardCharsets.UTF_8);
            if (code < 200 || code >= 300) {
                return jsonResponse(Response.Status.OK, errorObj("discover_failed",
                    NativeLocale.text("获取模型列表失败（HTTP " + code + "）", "Model discovery failed (HTTP " + code + ")")));
            }
            JSONArray source = null;
            if (raw.trim().startsWith("[")) {
                source = new JSONArray(raw);
            } else {
                JSONObject parsed = new JSONObject(raw);
                source = parsed.optJSONArray("data");
                if (source == null) source = parsed.optJSONArray("models");
            }
            JSONArray discovered = new JSONArray();
            if (source != null) {
                for (int i = 0; i < source.length() && discovered.length() < 120; i++) {
                    JSONObject item = source.optJSONObject(i);
                    if (item == null) continue;
                    String id = item.optString("id", item.optString("name", "")).trim();
                    if (id.isEmpty()) continue;
                    JSONObject entry = new JSONObject()
                        .put("id", id)
                        .put("name", item.optString("display_name", item.optString("name", id)));
                    if (item.has("context_window") && item.optInt("context_window") > 0) {
                        entry.put("contextWindow", item.optInt("context_window"));
                    } else if (item.has("context_length") && item.optInt("context_length") > 0) {
                        entry.put("contextWindow", item.optInt("context_length"));
                    }
                    if (item.has("max_tokens") && item.optInt("max_tokens") > 0) {
                        entry.put("maxTokens", item.optInt("max_tokens"));
                    }
                    discovered.put(entry);
                }
            }
            return jsonResponse(Response.Status.OK, okEnvelope(discovered));
        } catch (Exception e) {
            return jsonResponse(Response.Status.OK, errorObj("discover_failed",
                NativeLocale.text("获取模型列表失败：" + AgentToolRegistry.maskText(e.getMessage()),
                    "Model discovery failed: " + AgentToolRegistry.maskText(e.getMessage()))));
        }
    }

    private Response handleTools(String uri) throws Exception {
        return jsonResponse(Response.Status.OK, okEnvelope(new JSONObject()
            .put("terminals", new JSONArray())
            .put("files", new JSONArray())
            .put("tabs", new JSONArray())));
    }

    private Response handlePets(String uri) throws Exception {
        return jsonResponse(Response.Status.OK, new JSONObject()
            .put("ok", true)
            .put("pets", new JSONArray()));
    }

    private JSONObject modelsCatalogJson() throws Exception {
        JSONArray groups = new JSONArray();
        JSONObject providersObj = state.getJSONObject("providersNs").optJSONObject("providers");
        if (providersObj != null) {
            JSONArray names = providersObj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String pid = names.getString(i);
                    JSONObject p = providersObj.getJSONObject(pid);
                    JSONArray pModels = p.optJSONArray("models");
                    if (pModels == null || pModels.length() == 0) continue;
                    groups.put(new JSONObject()
                        .put("id", pid)
                        .put("name", p.optString("displayName", pid))
                        .put("models", pModels));
                }
            }
        }
        JSONObject def = defaultModelJson();
        return new JSONObject()
            .put("groups", groups)
            .put("default", def != null ? def : JSONObject.NULL);
    }

    private JSONArray flatModelsArray() throws Exception {
        JSONArray out = new JSONArray();
        JSONArray groups = modelsCatalogJson().getJSONArray("groups");
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.getJSONObject(i);
            JSONArray models = g.getJSONArray("models");
            for (int j = 0; j < models.length(); j++) {
                JSONObject m = models.getJSONObject(j);
                out.put(new JSONObject()
                    .put("provider", g.getString("id"))
                    .put("providerName", g.getString("name"))
                    .put("id", m.getString("id"))
                    .put("name", m.optString("name", m.getString("id"))));
            }
        }
        return out;
    }

    private JSONObject defaultModelJson() {
        JSONObject def = state.optJSONObject("defaultModel");
        if (def == null || def.optString("provider").isEmpty() || def.optString("model").isEmpty()) return null;
        return def;
    }

    private JSONObject activeProviderConfig() {
        synchronized (lock) {
            JSONObject def = defaultModelJson();
            if (def == null) return null;
            String pid = def.optString("provider");
            JSONObject providersNs = state.optJSONObject("providersNs");
            JSONObject providersObj = providersNs != null ? providersNs.optJSONObject("providers") : null;
            if (providersObj == null) return null;
            JSONObject p = providersObj.optJSONObject(pid);
            if (p == null) return null;
            String envRef = p.optString("apiKeyEnv", "");
            JSONObject creds = state.optJSONObject("credentials");
            String apiKey = creds != null ? creds.optString(envRef, "") : "";
            try {
                return new JSONObject()
                    .put("baseURL", p.optString("baseURL", ""))
                    .put("apiKey", apiKey)
                    .put("model", def.optString("model"));
            } catch (JSONException e) {
                return null;
            }
        }
    }

    private JSONObject idleStatus() throws JSONException {
        return new JSONObject()
            .put("phase", "idle")
            .put("error", JSONObject.NULL)
            .put("chatExecution", new JSONObject().put("quiescent", true).put("cancelRequested", false))
            .put("execution", new JSONObject().put("quiescent", true).put("cancelRequested", false));
    }

    private JSONObject findCompanion(String id) {
        JSONArray list = state.optJSONArray("companions");
        if (list == null) return null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) return item;
        }
        return null;
    }

    private JSONArray getOrCreateMessages(String id) throws JSONException {
        JSONObject map = state.getJSONObject("companionMessages");
        JSONArray arr = map.optJSONArray(id);
        if (arr == null) {
            arr = new JSONArray();
            map.put(id, arr);
        }
        return arr;
    }

    private void deleteCompanionMessage(String id, String msgId) throws JSONException {
        JSONArray arr = getOrCreateMessages(id);
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.getJSONObject(i);
            if (!msgId.equals(m.optString("id"))) next.put(m);
        }
        state.getJSONObject("companionMessages").put(id, next);
    }

    private JSONObject loadOrCreateState() {
        if (stateFile.isFile()) {
            try (FileInputStream in = new FileInputStream(stateFile)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int read;
                while ((read = in.read(buf)) != -1) out.write(buf, 0, read);
                return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        }
        return seedInitialState();
    }

    private JSONObject seedInitialState() {
        try {
            String now = Instant.now().toString();
            String welcome = NativeLocale.text(
                "你好！我是 Kaka，你的手机 AI 伙伴。有什么我可以帮你的吗？",
                "Hi! I'm Kaka, your Android AI companion. What can I help you with today?");
            JSONObject welcomeMsg = new JSONObject()
                .put("id", "welcome-1")
                .put("role", "assistant")
                .put("type", "text")
                .put("text", welcome)
                .put("createdAt", now)
                .put("status", "sent")
                .put("attachments", new JSONArray());

            JSONObject kaka = createCompanionJson(
                DEFAULT_COMPANION_ID,
                "Kaka",
                "/droy/companions/assets/kaka.png",
                NativeLocale.text("温和、聪明、贴心的日常伙伴", "Warm, thoughtful everyday companion"));
            kaka.put("lastMessage", welcomeMsg).put("lastActivityAt", now);

            JSONObject workspace = new JSONObject()
                .put("id", DEFAULT_WORKSPACE_ID)
                .put("path", new File(context.getFilesDir(), "workspace").getAbsolutePath())
                .put("title", NativeLocale.text("默认空间", "Default Space"))
                .put("sessionIds", new JSONArray())
                .put("readOnly", false);

            JSONObject root = new JSONObject()
                .put("userProfile", new JSONObject()
                    .put("name", NativeLocale.text("你", "You"))
                    .put("avatarUrl", "/droy/companions/assets/user-default.png")
                    .put("bio", ""))
                .put("companions", new JSONArray().put(kaka))
                .put("companionMessages", new JSONObject().put(DEFAULT_COMPANION_ID, new JSONArray().put(welcomeMsg)))
                .put("workspaces", new JSONArray().put(workspace))
                .put("sessions", new JSONArray())
                .put("schedules", new JSONArray())
                .put("memories", new JSONArray())
                .put("providersNs", new JSONObject().put("providers", new JSONObject()))
                .put("credentials", new JSONObject())
                .put("settingsRevision", 1)
                .put("identityConfirmed", true)
                .put("setupCompleted", true);
            return root;
        } catch (JSONException e) {
            throw new IllegalStateException("Failed to seed embedded state", e);
        }
    }

    private JSONObject createCompanionJson(String id, String name, String avatarUrl, String personality)
            throws JSONException {
        return new JSONObject()
            .put("id", id)
            .put("name", name)
            .put("avatarUrl", avatarUrl)
            .put("pinned", true)
            .put("hidden", false)
            .put("unread", 0)
            .put("status", idleStatus())
            .put("model", JSONObject.NULL)
            .put("modelInherited", true)
            .put("personality", personality)
            .put("personalityOverride", "")
            .put("behaviorStyle", "")
            .put("replyStyle", "")
            .put("behaviorStyleOverride", "")
            .put("replyStyleOverride", "")
            .put("settings", new JSONObject()
                .put("proactiveEnabled", false)
                .put("memoryEnabled", true)
                .put("allowProfanity", false)
                .put("stickerPackIds", new JSONArray()));
    }

    private void saveState() {
        try {
            File tmp = new File(stateFile.getParentFile(), STATE_FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(state.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(stateFile)) {
                try (FileOutputStream out = new FileOutputStream(stateFile)) {
                    out.write(state.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (IOException ignored) { }
    }

    private JSONObject okEnvelope(Object result) throws JSONException {
        return new JSONObject().put("ok", true).put("result", result);
    }

    private JSONObject errorObj(String code, String message) {
        try {
            return new JSONObject().put("ok", false).put("error", errorBody(code, message));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private JSONObject errorBody(String code, String message) throws JSONException {
        return new JSONObject().put("code", code).put("message", message != null ? message : code);
    }

    private Response jsonResponse(Response.Status status, JSONObject body) {
        return newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString());
    }

    private Response sseOnce(JSONObject payload) {
        String event = "data: " + payload.toString() + "\n\n";
        return newFixedLengthResponse(Response.Status.OK, "text/event-stream; charset=utf-8", event);
    }
}
