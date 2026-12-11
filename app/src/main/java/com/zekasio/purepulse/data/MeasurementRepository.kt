package com.zekasio.purepulse.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.zekasio.purepulse.model.MeasurementRecord
import com.zekasio.purepulse.model.MeasurementSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MeasurementRepository(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val _history = MutableStateFlow<List<MeasurementRecord>>(emptyList())
    val history: StateFlow<List<MeasurementRecord>> = _history.asStateFlow()

    init {
        refresh()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                bpm INTEGER NOT NULL,
                min_bpm INTEGER NOT NULL,
                max_bpm INTEGER NOT NULL,
                rmssd_ms REAL NOT NULL,
                sdnn_ms REAL NOT NULL,
                pnn50 REAL NOT NULL,
                stress_score INTEGER NOT NULL,
                stress_label TEXT NOT NULL,
                source TEXT NOT NULL,
                duration_sec INTEGER NOT NULL,
                rr_count INTEGER NOT NULL,
                is_hrv_estimated INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_NAME")
        onCreate(db)
    }

    fun insert(record: MeasurementRecord): MeasurementRecord {
        val values = ContentValues().apply {
            put("timestamp_ms", record.timestampMs)
            put("bpm", record.bpm)
            put("min_bpm", record.minBpm)
            put("max_bpm", record.maxBpm)
            put("rmssd_ms", record.rmssdMs)
            put("sdnn_ms", record.sdnnMs)
            put("pnn50", record.pnn50)
            put("stress_score", record.stressScore)
            put("stress_label", record.stressLabel)
            put("source", record.source.name)
            put("duration_sec", record.durationSec)
            put("rr_count", record.rrCount)
            put("is_hrv_estimated", if (record.isHrvEstimated) 1 else 0)
        }
        val rowId = writableDatabase.insert(TABLE_NAME, null, values)
        val saved = record.copy(id = rowId)
        refresh()
        return saved
    }

    fun deleteById(id: Long) {
        writableDatabase.delete(TABLE_NAME, "id = ?", arrayOf(id.toString()))
        refresh()
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_NAME, null, null)
        refresh()
    }

    fun refresh() {
        val list = mutableListOf<MeasurementRecord>()
        readableDatabase.query(
            TABLE_NAME,
            null,
            null,
            null,
            null,
            null,
            "timestamp_ms DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sourceRaw = cursor.getString(cursor.getColumnIndexOrThrow("source"))
                val source = runCatching { MeasurementSource.valueOf(sourceRaw) }
                    .getOrDefault(MeasurementSource.CAMERA_PPG)
                list.add(
                    MeasurementRecord(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        timestampMs = cursor.getLong(cursor.getColumnIndexOrThrow("timestamp_ms")),
                        bpm = cursor.getInt(cursor.getColumnIndexOrThrow("bpm")),
                        minBpm = cursor.getInt(cursor.getColumnIndexOrThrow("min_bpm")),
                        maxBpm = cursor.getInt(cursor.getColumnIndexOrThrow("max_bpm")),
                        rmssdMs = cursor.getDouble(cursor.getColumnIndexOrThrow("rmssd_ms")),
                        sdnnMs = cursor.getDouble(cursor.getColumnIndexOrThrow("sdnn_ms")),
                        pnn50 = cursor.getDouble(cursor.getColumnIndexOrThrow("pnn50")),
                        stressScore = cursor.getInt(cursor.getColumnIndexOrThrow("stress_score")),
                        stressLabel = cursor.getString(cursor.getColumnIndexOrThrow("stress_label")),
                        source = source,
                        durationSec = cursor.getInt(cursor.getColumnIndexOrThrow("duration_sec")),
                        rrCount = cursor.getInt(cursor.getColumnIndexOrThrow("rr_count")),
                        isHrvEstimated = cursor.getInt(cursor.getColumnIndexOrThrow("is_hrv_estimated")) == 1
                    )
                )
            }
        }
        _history.value = list
    }

    fun exportCsv(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("Tarih,Kaynak,BPM,Min_BPM,Max_BPM,RMSSD_ms,SDNN_ms,pNN50_pct,Stres_Skoru,Stres_Durumu,Sure_sn,RR_Sayisi")
        for (item in _history.value) {
            val date = fmt.format(Date(item.timestampMs))
            sb.appendLine(
                "$date,${item.source.label},${item.bpm},${item.minBpm},${item.maxBpm}," +
                    "${"%.1f".format(Locale.US, item.rmssdMs)},${"%.1f".format(Locale.US, item.sdnnMs)}," +
                    "${"%.1f".format(Locale.US, item.pnn50)},${item.stressScore},${item.stressLabel}," +
                    "${item.durationSec},${item.rrCount}"
            )
        }
        return sb.toString()
    }

    companion object {
        private const val DB_NAME = "purepulse_history.db"
        private const val DB_VERSION = 1
        private const val TABLE_NAME = "measurements"
    }
}
