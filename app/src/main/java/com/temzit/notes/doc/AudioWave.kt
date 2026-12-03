package com.temzit.notes.doc

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat

/** Real waveform of a clip: decodes the audio to PCM and keeps the peak of
 *  each of [buckets] equal time slices, scaled to 0..1. Returns null when the
 *  clip cannot be decoded (the row then shows flat bars). Runs off the UI
 *  thread. */
object AudioWave {
    fun compute(path: String, buckets: Int = 40): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) return null
            ex.selectTrack(track)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            if (durUs <= 0L) return null
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            val peaks = FloatArray(buckets)
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var guard = 0
            while (!outDone && guard++ < 200000) {
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    val out = c.getOutputBuffer(oi)
                    if (out != null && info.size > 0) {
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        val sh = out.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                        val total = sh.remaining()
                        var mx = 0
                        while (sh.hasRemaining()) {
                            val a = Math.abs(sh.get().toInt())
                            if (a > mx) mx = a
                        }
                        if (total > 0) {
                            val b = ((info.presentationTimeUs.toDouble() / durUs) * buckets).toInt().coerceIn(0, buckets - 1)
                            val v = mx / 32768f
                            if (v > peaks[b]) peaks[b] = v
                        }
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
            val top = peaks.max()
            if (top <= 0f) return null
            return FloatArray(buckets) { Math.sqrt((peaks[it] / top).toDouble()).toFloat().coerceIn(0.1f, 1f) }
        } catch (_: Throwable) {
            return null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { ex.release() } catch (_: Throwable) {}
        }
    }
}
