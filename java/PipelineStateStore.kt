package app.stark.alfred

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Durable SQLite WAL store tracking multi-step automation pipeline runs and each
 * completed step's output so interrupted runs can be inspected or resumed.
 */
class PipelineStateStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS runs (
                run_id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                status TEXT NOT NULL,
                steps_json TEXT NOT NULL,
                final_result TEXT,
                started_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS step_results (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                run_id TEXT NOT NULL,
                step_index INTEGER NOT NULL,
                description TEXT NOT NULL,
                result TEXT NOT NULL,
                completed_at INTEGER NOT NULL,
                UNIQUE(run_id, step_index),
                FOREIGN KEY(run_id) REFERENCES runs(run_id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    @Synchronized
    fun createRun(runId: String, title: String, steps: List<PipelineStep>) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("run_id", runId)
            put("title", title.take(120))
            put("status", STATUS_RUNNING)
            put("steps_json", PipelineStep.listToJson(steps).toString())
            putNull("final_result")
            put("started_at", now)
            put("updated_at", now)
        }
        writableDatabase.insertWithOnConflict("runs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun recordStepResult(runId: String, stepIndex: Int, description: String, result: String) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("run_id", runId)
            put("step_index", stepIndex)
            put("description", description.take(240))
            put("result", result.take(MAX_STEP_RESULT_CHARS))
            put("completed_at", now)
        }
        writableDatabase.insertWithOnConflict("step_results", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        val runUpdate = ContentValues().apply { put("updated_at", now) }
        writableDatabase.update("runs", runUpdate, "run_id = ?", arrayOf(runId))
    }

    @Synchronized
    fun updateStatus(runId: String, status: String, finalResult: String? = null) {
        val values = ContentValues().apply {
            put("status", status)
            put("updated_at", System.currentTimeMillis())
            if (finalResult != null) put("final_result", finalResult.take(MAX_STEP_RESULT_CHARS))
        }
        writableDatabase.update("runs", values, "run_id = ?", arrayOf(runId))
    }

    @Synchronized
    fun getRun(runId: String): PipelineRunRecord? {
        readableDatabase.rawQuery(
            "SELECT run_id, title, status, steps_json, final_result, started_at, updated_at FROM runs WHERE run_id = ?",
            arrayOf(runId)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return PipelineRunRecord(
                runId = cursor.getString(0),
                title = cursor.getString(1),
                status = cursor.getString(2),
                stepsJson = cursor.getString(3),
                finalResult = if (cursor.isNull(4)) null else cursor.getString(4),
                startedAt = cursor.getLong(5),
                updatedAt = cursor.getLong(6),
                stepResults = getStepResultsLocked(runId)
            )
        }
    }

    @Synchronized
    fun listRecentRuns(limit: Int = 20): List<PipelineRunRecord> {
        val bounded = limit.coerceIn(1, 50)
        val items = mutableListOf<PipelineRunRecord>()
        readableDatabase.rawQuery(
            "SELECT run_id, title, status, steps_json, final_result, started_at, updated_at FROM runs ORDER BY updated_at DESC LIMIT ?",
            arrayOf(bounded.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                items.add(
                    PipelineRunRecord(
                        runId = id,
                        title = cursor.getString(1),
                        status = cursor.getString(2),
                        stepsJson = cursor.getString(3),
                        finalResult = if (cursor.isNull(4)) null else cursor.getString(4),
                        startedAt = cursor.getLong(5),
                        updatedAt = cursor.getLong(6),
                        stepResults = getStepResultsLocked(id)
                    )
                )
            }
        }
        return items
    }

    @Synchronized
    fun deleteRun(runId: String): Boolean {
        return writableDatabase.delete("runs", "run_id = ?", arrayOf(runId)) > 0
    }

    private fun getStepResultsLocked(runId: String): List<PipelineStepResultRecord> {
        val list = mutableListOf<PipelineStepResultRecord>()
        readableDatabase.rawQuery(
            "SELECT step_index, description, result, completed_at FROM step_results WHERE run_id = ? ORDER BY step_index ASC",
            arrayOf(runId)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    PipelineStepResultRecord(
                        stepIndex = cursor.getInt(0),
                        description = cursor.getString(1),
                        result = cursor.getString(2),
                        completedAt = cursor.getLong(3)
                    )
                )
            }
        }
        return list
    }

    companion object {
        private const val DB_NAME = "alfred_agent_pipeline.db"
        private const val DB_VERSION = 1
        private const val MAX_STEP_RESULT_CHARS = 16_000

        const val STATUS_RUNNING = "running"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
        const val STATUS_STOPPED = "stopped"

        @Volatile private var instance: PipelineStateStore? = null

        @JvmStatic
        fun getInstance(context: Context): PipelineStateStore {
            return instance ?: synchronized(this) {
                instance ?: PipelineStateStore(context).also { instance = it }
            }
        }
    }
}
