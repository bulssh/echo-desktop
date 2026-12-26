package dev.echodesktop.playback.mpv

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure

/** JNA binding to the libmpv client API (subset). See mpv `client.h`. */
@Suppress("FunctionName", "LocalVariableName")
internal interface MpvLibrary : Library {
    fun mpv_client_api_version(): Long
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_terminate_destroy(ctx: Pointer)
    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_command_async(ctx: Pointer, replyUserdata: Long, args: Array<String?>): Int
    fun mpv_observe_property(ctx: Pointer, replyUserdata: Long, name: String, format: Int): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_wakeup(ctx: Pointer)
    fun mpv_request_log_messages(ctx: Pointer, min_level: String): Int
    fun mpv_error_string(error: Int): String
    fun mpv_free(data: Pointer)

    companion object {
        const val FORMAT_NONE = 0
        const val FORMAT_STRING = 1
        const val FORMAT_FLAG = 3
        const val FORMAT_INT64 = 4
        const val FORMAT_DOUBLE = 5

        const val EVENT_NONE = 0
        const val EVENT_SHUTDOWN = 1
        const val EVENT_LOG_MESSAGE = 2
        const val EVENT_START_FILE = 6
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_PLAYBACK_RESTART = 21
        const val EVENT_PROPERTY_CHANGE = 22

        const val END_REASON_EOF = 0
        const val END_REASON_ERROR = 4

        /** The file was a list of others, which mpv opens in turn. */
        const val END_REASON_REDIRECT = 5
        const val ERROR_NOTHING_TO_PLAY = -16
        const val ERROR_UNKNOWN_FORMAT = -17

        /** Library names tried in order (Windows builds ship `libmpv-2.dll`). */
        private val NAMES = listOf("libmpv-2", "mpv-2", "mpv", "libmpv")

        fun load(): MpvLibrary {
            val errors = mutableListOf<Throwable>()
            for (name in NAMES) {
                try {
                    // libmpv takes and returns UTF-8 strings; JNA's default is the Windows ANSI code page,
                    // which garbled accented file paths (Music\Echo\Été\…) so mpv could not open them.
                    return Native.load(name, MpvLibrary::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
                } catch (e: UnsatisfiedLinkError) {
                    errors += e
                }
            }
            throw UnsatisfiedLinkError(
                "libmpv not found (tried ${NAMES.joinToString()}): ${errors.lastOrNull()?.message}",
            )
        }
    }
}

/** `mpv_event`. */
@Structure.FieldOrder("event_id", "error", "reply_userdata", "data")
internal class MpvEvent(p: Pointer) : Structure(p) {
    @JvmField var event_id: Int = 0
    @JvmField var error: Int = 0
    @JvmField var reply_userdata: Long = 0
    @JvmField var data: Pointer? = null

    init {
        read()
    }
}

/** `mpv_event_property`. */
@Structure.FieldOrder("name", "format", "data")
internal class MpvEventProperty(p: Pointer) : Structure(p) {
    @JvmField var name: String? = null
    @JvmField var format: Int = 0
    @JvmField var data: Pointer? = null

    init {
        read()
    }
}

/** `mpv_event_log_message`. */
@Structure.FieldOrder("prefix", "level", "text", "log_level")
internal class MpvEventLogMessage(p: Pointer) : Structure(p) {
    @JvmField var prefix: String? = null
    @JvmField var level: String? = null
    @JvmField var text: String? = null
    @JvmField var log_level: Int = 0

    init {
        read()
    }
}

/** `mpv_event_end_file`. */
@Structure.FieldOrder("reason", "error", "playlist_entry_id", "playlist_insert_id", "playlist_insert_num_entries")
internal class MpvEventEndFile(p: Pointer) : Structure(p) {
    @JvmField var reason: Int = 0
    @JvmField var error: Int = 0
    @JvmField var playlist_entry_id: Long = 0
    @JvmField var playlist_insert_id: Long = 0
    @JvmField var playlist_insert_num_entries: Int = 0

    init {
        read()
    }
}
