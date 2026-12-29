package dev.co508.soundboard.session

import android.content.Context
import android.util.AtomicFile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Atomic documents. Unreadable sessions are reported and retained, never silently replaced. */
class SessionStore(
    context: Context,
) {
    private val directory = File(context.filesDir, "sessions").apply { mkdirs() }
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    var loadErrors: List<String> = emptyList()
        private set

    private fun file(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9-]{1,80}"))) { "Invalid session identifier" }
        return File(directory, "$id.json")
    }

    fun list(): List<MixSession> {
        val errors = mutableListOf<String>()
        val files =
            directory
                .listFiles()
                .orEmpty()
                .mapNotNull {
                    when {
                        it.name.endsWith(".json") -> it
                        it.name.endsWith(".json.bak") -> File(directory, it.name.removeSuffix(".bak"))
                        else -> null
                    }
                }.distinctBy { it.name }
        val sessions =
            files.mapNotNull { f ->
                try {
                    decode(AtomicFile(f).openRead().use { it.readBytes() })
                } catch (
                    e: Exception,
                ) {
                    errors += "${f.name}: ${e.message}"
                    null
                }
            }
        loadErrors = errors
        return sessions.sortedBy { it.name.lowercase() }
    }

    @Synchronized
    fun save(session: MixSession) {
        val atomic = AtomicFile(file(session.id))
        val output = atomic.startWrite()
        try {
            val encoded = encode(session)
            require(encoded.size <= 2 * 1024 * 1024) { "Session document exceeds 2 MiB" }
            output.write(encoded)
            atomic.finishWrite(output)
        } catch (e: Exception) {
            atomic.failWrite(output)
            throw e
        }
    }

    @Synchronized
    fun delete(id: String) {
        AtomicFile(file(id)).delete()
    }

    fun encode(session: MixSession): ByteArray = json.encodeToString(session).toByteArray()

    fun decode(bytes: ByteArray): MixSession {
        require(bytes.size <= 2 * 1024 * 1024) { "Session document exceeds 2 MiB" }
        val session = json.decodeFromString<MixSession>(bytes.decodeToString())
        require(session.schemaVersion == 1) { "Unsupported session version" }
        file(session.id)
        require(session.tracks.size <= 128) { "Sessions support up to 128 tracks" }
        val ids = session.tracks.map { it.id }
        require(
            ids.distinct().size == ids.size &&
                ids.all {
                    it.matches(Regex("[A-Za-z0-9-]{1,80}"))
                },
        ) { "Invalid or duplicate track identifiers" }
        session.tracks.forEach { t ->
            require(t.bookmarks.size <= 1000 && t.changes.size <= 1000) { "Too many bookmarks or volume changes" }
            require(
                t.bookmarks
                    .map { it.id }
                    .distinct()
                    .size == t.bookmarks.size,
            ) { "Duplicate bookmark identifiers" }
            require(
                t.changes
                    .map { it.id }
                    .distinct()
                    .size == t.changes.size,
            ) { "Duplicate volume change identifiers" }
        }
        return session
    }
}
