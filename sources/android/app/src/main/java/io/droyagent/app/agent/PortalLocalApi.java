package io.droyagent.app.agent;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import fi.iki.elonen.NanoHTTPD;
import io.droyagent.androiduse.PortalAccessibilityBridge;
import io.droyagent.app.BuildConfig;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * DroidRun Portal local HTTP API contract served on 127.0.0.1 by EmbeddedRuntimeServer.
 * Delegates real device inspection and actions to PackageManager and PortalAccessibilityBridge.
 */
public final class PortalLocalApi {
    private final Context context;

    public PortalLocalApi(Context context) {
        this.context = context.getApplicationContext();
    }

    public static boolean isPortalPath(String uri) {
        return "/ping".equals(uri)
            || "/version".equals(uri)
            || "/packages".equals(uri)
            || "/state".equals(uri)
            || "/state_full".equals(uri)
            || "/a11y_tree".equals(uri)
            || "/a11y_tree_full".equals(uri)
            || "/phone_state".equals(uri)
            || "/tap".equals(uri)
            || "/wait_element".equals(uri)
            || "/tap_element".equals(uri)
            || "/type_element".equals(uri)
            || "/swipe".equals(uri)
            || "/global".equals(uri)
            || "/app".equals(uri)
            || "/keyboard/input".equals(uri)
            || "/keyboard/clear".equals(uri)
            || "/keyboard/key".equals(uri);
    }

