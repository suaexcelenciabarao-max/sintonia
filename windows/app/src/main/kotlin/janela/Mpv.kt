package tv.sintonia.janela

import com.sun.jna.*
import com.sun.jna.ptr.PointerByReference
import java.io.File

/** O reprodutor de vídeo (libmpv), chamado direto pelo programa. */
internal interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(h: Pointer): Int
    fun mpv_terminate_destroy(h: Pointer)
    fun mpv_set_option_string(h: Pointer, name: String, value: String): Int
    fun mpv_set_property_string(h: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(h: Pointer, name: String): Pointer?
    fun mpv_free(p: Pointer)
    fun mpv_command(h: Pointer, args: Array<String?>): Int
    fun mpv_command_async(h: Pointer, id: Long, args: Array<String?>): Int
    fun mpv_set_property_async(h: Pointer, id: Long, name: String, format: Int, data: Pointer): Int
    fun mpv_observe_property(h: Pointer, id: Long, name: String, format: Int): Int
    fun mpv_request_log_messages(h: Pointer, level: String): Int
    fun mpv_wait_event(h: Pointer, timeout: Double): Pointer?
    fun mpv_wakeup(h: Pointer)
    fun mpv_error_string(e: Int): String
    fun mpv_stream_cb_add_ro(h: Pointer, protocol: String, user: Pointer?, open: OpenFn): Int
    fun mpv_render_context_create(out: PointerByReference, h: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(r: Pointer, cb: UpdateFn?, ctx: Pointer?)
    fun mpv_render_context_update(r: Pointer): Long
    fun mpv_render_context_render(r: Pointer, params: Pointer): Int
    fun mpv_render_context_free(r: Pointer)

    fun interface UpdateFn : Callback { fun invoke(ctx: Pointer?) }
    fun interface OpenFn : Callback { fun invoke(user: Pointer?, uri: Pointer, info: Pointer): Int }
    fun interface ReadFn : Callback { fun invoke(cookie: Pointer?, buf: Pointer, n: Long): Long }
    fun interface SeekFn : Callback { fun invoke(cookie: Pointer?, off: Long): Long }
    fun interface SizeFn : Callback { fun invoke(cookie: Pointer?): Long }
    fun interface CloseFn : Callback { fun invoke(cookie: Pointer?) }

    companion object {
        val lib: LibMpv by lazy {
            val dir = Pasta.program("mpv"); System.setProperty("jna.library.path", dir.path)
            Native.load(File(dir, "libmpv-2.dll").path, LibMpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
        }
    }
}
