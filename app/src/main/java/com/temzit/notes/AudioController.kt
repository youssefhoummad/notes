package com.temzit.notes

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder

/**
 * Recorder + player state machine for the editor. Owns the MediaRecorder /
 * MediaPlayer lifecycle and the media files; every UI reaction (recording bar,
 * mic tint, toasts, play icons) stays in the activity.
 */
class AudioController(private val context: Context) {
    var recorder: MediaRecorder? = null
        private set
    var player: MediaPlayer? = null
        private set

    val isRecording: Boolean get() = recorder != null
    val isPlaying: Boolean get() = player != null

    /** Starts recording to a new m4a file. On any failure the recorder is
     *  released, the partial file deleted, and false returned. */
    fun startRecording(): Boolean {
        val name = MediaFiles.newName("m4a")
        var opened: MediaRecorder? = null
        try {
            val f = MediaFiles.file(context, name)
            val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(context)
                else @Suppress("DEPRECATION") MediaRecorder()
            opened = r
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96000)
            r.setAudioSamplingRate(44100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            recordingName = name
            return true
        } catch (e: Exception) {
            // never leak the recorder or the partial file on failure: a
            // recorder that was never handed over still holds the microphone
            // until it is released, and then no later recording can start
            try { opened?.release() } catch (_: Exception) {}
            recorder = null
            recordingName = null
            MediaFiles.file(context, name).delete()
            return false
        }
    }

    /** Stops the recording, always releasing the recorder. Returns the file name
     *  and measured duration on success; null on failure (file deleted). */
    fun stopRecording(): Pair<String, Long>? {
        val r = recorder ?: return null
        val name = recordingName
        recorder = null
        recordingName = null
        var ok = true
        try { r.stop() } catch (e: Exception) { ok = false }
        try { r.release() } catch (_: Exception) {}
        if (!ok || name == null) {
            if (name != null) MediaFiles.file(context, name).delete()
            return null
        }
        var dur = 0L
        try {
            val mmr = MediaMetadataRetriever()
            mmr.setDataSource(MediaFiles.file(context, name).absolutePath)
            dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            mmr.release()
        } catch (_: Exception) {}
        return name to dur
    }

    /** Releases any in-progress recording without saving it (onDestroy). */
    fun releaseRecorder() {
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        recordingName = null
    }

    /** Plays the clip at [path]; [onComplete] fires when playback ends on its
     *  own. Returns false when the clip cannot be played. */
    fun play(path: String, onComplete: () -> Unit): Boolean {
        var opened: MediaPlayer? = null
        return try {
            val p = MediaPlayer()
            opened = p
            p.setDataSource(MediaFiles.file(context, path).absolutePath)
            p.prepare()
            p.start()
            player = p
            p.setOnCompletionListener {
                onComplete()
                stopPlayer()
            }
            true
        } catch (_: Exception) {
            // a player that failed before it was handed over keeps its native
            // decoder: release it, or a run of unreadable clips leaks them
            try { opened?.release() } catch (_: Exception) {}
            false
        }
    }

    fun stopPlayer() {
        try { player?.stop() } catch (_: Exception) {}
        player?.release()
        player = null
    }

    private var recordingName: String? = null
}
