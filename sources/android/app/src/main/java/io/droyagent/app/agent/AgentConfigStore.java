package io.droyagent.app.agent;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Isolated product configuration for Agentic Studio & DroidRun Portal integration.
 * Never returns plaintext portalToken in publicSnapshot().
 */
public final class AgentConfigStore {
    private static final String PREFS_NAME = "droy_agent_studio_config";
    private static final String KEY_AGENT_MODE = "agent_mode";
    private static final String KEY_REQUIRE_APPROVAL = "require_approval";
    private static final String KEY_MAX_STEPS = "max_steps";
    private static final String KEY_PORTAL_URL = "portal_url";
    private static final String KEY_PORTAL_TOKEN = "portal_token";
    private static final String KEY_PORTAL_TIMEOUT_MS = "portal_timeout_ms";
    private static final String KEY_ALLOW_LOCAL_PORTAL = "allow_local_portal_api";

    private final SharedPreferences prefs;

    public AgentConfigStore(Context context) {
        this.prefs = context.getApplicationContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isAgentModeEnabled() {
        return prefs.getBoolean(KEY_AGENT_MODE, true);
    }

    public boolean isRequireApproval() {
        return prefs.getBoolean(KEY_REQUIRE_APPROVAL, true);
    }

    public int getMaxSteps() {
        return Math.max(1, Math.min(prefs.getInt(KEY_MAX_STEPS, 10), 30));
    }

    public String getPortalBaseUrl() {
        return prefs.getString(KEY_PORTAL_URL, "").trim().replaceAll("/+$", "");
    }

    public String getPortalToken() {
        return prefs.getString(KEY_PORTAL_TOKEN, "").trim();
    }

    public boolean hasPortalToken() {
        return !getPortalToken().isEmpty();
    }

    public int getPortalTimeoutMs() {
        return Math.max(2000, Math.min(prefs.getInt(KEY_PORTAL_TIMEOUT_MS, 10000), 60000));
    }

    public boolean isLocalPortalApiEnabled() {
        return prefs.getBoolean(KEY_ALLOW_LOCAL_PORTAL, true);
    }

    public void update(JSONObject body) {
        SharedPreferences.Editor editor = prefs.edit();
        if (body.has("agentMode")) editor.putBoolean(KEY_AGENT_MODE, body.optBoolean("agentMode", true));
        if (body.has("requireApproval")) editor.putBoolean(KEY_REQUIRE_APPROVAL, body.optBoolean("requireApproval", true));
        if (body.has("maxSteps")) {
            int steps = Math.max(1, Math.min(body.optInt("maxSteps", 10), 30));
            editor.putInt(KEY_MAX_STEPS, steps);
        }
        if (body.has("portalBaseUrl")) {
            String url = body.optString("portalBaseUrl", "").trim().replaceAll("/+$", "");
            if (url.isEmpty() || url.startsWith("http://") || url.startsWith("https://")) {
                editor.putString(KEY_PORTAL_URL, url);
            }
        }
        if (body.has("portalToken")) {
            String tok = body.optString("portalToken", "").trim();
            if (!"***".equals(tok)) {
                editor.putString(KEY_PORTAL_TOKEN, tok);
            }
        }
        if (body.has("clearPortalToken") && body.optBoolean("clearPortalToken", false)) {
            editor.remove(KEY_PORTAL_TOKEN);
        }
        if (body.has("portalTimeoutMs")) {
            int timeout = Math.max(2000, Math.min(body.optInt("portalTimeoutMs", 10000), 60000));
            editor.putInt(KEY_PORTAL_TIMEOUT_MS, timeout);
        }
        if (body.has("localPortalApiEnabled")) {
            editor.putBoolean(KEY_ALLOW_LOCAL_PORTAL, body.optBoolean("localPortalApiEnabled", true));
        }
        editor.apply();
    }

    /** Returns safe configuration snapshot without leaking the stored portal token. */
    public JSONObject publicSnapshot() throws JSONException {
        return new JSONObject()
            .put("agentMode", isAgentModeEnabled())
            .put("requireApproval", isRequireApproval())
            .put("maxSteps", getMaxSteps())
            .put("portalBaseUrl", getPortalBaseUrl())
            .put("portalTokenConfigured", hasPortalToken())
            .put("portalTimeoutMs", getPortalTimeoutMs())
            .put("localPortalApiEnabled", isLocalPortalApiEnabled());
    }
}
