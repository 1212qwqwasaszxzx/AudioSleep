package dev.co508.soundboard.session

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor

class DecodedAudio(
    val source: PcmSource,
    val durationMs: Long,
    val peaks: FloatArray,
    private val file: File,
) : AutoCloseable {
    override fun close() {
        source.close()
        file.delete()
    }
}

/** Read-only PCM cache; a few bounded pages instead of loading entire recordings into RAM. */
private class FilePcmSource(
    file: File,
    private val rate: Int,
    private val frames: Long,
) : PcmSource {
    private val input = RandomAccessFile(file, "r")
    private val pages =
        object : LinkedHashMap<Long, ShortArray>(8, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ShortArray>?): Boolean = size > 8
        }

    @Synchronized
    override fun sample(
        sourceMs: Double,
        channel: Int,
    ): Double {
        val position = sourceMs * rate / 1000
        if (position < 0 || position >= frames) return 0.0
        val first = floor(position).toLong()
        val fraction = position - first
        val a = read(first, channel)
        val b = if (first + 1 < frames) read(first + 1, channel) else a
        return (a + (b - a) * fraction) / 32768.0
    }

    private fun read(
        frame: Long,
        channel: Int,
    ): Double {
        val page = frame / 4096
        val data =
            pages.getOrPut(page) {
                val bytes = ByteArray(minOf(4096L, frames - page * 4096).toInt() * 4)
                input.seek(page * 4096 * 4)
                input.readFully(bytes)
                val shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                ShortArray(shorts.remaining()).also(shorts::get)
            }
        return data[((frame % 4096) * 2 + channel).toInt()].toDouble()
    }

    @Synchronized
    override fun close() {
        input.close()
        pages.clear()
    }
}

/** Uses installed Android codecs; never modifies or copies over a selected original. */
object AndroidAudio {
    fun decode(
        context: Context,
        uri: Uri,
        cancelled: () -> Boolean = { false },
    ): DecodedAudio {
        val directory = File(context.cacheDir, "session-pcm").apply { mkdirs() }
        val file = File.createTempFile("decoded-", ".pcm", directory)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r").use { descriptor ->
                requireNotNull(descriptor) { "File unavailable or read access lost: $uri" }
                if (descriptor.declaredLength >=
                    0
                ) {
                    extractor.setDataSource(
                        descriptor.fileDescriptor,
                        descriptor.startOffset,
                        descriptor.declaredLength,
                    )
                } else {
                    extractor.setDataSource(descriptor.fileDescriptor)
                }
            }
            val audioIndex =
                (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: error("No supported audio stream in this file")
            extractor.selectTrack(audioIndex)
            val format = extractor.getTrackFormat(audioIndex)
            val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var frames = 0L
            var inputEnded = false
            var outputEnded = false
            val info = MediaCodec.BufferInfo()
            file.outputStream().buffered().use { output ->
                while (!outputEnded) {
                    if (cancelled()) throw InterruptedException("Audio preparation cancelled")
                    if (directory.usableSpace < 32L * 1024 * 1024 || file.length() > 2L * 1024 * 1024 * 1024) {
                        error("Not enough cache space, or decoded audio exceeds 2 GiB per file")
                    }
                    if (!inputEnded) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val buffer = requireNotNull(codec.getInputBuffer(index))
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnded = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    when (val index = codec.dequeueOutputBuffer(info, 10_000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val out = codec.outputFormat
                            val newRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            require(
                                frames == 0L || newRate == rate,
                            ) { "Changing sample rates within a file are unsupported" }
                            rate = newRate
                            channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            require(
                                channels in 1..2,
                            ) { "Import mono or stereo audio; multichannel files are unsupported" }
                            encoding =
                                if (out.containsKey(
                                        MediaFormat.KEY_PCM_ENCODING,
                                    )
                                ) {
                                    out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                } else {
                                    AudioFormat.ENCODING_PCM_16BIT
                                }
                            require(
                                encoding == AudioFormat.ENCODING_PCM_16BIT ||
                                    encoding == AudioFormat.ENCODING_PCM_FLOAT,
                            ) { "Unsupported decoder PCM encoding $encoding" }
                        }
                        else ->
                            if (index >= 0) {
                                val buffer = requireNotNull(codec.getOutputBuffer(index)).order(ByteOrder.LITTLE_ENDIAN)
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                                val count = buffer.remaining() / bytesPerSample / channels
                                val converted = ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN)

                                fun read(): Short =
                                    if (encoding ==
                                        AudioFormat.ENCODING_PCM_FLOAT
                                    ) {
                                        (buffer.float.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                                    } else {
                                        buffer.short
                                    }
                                repeat(count) {
                                    val left = read()
                                    val right = if (channels == 1) left else read()
                                    converted.putShort(left).putShort(right)
                                }
                                output.write(converted.array())
                                frames += count
                                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                                codec.releaseOutputBuffer(index, false)
                            }
                    }
                }
            }
            require(frames > 0) { "Decoded audio is empty" }
            val peaks = FloatArray(((frames * 100 + rate - 1) / rate).toInt().coerceAtLeast(1))
            file.inputStream().buffered().use { input ->
                val bytes = ByteArray(16_384)
                var frame = 0L
                while (true) {
                    val n = input.read(bytes)
                    if (n < 0) break
                    val buffer = ByteBuffer.wrap(bytes, 0, n).order(ByteOrder.LITTLE_ENDIAN)
                    while (buffer.remaining() >= 4) {
                        val peak = maxOf(abs(buffer.short.toInt()), abs(buffer.short.toInt())) / 32768f
                        val bin = minOf(peaks.lastIndex, (frame * 100 / rate).toInt())
                        peaks[bin] = maxOf(peaks[bin], peak)
                        frame++
                    }
                }
            }
            return DecodedAudio(FilePcmSource(file, rate, frames), frames * 1000 / rate, peaks, file)
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            codec?.let {
                runCatching { it.stop() }
                it.release()
            }
            extractor.release()
        }
    }
}