    public NanoHTTPD.Response handle(String uri, String method, JSONObject body) throws JSONException {
        switch (uri) {
            case "/ping":
                return json(NanoHTTPD.Response.Status.OK, new JSONObject()
                    .put("status", "ok")
                    .put("service", "droy-portal-local")
                    .put("version", BuildConfig.VERSION_NAME)
                    .put("accessibilityConnected", PortalAccessibilityBridge.isConnected(context)));

            case "/version":
                return json(NanoHTTPD.Response.Status.OK, new JSONObject()
                    .put("status", "ok")
                    .put("version", BuildConfig.VERSION_NAME)
                    .put("protocol", "droidrun-portal-v1"));

            case "/packages":
                return json(NanoHTTPD.Response.Status.OK, packagesJson());

            case "/phone_state":
                return json(NanoHTTPD.Response.Status.OK, PortalAccessibilityBridge.phoneState(context));

            case "/state":
            case "/a11y_tree":
                return json(NanoHTTPD.Response.Status.OK, PortalAccessibilityBridge.dumpTree(context, false));

            case "/state_full":
            case "/a11y_tree_full":
                return json(NanoHTTPD.Response.Status.OK, PortalAccessibilityBridge.dumpTree(context, true));

            case "/wait_element": {
                if (!"POST".equals(method)) return methodNotAllowed();
                JSONObject res = PortalAccessibilityBridge.waitForElement(
                    context,
                    body.optString("text", body.optString("query", "")),
                    body.optString("resourceId", ""),
                    body.optBoolean("exact", false),
                    body.optLong("timeoutMs", 8000L),
                    body.optLong("pollIntervalMs", 400L),
                    null);
                return json(res.optBoolean("ok", false) ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT, res);
            }

            case "/tap_element": {
                if (!"POST".equals(method)) return methodNotAllowed();
                JSONObject res = PortalAccessibilityBridge.tapElement(
                    context,
                    body.optString("text", body.optString("query", "")),
                    body.optString("resourceId", ""),
                    body.optBoolean("exact", false),
                    body.optInt("index", 0),
                    body.optLong("duration", 100L));
                return json(res.optBoolean("ok", false) ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT, res);
            }

            case "/type_element": {
                if (!"POST".equals(method)) return methodNotAllowed();
                JSONObject res = PortalAccessibilityBridge.inputTextInElement(
                    context,
                    body.optString("query", ""),
                    body.optString("resourceId", ""),
                    body.optBoolean("exact", false),
                    body.optInt("index", 0),
                    body.optString("text", ""),
                    body.optBoolean("clear", false));
                return json(res.optBoolean("ok", false) ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT, res);
            }

            case "/tap": {
                if (!"POST".equals(method)) return methodNotAllowed();
                float x = (float) body.optDouble("x", -1);
                float y = (float) body.optDouble("y", -1);
                long dur = body.optLong("duration", 100L);
                boolean ok = PortalAccessibilityBridge.tap(context, x, y, dur);
                return json(ok ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT,
                    new JSONObject().put("ok", ok).put("action", "tap"));
            }

            case "/swipe": {
                if (!"POST".equals(method)) return methodNotAllowed();
                float sx = (float) body.optDouble("startX", -1);
                float sy = (float) body.optDouble("startY", -1);
                float ex = (float) body.optDouble("endX", -1);
                float ey = (float) body.optDouble("endY", -1);
                long dur = body.optLong("duration", 350L);
                boolean ok = PortalAccessibilityBridge.swipe(context, sx, sy, ex, ey, dur);
                return json(ok ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT,
                    new JSONObject().put("ok", ok).put("action", "swipe"));
            }

            case "/global": {
                if (!"POST".equals(method)) return methodNotAllowed();
                String action = body.optString("action", "");
                boolean ok = PortalAccessibilityBridge.performGlobal(context, action);
                return json(ok ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT,
                    new JSONObject().put("ok", ok).put("action", action));
            }

            case "/app": {
                if (!"POST".equals(method)) return methodNotAllowed();
                String pkg = body.optString("package", body.optString("packageName", "")).trim();
                Intent launch = pkg.isEmpty() ? null : context.getPackageManager().getLaunchIntentForPackage(pkg);
                if (launch == null) {
                    return json(NanoHTTPD.Response.Status.NOT_FOUND,
                        new JSONObject().put("ok", false).put("error", "app_not_found"));
                }
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launch);
                return json(NanoHTTPD.Response.Status.OK, new JSONObject().put("ok", true).put("package", pkg));
            }

            case "/keyboard/input": {
                if (!"POST".equals(method)) return methodNotAllowed();
                String text = body.optString("text", "");
                boolean clear = body.optBoolean("clear", false);
                boolean ok = PortalAccessibilityBridge.inputText(context, text, clear);
                return json(ok ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT,
                    new JSONObject().put("ok", ok).put("clear", clear).put("length", text.length()));
            }

            case "/keyboard/clear": {
                if (!"POST".equals(method)) return methodNotAllowed();
                boolean ok = PortalAccessibilityBridge.inputText(context, "", true);
                return json(ok ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.CONFLICT,
                    new JSONObject().put("ok", ok));
            }

            case "/keyboard/key": {
                if (!"POST".equals(method)) return methodNotAllowed();
                String key = body.optString("key", "").trim().toLowerCase();
                boolean ok = "back".equals(key) && PortalAccessibilityBridge.performGlobal(context, "back");
                return json(ok ? NanoHTTPD.Response.Status.OK : NanoHTTPD.Response.Status.BAD_REQUEST,
                    new JSONObject().put("ok", ok).put("key", key));
            }

            default:
                return json(NanoHTTPD.Response.Status.NOT_FOUND, new JSONObject().put("ok", false).put("error", "not_found"));
        }
    }

    private JSONObject packagesJson() throws JSONException {
        PackageManager pm = context.getPackageManager();
        JSONArray list = new JSONArray();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        for (ApplicationInfo app : apps) {
            if (pm.getLaunchIntentForPackage(app.packageName) == null) continue;
            list.put(new JSONObject()
                .put("packageName", app.packageName)
                .put("label", String.valueOf(pm.getApplicationLabel(app))));
        }
        return new JSONObject().put("ok", true).put("count", list.length()).put("packages", list);
    }

    private static NanoHTTPD.Response methodNotAllowed() throws JSONException {
        return json(NanoHTTPD.Response.Status.METHOD_NOT_ALLOWED,
            new JSONObject().put("ok", false).put("error", "method_not_allowed"));
    }

    private static NanoHTTPD.Response json(NanoHTTPD.Response.Status status, JSONObject body) {
        return NanoHTTPD.newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString());
    }
}
