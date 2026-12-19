package io.droyagent.androiduse;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Narrow bridge exposing read-only UI tree snapshots and explicit gesture/global/text
 * actions from the active {@link DroyAccessibilityService} to the local Portal API.
 * Enforces live service availability and bounds input parameters on every call.
 */
public final class PortalAccessibilityBridge {
    private static final int MAX_NODES = 350;
    private static final int MAX_DEPTH = 28;
    private static final long GESTURE_TIMEOUT_MS = 5000L;

    private PortalAccessibilityBridge() {}

    public static boolean isConnected(Context context) {
        return DroyAccessibilityService.current(context) != null;
    }

    public static JSONObject phoneState(Context context) throws JSONException {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        JSONObject out = new JSONObject();
        out.put("accessibilityConnected", service != null);
        if (service == null) {
            out.put("packageName", JSONObject.NULL);
            out.put("activityName", JSONObject.NULL);
            return out;
        }
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        try {
            if (root != null) {
                CharSequence pkg = root.getPackageName();
                out.put("packageName", pkg != null ? pkg.toString() : JSONObject.NULL);
                out.put("windowId", root.getWindowId());
            } else {
                out.put("packageName", JSONObject.NULL);
            }
        } finally {
            if (root != null) root.recycle();
        }
        return out;
    }

    public static JSONObject dumpTree(Context context, boolean full) throws JSONException {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        JSONObject result = new JSONObject();
        if (service == null) {
            result.put("connected", false);
            result.put("error", "accessibility_not_connected");
            result.put("nodes", new JSONArray());
            return result;
        }
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        JSONArray nodes = new JSONArray();
        int[] counter = new int[]{0};
        try {
            if (root != null) {
                CharSequence pkg = root.getPackageName();
                result.put("packageName", pkg != null ? pkg.toString() : JSONObject.NULL);
                traverse(root, 0, full, nodes, counter);
            } else {
                result.put("packageName", JSONObject.NULL);
            }
        } finally {
            if (root != null) root.recycle();
        }
        result.put("connected", true);
        result.put("nodeCount", nodes.length());
        result.put("truncated", counter[0] >= MAX_NODES);
        result.put("nodes", nodes);
        return result;
    }

