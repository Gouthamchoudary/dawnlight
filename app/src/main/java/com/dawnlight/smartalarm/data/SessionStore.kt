package com.dawnlight.smartalarm.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Keeps the most recent sleep sessions as JSON files (on-device only, never backed up). */
class SessionStore private constructor(private val dir: File) {
    private val _latest = MutableStateFlow(loadLatest())
    val latest: StateFlow<SleepSession?> = _latest

    fun save(session: SleepSession) {
        try {
            dir.mkdirs()
            File(dir, "${session.start}.json").writeText(AppStore.json.encodeToString(SleepSession.serializer(), session))
            dir.listFiles { f -> f.extension == "json" }?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
            _latest.value = session
        } catch (e: Exception) {
            Log.e("SessionStore", "save failed", e)
        }
    }

    /** Writes the night so far, so a reboot or process kill loses at most a few minutes of data. */
    fun saveCheckpoint(session: SleepSession) {
        try {
            dir.mkdirs()
            val tmp = File(dir, "$CHECKPOINT.tmp")
            tmp.writeText(AppStore.json.encodeToString(SleepSession.serializer(), session))
            if (!tmp.renameTo(checkpointFile)) {
                checkpointFile.delete()
                tmp.renameTo(checkpointFile)
            }
        } catch (e: Exception) {
            Log.e("SessionStore", "checkpoint failed", e)
        }
    }

    fun clearCheckpoint() {
        checkpointFile.delete()
    }

    /** Turns a checkpoint left behind by an interrupted night into a normal saved session. */
    fun recoverInterrupted() {
        if (!checkpointFile.exists()) return
        try {
            val s = AppStore.json.decodeFromString(SleepSession.serializer(), checkpointFile.readText())
            if (s.epochs.size >= MIN_EPOCHS) save(s.copy(interrupted = true))
        } catch (e: Exception) {
            Log.e("SessionStore", "recover failed", e)
        } finally {
            checkpointFile.delete()
        }
    }

    private val checkpointFile get() = File(dir, CHECKPOINT)

    private fun loadLatest(): SleepSession? = try {
        dir.listFiles { f -> f.extension == "json" }?.maxByOrNull { it.name }?.let {
            AppStore.json.decodeFromString(SleepSession.serializer(), it.readText())
        }
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val KEEP = 30
        private const val MIN_EPOCHS = 20
        private const val CHECKPOINT = "active.ckpt"
        @Volatile private var instance: SessionStore? = null
        fun get(context: Context): SessionStore =
            instance ?: synchronized(this) {
                instance ?: SessionStore(File(context.applicationContext.filesDir, "sessions")).also { instance = it }
            }
    }
}
