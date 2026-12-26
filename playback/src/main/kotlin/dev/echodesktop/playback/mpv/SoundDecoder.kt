package dev.echodesktop.playback.mpv

import org.slf4j.LoggerFactory
import java.io.File

/**
 * Writes the sound of an audio file to a raw file, as fast as the computer can: two channels of 16-bit samples
 * at 44.1 kHz, without a header. With an mpv of its own, so that the music that plays is left alone.
 */
object SoundDecoder {
    private val log = LoggerFactory.getLogger(SoundDecoder::class.java)

    /** False when it could not be read, or once [stopped] says so. */
    fun decode(audio: File, target: File, stopped: () -> Boolean = { false }): Boolean = decode(audio.absolutePath, target, stopped)

    /** The same for a file or a local address, which may take its time to answer. The file grows as the sound comes in. */
    fun decode(source: String, target: File, stopped: () -> Boolean = { false }): Boolean {
        val lib = MpvLibrary.load()
        val ctx = lib.mpv_create() ?: return false
        try {
            val options = mapOf(
                "config" to "no", "ytdl" to "no", "load-scripts" to "no", "terminal" to "no", "vid" to "no", "sid" to "no",
                "ao" to "pcm", "ao-pcm-file" to target.absolutePath, "ao-pcm-waveheader" to "no",
                "audio-format" to "s16", "audio-samplerate" to "44100", "audio-channels" to "stereo", "network-timeout" to "1800",
            )
            for ((name, value) in options) check(lib.mpv_set_option_string(ctx, name, value) >= 0) { "mpv refuses $name=$value" }
            check(lib.mpv_initialize(ctx) >= 0) { "mpv does not start" }
            check(lib.mpv_command(ctx, arrayOf("loadfile", source, null)) >= 0) { "mpv does not open the file" }
            while (!stopped()) {
                val event = MpvEvent(lib.mpv_wait_event(ctx, 0.2))
                when (event.event_id) {
                    MpvLibrary.EVENT_SHUTDOWN -> return false
                    MpvLibrary.EVENT_END_FILE -> return event.data?.let { MpvEventEndFile(it).reason } == MpvLibrary.END_REASON_EOF
                }
            }
            return false
        } catch (e: IllegalStateException) {
            log.warn("Cannot decode a song: {}", e.message)
            return false
        } finally {
            lib.mpv_terminate_destroy(ctx)
        }
    }
}
