package io.droyagent.app.agent;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Schema-3 macro persistence with full CRUD (create, list, get, rename/update steps, delete)
 * and automatic secret masking on every save.
 */
public final class AgentMacroStore {
    private static final String MACROS_FILE = "agent-macros.json";
    private static final int MAX_MACROS = 40;

    private final File macrosFile;
    private final Object lock = new Object();

    public AgentMacroStore(Context context) {
        this.macrosFile = new File(context.getApplicationContext().getFilesDir(), MACROS_FILE);
    }

    public JSONArray list() {
        synchronized (lock) {
            return readArray();
        }
    }

    public JSONObject find(String macroId) {
        if (macroId == null || macroId.isEmpty()) return null;
        synchronized (lock) {
            JSONArray macros = readArray();
            for (int i = 0; i < macros.length(); i++) {
                JSONObject item = macros.optJSONObject(i);
                if (item != null && macroId.equals(item.optString("id"))) {
                    return item;
                }
            }
            return null;
        }
    }

    public JSONObject create(String name, JSONArray steps) throws JSONException {
        String id = "macro-" + UUID.randomUUID().toString().substring(0, 8);
        String now = Instant.now().toString();
        String safeName = (name != null && !name.trim().isEmpty()) ? name.trim() : id;
        JSONObject item = new JSONObject()
            .put("schemaVersion", 3)
            .put("id", id)
            .put("name", safeName)
            .put("createdAt", now)
            .put("updatedAt", now)
            .put("steps", maskSteps(steps));
        synchronized (lock) {
            JSONArray macros = readArray();
            JSONArray next = new JSONArray().put(item);
            for (int i = 0; i < macros.length() && next.length() < MAX_MACROS; i++) {
                JSONObject existing = macros.optJSONObject(i);
                if (existing != null) next.put(existing);
            }
            writeArray(next);
        }
        return item;
    }

    public JSONObject update(String macroId, String newName, JSONArray newSteps) throws JSONException {
        if (macroId == null || macroId.isEmpty()) return null;
        synchronized (lock) {
            JSONArray macros = readArray();
            JSONObject updated = null;
            JSONArray next = new JSONArray();
            for (int i = 0; i < macros.length(); i++) {
                JSONObject item = macros.optJSONObject(i);
                if (item == null) continue;
                if (macroId.equals(item.optString("id"))) {
                    if (newName != null && !newName.trim().isEmpty()) {
                        item.put("name", newName.trim());
                    }
                    if (newSteps != null) {
                        item.put("steps", maskSteps(newSteps));
                    }
                    item.put("updatedAt", Instant.now().toString());
                    updated = item;
                }
                next.put(item);
            }
            if (updated != null) {
                writeArray(next);
            }
            return updated;
        }
    }

    public boolean delete(String macroId) {
        if (macroId == null || macroId.isEmpty()) return false;
        synchronized (lock) {
            JSONArray macros = readArray();
            JSONArray next = new JSONArray();
            boolean removed = false;
            for (int i = 0; i < macros.length(); i++) {
                JSONObject item = macros.optJSONObject(i);
                if (item == null) continue;
                if (macroId.equals(item.optString("id"))) {
                    removed = true;
                    continue;
                }
                next.put(item);
            }
            if (removed) writeArray(next);
            return removed;
        }
    }

    public static JSONArray maskSteps(JSONArray steps) throws JSONException {
        JSONArray out = new JSONArray();
        if (steps == null) return out;
        for (int i = 0; i < steps.length(); i++) {
            JSONObject s = steps.optJSONObject(i);
            if (s == null) continue;
            String tool = s.optString("toolName", "").trim();
            if (tool.isEmpty()) continue;
            JSONObject args = s.optJSONObject("arguments");
            out.put(new JSONObject()
                .put("toolName", tool)
                .put("arguments", AgentToolRegistry.maskSecrets(args != null ? args : new JSONObject())));
        }
        return out;
    }

    private JSONArray readArray() {
        if (!macrosFile.isFile()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(macrosFile)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new JSONArray(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private void writeArray(JSONArray array) {
        try {
            File tmp = new File(macrosFile.getParentFile(), MACROS_FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(array.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(macrosFile)) {
                try (FileOutputStream out = new FileOutputStream(macrosFile)) {
                    out.write(array.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (IOException ignored) { }
    }
}
