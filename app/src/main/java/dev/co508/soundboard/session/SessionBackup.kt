package dev.co508.soundboard.session

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A deliberately small, versioned archive contract; no filesystem paths from ZIP are trusted. */
class SessionBackup(
    private val context: Context,
    private val store: SessionStore,
) {
    fun write(
        session: MixSession,
        includeAudio: Boolean,
        output: OutputStream,
        cancelled: () -> Boolean,
    ) {
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("session.json"))
            zip.write(store.encode(session))
            zip.closeEntry()
            if (includeAudio) {
                session.tracks.forEach { track ->
                    require(track.id.matches(Regex("[A-Za-z0-9-]{1,80}"))) { "Invalid track ID" }
                    zip.putNextEntry(ZipEntry("audio/${track.id}"))
                    context.contentResolver.openInputStream(Uri.parse(track.uri)).use { input ->
                        requireNotNull(input) { "File unavailable: ${track.name}" }
                        transfer(input, zip, 2L * 1024 * 1024 * 1024, cancelled)
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    fun read(
        input: InputStream,
        existingNames: Set<String>,
        cancelled: () -> Boolean,
    ): MixSession {
        val root = File(context.filesDir, "restored-audio").apply { mkdirs() }
        val temporary = File(root, newId()).apply { mkdirs() }
        try {
            var manifest: ByteArray? = null
            val files = mutableMapOf<String, File>()
            val seen = mutableSetOf<String>()
            var total = 0L
            ZipInputStream(input).use { zip ->
                while (true) {
                    if (cancelled()) throw InterruptedException("Restore cancelled")
                    val entry = zip.nextEntry ?: break
                    require(seen.size < 1001 && seen.add(entry.name)) { "Too many or duplicate backup entries" }
                    when {
                        entry.name == "session.json" -> {
                            val buffer = java.io.ByteArrayOutputStream()
                            transfer(zip, buffer, 2 * 1024 * 1024, cancelled)
                            manifest = buffer.toByteArray()
                        }
                        entry.name.matches(Regex("audio/[A-Za-z0-9-]{1,80}")) -> {
                            val id = entry.name.substringAfter('/')
                            val file = File(temporary, id)
                            file.outputStream().use { transfer(zip, it, 2L * 1024 * 1024 * 1024, cancelled) }
                            total += file.length()
                            require(total <= 4L * 1024 * 1024 * 1024) { "Backup audio exceeds the 4 GiB restore limit" }
                            files[id] = file
                        }
                        else -> error("Unrecognized or unsafe backup entry: ${entry.name}")
                    }
                    zip.closeEntry()
                }
            }
            val original = store.decode(requireNotNull(manifest) { "Backup has no session.json" })
            require(original.schemaVersion == 1) { "Unsupported backup version" }
            var name = original.name
            var suffix = 1
            while (name in existingNames) {
                name = "${original.name} (restored ${suffix++})"
            }
            val restored =
                original.copy(
                    id = newId(),
                    name = name,
                    tracks =
                        original.tracks.map { track ->
                            files[track.id]?.let { track.copy(uri = Uri.fromFile(it).toString()) } ?: track
                        },
                )
            store.save(restored)
            return restored
        } catch (e: Exception) {
            temporary.deleteRecursively()
            throw e
        }
    }

    private fun transfer(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        cancelled: () -> Boolean,
    ) {
        val bytes = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (cancelled()) throw InterruptedException("Cancelled")
            val count = input.read(bytes)
            if (count < 0) break
            total += count
            require(total <= limit) { "Backup entry is too large" }
            output.write(bytes, 0, count)
        }
    }
}
