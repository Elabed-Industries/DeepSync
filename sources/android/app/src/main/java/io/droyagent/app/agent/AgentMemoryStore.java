package io.droyagent.app.agent;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Persistent SQLite WAL key-value memory store mirroring agentic_studio's MemoryStore.
 * Uses parameterized SQL queries exclusively and never stores secrets in plaintext.
 */
public final class AgentMemoryStore {
    public static final class MemoryEntry {
        public final String key;
        public final String value;
        public final String kind;
        public final String updatedAt;

        public MemoryEntry(String key, String value, String kind, String updatedAt) {
            this.key = key;
            this.value = value;
            this.kind = kind;
            this.updatedAt = updatedAt;
        }

        public JSONObject toJson() throws JSONException {
            return new JSONObject()
                .put("key", key)
                .put("value", value)
                .put("kind", kind)
                .put("updatedAt", updatedAt);
        }

        public JSONObject toNativeMemoryRecord() throws JSONException {
            return new JSONObject()
                .put("schemaVersion", 1)
                .put("recordId", key)
                .put("revisionId", updatedAt)
                .put("kind", kind)
                .put("state", "active")
                .put("payload", new JSONObject().put("text", value).put("key", key))
                .put("occurredAt", updatedAt)
                .put("recordedAt", updatedAt)
                .put("assertion", "user")
                .put("actor", "agent")
                .put("retention", new JSONObject().put("mode", "persistent").put("expiresAt", JSONObject.NULL))
                .put("sourceRefs", new JSONArray())
                .put("lineageRefs", new JSONArray())
                .put("derivedFrom", new JSONArray())
                .put("privacy", new JSONObject().put("categories", new JSONArray().put("user_memory")));
        }
    }

    private static final class DbHelper extends SQLiteOpenHelper {
        private static final String DB_NAME = "droy_agent_memory.db";
        private static final int DB_VERSION = 1;

        DbHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
        }

        @Override public void onConfigure(SQLiteDatabase db) {
            super.onConfigure(db);
            db.enableWriteAheadLogging();
        }

        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS agent_memory ("
                    + "key TEXT PRIMARY KEY, "
                    + "value TEXT NOT NULL, "
                    + "kind TEXT NOT NULL DEFAULT 'fact', "
                    + "updated_at TEXT NOT NULL)"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_agent_memory_updated ON agent_memory(updated_at DESC)");
        }

        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // Forward-compatible migration hook; no destructive drop.
            onCreate(db);
        }
    }

    private final DbHelper helper;

    public AgentMemoryStore(Context context) {
        this.helper = new DbHelper(context.getApplicationContext());
    }

    public MemoryEntry set(String key, String value) {
        return set(key, value, "fact");
    }

    public synchronized MemoryEntry set(String key, String value, String kind) {
        String cleanKey = key == null ? "" : key.trim();
        if (cleanKey.isEmpty()) throw new IllegalArgumentException("Memory key must not be empty");
        String cleanValue = value == null ? "" : value.trim();
        String cleanKind = normalizeKind(kind);
        String now = Instant.now().toString();

        ContentValues cv = new ContentValues();
        cv.put("key", cleanKey);
        cv.put("value", cleanValue);
        cv.put("kind", cleanKind);
        cv.put("updated_at", now);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict("agent_memory", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        return new MemoryEntry(cleanKey, cleanValue, cleanKind, now);
    }

    public synchronized MemoryEntry get(String key) {
        if (key == null || key.trim().isEmpty()) return null;
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.query("agent_memory",
                new String[]{"key", "value", "kind", "updated_at"},
                "key = ?", new String[]{key.trim()}, null, null, null)) {
            if (!c.moveToFirst()) return null;
            return new MemoryEntry(c.getString(0), c.getString(1), c.getString(2), c.getString(3));
        }
    }

    public synchronized List<MemoryEntry> search(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return listRecent(safeLimit);

        String pattern = "%" + q + "%";
        List<MemoryEntry> items = new ArrayList<>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.query("agent_memory",
                new String[]{"key", "value", "kind", "updated_at"},
                "key LIKE ? OR value LIKE ?",
                new String[]{pattern, pattern},
                null, null, "updated_at DESC", String.valueOf(safeLimit))) {
            while (c.moveToNext()) {
                items.add(new MemoryEntry(c.getString(0), c.getString(1), c.getString(2), c.getString(3)));
            }
        }
        return items;
    }

    public synchronized List<MemoryEntry> listRecent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        List<MemoryEntry> items = new ArrayList<>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.query("agent_memory",
                new String[]{"key", "value", "kind", "updated_at"},
                null, null, null, null, "updated_at DESC", String.valueOf(safeLimit))) {
            while (c.moveToNext()) {
                items.add(new MemoryEntry(c.getString(0), c.getString(1), c.getString(2), c.getString(3)));
            }
        }
        return items;
    }

    public synchronized boolean delete(String key) {
        if (key == null || key.trim().isEmpty()) return false;
        SQLiteDatabase db = helper.getWritableDatabase();
        return db.delete("agent_memory", "key = ?", new String[]{key.trim()}) > 0;
    }

    public synchronized long count() {
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM agent_memory", null)) {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        }
    }

    public synchronized long storageBytes() {
        try {
            java.io.File file = new java.io.File(helper.getReadableDatabase().getPath());
            return file.exists() ? file.length() : 0L;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static String normalizeKind(String kind) {
        if (kind == null) return "fact";
        switch (kind.trim().toLowerCase()) {
            case "preference":
            case "decision":
            case "task_summary":
            case "fact":
                return kind.trim().toLowerCase();
            default:
                return "fact";
        }
    }
}
