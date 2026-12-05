package com.dawnlight.smartalarm.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/** Single source of truth for alarms and settings. Small enough to keep in memory and write atomically. */
class AppStore private constructor(dir: File) {
    private val file = AtomicFile(File(dir, FILE_NAME))
    private val _data = MutableStateFlow(load())
    val data: StateFlow<AppData> = _data.asStateFlow()

    val current: AppData get() = _data.value

    @Synchronized
    fun update(transform: (AppData) -> AppData): AppData {
        val next = transform(_data.value)
        if (next != _data.value) {
            _data.value = next
            save(next)
        }
        return next
    }

    fun alarm(id: Int): Alarm? = current.alarms.firstOrNull { it.id == id }

    /** Inserts or replaces; assigns an id when [alarm].id == 0. Returns the stored alarm. */
    fun upsert(alarm: Alarm): Alarm {
        var stored = alarm
        update { d ->
            if (alarm.id == 0) {
                stored = alarm.copy(id = d.nextId)
                d.copy(alarms = (d.alarms + stored).sortedBy { it.hour * 60 + it.minute }, nextId = d.nextId + 1)
            } else {
                d.copy(alarms = d.alarms.map { if (it.id == alarm.id) alarm else it }.sortedBy { it.hour * 60 + it.minute })
            }
        }
        return stored
    }

    fun delete(id: Int) = update { d -> d.copy(alarms = d.alarms.filterNot { it.id == id }) }

    fun updateAlarm(id: Int, f: (Alarm) -> Alarm) =
        update { d -> d.copy(alarms = d.alarms.map { if (it.id == id) f(it) else it }) }

    fun updateSettings(f: (Settings) -> Settings) = update { d -> d.copy(settings = f(d.settings)) }

    private fun load(): AppData = try {
        if (file.baseFile.exists()) json.decodeFromString(AppData.serializer(), String(file.readFully()))
        else AppData()
    } catch (e: Exception) {
        Log.e(TAG, "Corrupt store, starting fresh", e)
        AppData()
    }

    private fun save(data: AppData) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(AppData.serializer(), data).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.e(TAG, "Failed to save store", e)
        }
    }

    companion object {
        private const val TAG = "AppStore"
        const val FILE_NAME = "dawnlight.json"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        @Volatile private var instance: AppStore? = null
        fun get(context: Context): AppStore =
            instance ?: synchronized(this) {
                instance ?: AppStore(context.applicationContext.filesDir).also { instance = it }
            }
    }
}
