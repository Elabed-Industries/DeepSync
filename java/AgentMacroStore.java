package app.stark.alfred;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Schema-3 macro persistence with automatic secret masking on every save.
 */
public final class AgentMacroStore {
    private static final String MACROS_FILE = "agent-macros.json";
    private static final int MAX_MACROS = 40;
    private static final Set<String> SECRET_KEYS = Set.of(
        "password", "passwd", "secret", "token", "apikey", "api_key",
        "authorization", "credential", "pin", "otp", "passcode", "cookie"
    );
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern SK_PATTERN = Pattern.compile("\\bsk-[A-Za-z0-9_-]{12,}\\b");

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
            out.put(maskSecrets(s));
        }
        return out;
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
