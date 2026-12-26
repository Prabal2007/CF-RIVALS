package com.example.cfrivals.Models

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class SoloSnapshot(val problems: List<Problem>, val uncertain: Boolean, val syncedAt: Long)

internal interface SoloCache {
    suspend fun read(owner: String, version: Long): SoloSnapshot?
    suspend fun save(owner: String, version: Long, snapshot: SoloSnapshot, current: () -> Boolean): Boolean
}

internal data class SoloRecord(
    val owner: String, val version: Long, val snapshot: SoloSnapshot, private val format: Int = 1
) {
    fun encode(): String {
        require(format == 1 && version >= 0 && snapshot.syncedAt > 0)
        require(owner.startsWith("handle/") && owner.substringAfter('/').isNotBlank() && owner == owner.lowercase())
        val keys = hashSetOf<Pair<Int, String>>()
        val rows = snapshot.problems.map {
            require(it.contestId > 0 && it.index.isNotBlank() && it.index.all(Char::isLetterOrDigit))
            require(it.name.isNotBlank() && it.problemsetName.isNullOrBlank() && (it.rating == null || it.rating > 0))
            require(keys.add(it.contestId to it.index.uppercase()))
            it.copy(tags = null, problemsetName = null)
        }
        return gson.toJson(copy(snapshot = snapshot.copy(problems = rows)))
    }

    companion object {
        private val gson = Gson()

        fun decode(json: String): SoloRecord? = try {
            // This private file has a single writer. Reject missing fields (including false
            // and zero) and coerced values instead of trusting Gson defaults.
            gson.fromJson(json, SoloRecord::class.java)?.takeIf { it.encode() == json }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: RuntimeException) {
            null
        }
    }
}

internal class SoloFile(context: Context) : SoloCache {
    private val app = context.applicationContext

    private fun active(owner: String, version: Long): Boolean {
        val prefs = app.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val profile = PracticeProfile.read(prefs)
        return !profile.demo && !profile.isPair && profile.localKey == owner &&
            prefs.getLong(SESSION_VERSION, 0) == version
    }

    override suspend fun read(owner: String, version: Long): SoloSnapshot? = access(null) { file ->
        file.readRecord()?.takeIf {
            it.owner == owner && it.version == version && active(owner, version)
        }?.snapshot
    }

    override suspend fun save(
        owner: String, version: Long, snapshot: SoloSnapshot, current: () -> Boolean
    ): Boolean {
        val job = currentCoroutineContext()
        return access(false) { file ->
            if (!current() || !active(owner, version)) return@access false
            val previous = file.readRecord()
            if (previous?.owner == owner && previous.version == version &&
                previous.snapshot.syncedAt > snapshot.syncedAt
            ) return@access false
            val bytes = SoloRecord(owner, version, snapshot).encode().toByteArray()
            if (bytes.size > MAX_BYTES) return@access false
            job.ensureActive()
            val output = file.startWrite()
            var committed = false
            try {
                output.write(bytes)
                if (!current() || !active(owner, version)) return@access false
                job.ensureActive()
                file.finishWrite(output)
                committed = true
                true
            } finally {
                if (!committed) file.failWrite(output)
            }
        }
    }

    suspend fun clear(): Boolean = access(false) { file ->
        file.delete()
        !file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists() &&
            !File(file.baseFile.path + ".new").exists()
    }

    suspend fun discardOldSession(version: Long) {
        access(Unit) { file ->
            val previous = file.readRecord()
            if (previous == null || previous.version < version) file.delete()
        }
    }

    private fun AtomicFile.readRecord(): SoloRecord? = try {
        openRead().use { input ->
            if (input.channel.size() > MAX_BYTES) null
            else SoloRecord.decode(input.bufferedReader().readText())
        }
    } catch (_: FileNotFoundException) {
        null
    }

    private suspend fun <T> access(fallback: T, block: (AtomicFile) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                block(AtomicFile(File(app.noBackupFilesDir, "solo-practice.json")))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: IOException) {
                fallback
            } catch (_: RuntimeException) {
                fallback
            }
        }
    }

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024

        // AtomicFile handles replacement, but separate fragment instances share this file.
        val lock = Mutex()
    }
}
