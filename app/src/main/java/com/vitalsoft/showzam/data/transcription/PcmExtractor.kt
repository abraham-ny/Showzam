package com.vitalsoft.showzam.data.transcription

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.nio.ByteOrder

/** Decodes the first audio track of an audio or video file to 16 kHz mono 16-bit PCM. */
object PcmExtractor {
    private const val RATE = 16000
    private const val MAX_SECONDS = 180

    /** Runs blocking work; call from a background dispatcher. Throws IllegalArgumentException with a user message. */
    fun extract(context: Context, uri: Uri, out: File, cancelled: () -> Boolean) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("That file has no audio track.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            var position = 0.0
            var written = 0
            var inputDone = false
            var idle = 0
            val info = MediaCodec.BufferInfo()

            out.outputStream().buffered().use { stream ->
                while (written < RATE * MAX_SECONDS && !cancelled() && idle < 500) {
                    if (!inputDone) {
                        val i = decoder.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = decoder.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = decoder.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (o >= 0) {
                        idle = 0
                        val buffer = decoder.getOutputBuffer(o)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val data = buffer.slice().order(ByteOrder.nativeOrder())
                        val frames = info.size / ((if (floatPcm) 4 else 2) * channels)
                        val step = rate.toDouble() / RATE
                        // Nearest-sample resampling is enough for speech recognition.
                        while (position < frames && written < RATE * MAX_SECONDS) {
                            val frame = position.toInt()
                            var sum = 0f
                            for (c in 0 until channels) {
                                val n = frame * channels + c
                                sum += if (floatPcm) data.getFloat(n * 4) * 32767f else data.getShort(n * 2).toFloat()
                            }
                            val v = (sum / channels).toInt().coerceIn(-32768, 32767)
                            stream.write(v and 0xff)
                            stream.write(v shr 8 and 0xff)
                            written++
                            position += step
                        }
                        position -= frames
                        decoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    } else if (inputDone) idle++
                }
            }
            require(written > RATE / 2) { "That file contains no usable audio." }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("This file or codec is not supported, or the file is damaged.")
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}