    private static void traverse(AccessibilityNodeInfo node, int depth, boolean full,
                                 JSONArray out, int[] counter) throws JSONException {
        if (node == null || depth > MAX_DEPTH || counter[0] >= MAX_NODES) return;
        counter[0]++;
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        String text = charSeq(node.getText());
        String desc = charSeq(node.getContentDescription());
        String viewId = charSeq(node.getViewIdResourceName());
        boolean interactive = node.isClickable() || node.isLongClickable()
            || node.isEditable() || node.isCheckable() || node.isScrollable();

        if (full || interactive || !text.isEmpty() || !desc.isEmpty()) {
            JSONObject item = new JSONObject();
            item.put("index", out.length());
            item.put("className", charSeq(node.getClassName()));
            if (!text.isEmpty()) item.put("text", text);
            if (!desc.isEmpty()) item.put("contentDescription", desc);
            if (!viewId.isEmpty()) item.put("resourceId", viewId);
            item.put("bounds", new JSONObject()
                .put("left", bounds.left)
                .put("top", bounds.top)
                .put("right", bounds.right)
                .put("bottom", bounds.bottom));
            item.put("centerX", bounds.centerX());
            item.put("centerY", bounds.centerY());
            item.put("clickable", node.isClickable());
            item.put("editable", node.isEditable());
            item.put("scrollable", node.isScrollable());
            item.put("checked", node.isChecked());
            item.put("focused", node.isFocused());
            if (full) {
                item.put("enabled", node.isEnabled());
                item.put("longClickable", node.isLongClickable());
                item.put("selected", node.isSelected());
                item.put("password", node.isPassword());
            }
            out.put(item);
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount && counter[0] < MAX_NODES; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                traverse(child, depth + 1, full, out, counter);
            } finally {
                child.recycle();
            }
        }
    }

    public static boolean tap(Context context, float x, float y, long durationMs) {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null || !Float.isFinite(x) || !Float.isFinite(y) || x < 0f || y < 0f) {
            return false;
        }
        long clamped = Math.max(20L, Math.min(durationMs, 3000L));
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0L, clamped))
            .build();
        return dispatchAndAwait(service, gesture);
    }

    public static boolean swipe(Context context, float startX, float startY,
                                float endX, float endY, long durationMs) {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null
                || !Float.isFinite(startX) || !Float.isFinite(startY)
                || !Float.isFinite(endX) || !Float.isFinite(endY)
                || startX < 0f || startY < 0f || endX < 0f || endY < 0f) {
            return false;
        }
        long clamped = Math.max(50L, Math.min(durationMs, 5000L));
        Path path = new Path();
        path.moveTo(startX, startY);
        path.lineTo(endX, endY);
        GestureDescription gesture = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0L, clamped))
            .build();
        return dispatchAndAwait(service, gesture);
    }

    public static boolean performGlobal(Context context, String actionName) {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null || actionName == null) return false;
        int code;
        switch (actionName.trim().toLowerCase()) {
            case "back": code = AccessibilityService.GLOBAL_ACTION_BACK; break;
            case "home": code = AccessibilityService.GLOBAL_ACTION_HOME; break;
            case "recents":
            case "recent": code = AccessibilityService.GLOBAL_ACTION_RECENTS; break;
            case "notifications": code = AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS; break;
            case "quick_settings": code = AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS; break;
            case "power_dialog": code = AccessibilityService.GLOBAL_ACTION_POWER_DIALOG; break;
            case "lock_screen":
                code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN : -1;
                break;
            case "take_screenshot":
                code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT : -1;
                break;
            default:
                return false;
        }
        return code >= 0 && service.performGlobalAction(code);
    }

    public static boolean inputText(Context context, String text, boolean clearFirst) {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null || text == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) return false;
        try {
            AccessibilityNodeInfo target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (target == null) {
                target = findFirstEditable(root, 0);
            }
            if (target == null) return false;
            try {
                String value = clearFirst ? text : (charSeq(target.getText()) + text);
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
                return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            } finally {
                target.recycle();
            }
        } finally {
            root.recycle();
        }
    }

    private static AccessibilityNodeInfo findFirstEditable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > MAX_DEPTH) return null;
        if (node.isEditable() && node.isEnabled()) {
            return AccessibilityNodeInfo.obtain(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                AccessibilityNodeInfo found = findFirstEditable(child, depth + 1);
                if (found != null) return found;
            } finally {
                child.recycle();
            }
        }
        return null;
    }

    public static JSONObject tapElement(Context context, String query, String resourceId,
                                        boolean exact, int matchIndex, long durationMs) throws JSONException {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        JSONObject out = new JSONObject();
        if (service == null) {
            return out.put("ok", false).put("error", "accessibility_not_connected");
        }
        String q = query == null ? "" : query.trim();
        String rid = resourceId == null ? "" : resourceId.trim();
        if (q.isEmpty() && rid.isEmpty()) {
            return out.put("ok", false).put("error", "query_or_resource_id_required");
        }
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) {
            return out.put("ok", false).put("error", "active_window_unavailable");
        }
        java.util.List<AccessibilityNodeInfo> matches = new java.util.ArrayList<>();
        try {
            collectMatches(root, q, rid, exact, false, 0, matches);
            if (matches.isEmpty()) {
                return out.put("ok", false).put("error", "element_not_found")
                    .put("query", q).put("resourceId", rid);
            }
            int idx = Math.max(0, Math.min(matchIndex, matches.size() - 1));
            AccessibilityNodeInfo target = matches.get(idx);
            Rect bounds = new Rect();
            target.getBoundsInScreen(bounds);
            String label = !charSeq(target.getText()).isEmpty()
                ? charSeq(target.getText()) : charSeq(target.getContentDescription());
            String method = "action_click";
            boolean ok = performClickOnNodeOrAncestor(target);
            if (!ok && !bounds.isEmpty()) {
                method = "gesture_tap";
                ok = tap(context, bounds.centerX(), bounds.centerY(), durationMs);
            }
            return out.put("ok", ok)
                .put("method", method)
                .put("matchCount", matches.size())
                .put("selectedIndex", idx)
                .put("label", label)
                .put("resourceId", charSeq(target.getViewIdResourceName()))
                .put("centerX", bounds.centerX())
                .put("centerY", bounds.centerY());
        } finally {
            for (AccessibilityNodeInfo node : matches) node.recycle();
            root.recycle();
        }
    }

    public static JSONObject inputTextInElement(Context context, String query, String resourceId,
                                                  boolean exact, int matchIndex, String text,
                                                  boolean clearFirst) throws JSONException {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        JSONObject out = new JSONObject();
        if (service == null) {
            return out.put("ok", false).put("error", "accessibility_not_connected");
        }
        if (text == null) {
            return out.put("ok", false).put("error", "text_required");
        }
        String q = query == null ? "" : query.trim();
        String rid = resourceId == null ? "" : resourceId.trim();
        if (q.isEmpty() && rid.isEmpty()) {
            boolean done = inputText(context, text, clearFirst);
            return out.put("ok", done)
                .put("method", "focused_input")
                .put("length", text.length())
                .put("clear", clearFirst);
        }
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) {
            return out.put("ok", false).put("error", "active_window_unavailable");
        }
        java.util.List<AccessibilityNodeInfo> matches = new java.util.ArrayList<>();
        try {
            collectMatches(root, q, rid, exact, true, 0, matches);
            if (matches.isEmpty()) {
                collectMatches(root, q, rid, exact, false, 0, matches);
            }
            if (matches.isEmpty()) {
                return out.put("ok", false).put("error", "element_not_found")
                    .put("query", q).put("resourceId", rid);
            }
            int idx = Math.max(0, Math.min(matchIndex, matches.size() - 1));
            AccessibilityNodeInfo target = matches.get(idx);
            if (!target.isEditable()) {
                AccessibilityNodeInfo editableChild = findFirstEditable(target, 0);
                if (editableChild != null) {
                    target = editableChild;
                    matches.add(editableChild);
                }
            }
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            String value = clearFirst ? text : (charSeq(target.getText()) + text);
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
            boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            Rect bounds = new Rect();
            target.getBoundsInScreen(bounds);
            return out.put("ok", ok)
                .put("matchCount", matches.size())
                .put("selectedIndex", idx)
                .put("resourceId", charSeq(target.getViewIdResourceName()))
                .put("length", text.length())
                .put("clear", clearFirst)
                .put("centerX", bounds.centerX())
                .put("centerY", bounds.centerY());
        } finally {
            for (AccessibilityNodeInfo node : matches) node.recycle();
            root.recycle();
        }
    }

    private static void collectMatches(AccessibilityNodeInfo node, String query, String resourceId,
                                       boolean exact, boolean editableOnly, int depth,
                                       java.util.List<AccessibilityNodeInfo> out) {
        if (node == null || depth > MAX_DEPTH || out.size() >= 25) return;
        boolean matches = (!editableOnly || node.isEditable())
            && nodeMatches(node, query, resourceId, exact);
        if (matches) {
            out.add(AccessibilityNodeInfo.obtain(node));
        }
        int childCount = node.getChildCount();
        for (int i = 0; i < childCount && out.size() < 25; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                collectMatches(child, query, resourceId, exact, editableOnly, depth + 1, out);
            } finally {
                child.recycle();
            }
        }
    }

    private static boolean nodeMatches(AccessibilityNodeInfo node, String query, String resourceId, boolean exact) {
        String text = charSeq(node.getText());
        String desc = charSeq(node.getContentDescription());
        String hint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? charSeq(node.getHintText()) : "";
        String rid = charSeq(node.getViewIdResourceName());
        boolean ridOk = resourceId.isEmpty() || matchesString(rid, resourceId, exact);
        boolean queryOk = query.isEmpty()
            || matchesString(text, query, exact)
            || matchesString(desc, query, exact)
            || matchesString(hint, query, exact);
        return ridOk && queryOk;
    }

    private static boolean matchesString(String candidate, String target, boolean exact) {
        if (candidate.isEmpty()) return false;
        return exact
            ? candidate.equalsIgnoreCase(target)
            : candidate.toLowerCase(java.util.Locale.ROOT).contains(target.toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean performClickOnNodeOrAncestor(AccessibilityNodeInfo start) {
        AccessibilityNodeInfo current = AccessibilityNodeInfo.obtain(start);
        for (int hops = 0; hops < 6 && current != null; hops++) {
            if (current.isClickable() && current.isEnabled()) {
                boolean ok = current.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                current.recycle();
                return ok;
            }
            AccessibilityNodeInfo parent = current.getParent();
            current.recycle();
            current = parent;
        }
        if (current != null) current.recycle();
        return false;
    }

    public static JSONObject waitForElement(Context context, String query, String resourceId,
                                            boolean exact, long timeoutMs, long pollIntervalMs,
                                            java.util.function.BooleanSupplier shouldCancel) throws JSONException {
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        JSONObject out = new JSONObject();
        if (service == null) {
            return out.put("ok", false).put("error", "accessibility_not_connected");
        }
        String q = query == null ? "" : query.trim();
        String rid = resourceId == null ? "" : resourceId.trim();
        if (q.isEmpty() && rid.isEmpty()) {
            return out.put("ok", false).put("error", "query_or_resource_id_required");
        }
        long boundedTimeout = Math.max(500L, Math.min(timeoutMs, 30000L));
        long boundedPoll = Math.max(150L, Math.min(pollIntervalMs, 2000L));
        long start = System.currentTimeMillis();
        int attempts = 0;

        while (true) {
            if (shouldCancel != null && shouldCancel.getAsBoolean()) {
                return out.put("ok", false).put("error", "cancelled")
                    .put("attempts", attempts)
                    .put("elapsedMs", System.currentTimeMillis() - start);
            }
            attempts++;
            AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
            if (root != null) {
                java.util.List<AccessibilityNodeInfo> matches = new java.util.ArrayList<>();
                try {
                    collectMatches(root, q, rid, exact, false, 0, matches);
                    if (!matches.isEmpty()) {
                        AccessibilityNodeInfo first = matches.get(0);
                        Rect bounds = new Rect();
                        first.getBoundsInScreen(bounds);
                        String label = !charSeq(first.getText()).isEmpty()
                            ? charSeq(first.getText()) : charSeq(first.getContentDescription());
                        return out.put("ok", true)
                            .put("found", true)
                            .put("matchCount", matches.size())
                            .put("attempts", attempts)
                            .put("elapsedMs", System.currentTimeMillis() - start)
                            .put("label", label)
                            .put("resourceId", charSeq(first.getViewIdResourceName()))
                            .put("centerX", bounds.centerX())
                            .put("centerY", bounds.centerY());
                    }
                } finally {
                    for (AccessibilityNodeInfo n : matches) n.recycle();
                    root.recycle();
                }
            }
            long elapsed = System.currentTimeMillis() - start;
            if (elapsed >= boundedTimeout) {
                return out.put("ok", false)
                    .put("found", false)
                    .put("error", "element_timeout")
                    .put("query", q)
                    .put("resourceId", rid)
                    .put("attempts", attempts)
                    .put("elapsedMs", elapsed);
            }
            try {
                Thread.sleep(Math.min(boundedPoll, boundedTimeout - elapsed));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return out.put("ok", false).put("error", "cancelled")
                    .put("attempts", attempts)
                    .put("elapsedMs", System.currentTimeMillis() - start);
            }
        }
    }

    private static boolean dispatchAndAwait(DroyAccessibilityService service, GestureDescription gesture) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean completed = new AtomicBoolean(false);
        boolean started = service.dispatchGesture(gesture, new AccessibilityService.GestureResultCallback() {
            @Override public void onCompleted(GestureDescription gestureDescription) {
                completed.set(true);
                latch.countDown();
            }
            @Override public void onCancelled(GestureDescription gestureDescription) {
                completed.set(false);
                latch.countDown();
            }
        }, null);
        if (!started) return false;
        try {
            latch.await(GESTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return completed.get();
    }

    /**
     * Launch an app using the active AccessibilityService context when available
     * to improve reliability under Android 10+ background activity launch limits.
     */
    public static boolean launchPackageFromService(Context context, String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) return false;
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        Context launchCtx = service != null ? service : context;
        android.content.Intent intent = launchCtx.getPackageManager().getLaunchIntentForPackage(packageName.trim());
        if (intent == null) return false;
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
        launchCtx.startActivity(intent);
        return true;
    }

    /** Set text on the first visible editable node in the active window. */
    public static boolean findFirstEditTextAndSetText(Context context, String text) {
        if (text == null) return false;
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) return false;
        try {
            AccessibilityNodeInfo edit = findFirstEditable(root, 0);
            if (edit == null) return false;
            try {
                edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
                return edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            } finally {
                edit.recycle();
            }
        } finally {
            root.recycle();
        }
    }

    /** Find the first enabled clickable node (or clickable ancestor) matching any keyword. */
    public static boolean findAndClickByKeywords(Context context, java.util.List<String> keywords) {
        if (keywords == null || keywords.isEmpty()) return false;
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) return false;
        try {
            return clickByKeywordsRecursive(root, keywords, 0);
        } finally {
            root.recycle();
        }
    }

    private static boolean clickByKeywordsRecursive(AccessibilityNodeInfo node, java.util.List<String> keywords, int depth) {
        if (node == null || depth > MAX_DEPTH) return false;
        String desc = charSeq(node.getContentDescription()).toLowerCase(java.util.Locale.ROOT);
        String text = charSeq(node.getText()).toLowerCase(java.util.Locale.ROOT);
        for (String kw : keywords) {
            if (kw == null || kw.isEmpty()) continue;
            String needle = kw.toLowerCase(java.util.Locale.ROOT);
            if (desc.contains(needle) || text.contains(needle)) {
                if (performClickOnNodeOrAncestor(node)) return true;
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                if (clickByKeywordsRecursive(child, keywords, depth + 1)) return true;
            } finally {
                child.recycle();
            }
        }
        return false;
    }

    /** Return true if any node in the active window matches one of the supplied keywords. */
    public static boolean hasNodeMatchingKeywords(Context context, java.util.List<String> keywords) {
        if (keywords == null || keywords.isEmpty()) return false;
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) return false;
        try {
            return hasKeywordRecursive(root, keywords, 0);
        } finally {
            root.recycle();
        }
    }

    private static boolean hasKeywordRecursive(AccessibilityNodeInfo node, java.util.List<String> keywords, int depth) {
        if (node == null || depth > MAX_DEPTH) return false;
        String desc = charSeq(node.getContentDescription()).toLowerCase(java.util.Locale.ROOT);
        String text = charSeq(node.getText()).toLowerCase(java.util.Locale.ROOT);
        for (String kw : keywords) {
            if (kw == null || kw.isEmpty()) continue;
            String needle = kw.toLowerCase(java.util.Locale.ROOT);
            if (desc.contains(needle) || text.contains(needle)) return true;
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                if (hasKeywordRecursive(child, keywords, depth + 1)) return true;
            } finally {
                child.recycle();
            }
        }
        return false;
    }

    /** Collect visible non-editable text lines from the active window, filtering noise & duplicates. */
    public static java.util.List<String> collectVisibleNonClickableTexts(
            Context context, String expectedPackage, java.util.Set<String> uiNoise) {
        java.util.List<String> out = new java.util.ArrayList<>();
        DroyAccessibilityService service = DroyAccessibilityService.current(context);
        if (service == null) return out;
        AccessibilityNodeInfo root = service.getRootInActiveContentWindow();
        if (root == null) return out;
        try {
            String activePkg = charSeq(root.getPackageName());
            if (expectedPackage != null && !expectedPackage.isEmpty() && !activePkg.equals(expectedPackage)) {
                return out;
            }
            java.util.Set<String> noiseLower = new java.util.HashSet<>();
            if (uiNoise != null) {
                for (String n : uiNoise) {
                    if (n != null && !n.isEmpty()) noiseLower.add(n.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
            java.util.LinkedHashSet<String> dedup = new java.util.LinkedHashSet<>();
            collectTextsRecursive(root, noiseLower, dedup, 0);
            out.addAll(dedup);
        } finally {
            root.recycle();
        }
        return out;
    }

    private static void collectTextsRecursive(AccessibilityNodeInfo node, java.util.Set<String> noiseLower,
                                              java.util.LinkedHashSet<String> out, int depth) {
        if (node == null || depth > MAX_DEPTH || out.size() >= 180) return;
        if (!node.isEditable()) {
            String text = charSeq(node.getText()).trim();
            if (text.length() >= 2 && !noiseLower.contains(text.toLowerCase(java.util.Locale.ROOT))) {
                out.add(text);
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count && out.size() < 180; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                collectTextsRecursive(child, noiseLower, out, depth + 1);
            } finally {
                child.recycle();
            }
        }
    }

    private static String charSeq(CharSequence seq) {
        return seq == null ? "" : seq.toString();
    }
}
