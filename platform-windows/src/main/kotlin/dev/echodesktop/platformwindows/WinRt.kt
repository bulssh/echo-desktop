package dev.echodesktop.platformwindows

import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary

/** The few Windows Runtime calls Echo needs, through JNA (no native code of our own). */
internal object WinRt {
    @Suppress("FunctionName")
    private interface ComBase : StdCallLibrary {
        fun RoInitialize(type: Int): Int
        fun RoUninitialize()
        fun RoGetActivationFactory(className: Pointer?, iid: GUID, factory: PointerByReference): Int
        fun RoActivateInstance(className: Pointer?, instance: PointerByReference): Int
        fun WindowsCreateString(text: WString, length: Int, string: PointerByReference): Int
        fun WindowsDeleteString(string: Pointer?): Int
    }

    private const val MULTI_THREADED = 1
    private val comBase: ComBase by lazy { Native.load("combase", ComBase::class.java) }

    fun initialize() = check(comBase.RoInitialize(MULTI_THREADED), "RoInitialize")
    fun uninitialize() = comBase.RoUninitialize()

    /** Runs [block] with an HSTRING copy of [text] (null for an empty string, as Windows expects). */
    fun <T> withString(text: String, block: (Pointer?) -> T): T {
        val out = PointerByReference()
        check(comBase.WindowsCreateString(WString(text), text.length, out), "WindowsCreateString")
        return try { block(out.value) } finally { comBase.WindowsDeleteString(out.value) }
    }

    fun factory(className: String, iid: String): ComObject = withString(className) { name ->
        out { comBase.RoGetActivationFactory(name, GUID(iid), it) }
    }

    fun activate(className: String): ComObject = withString(className) { name -> out { comBase.RoActivateInstance(name, it) } }

    fun out(call: (PointerByReference) -> Int): ComObject {
        val ref = PointerByReference()
        check(call(ref), "WinRT call")
        return ComObject(ref.value ?: error("WinRT call returned nothing"))
    }

    fun check(hresult: Int, what: String) {
        if (hresult < 0) error("$what failed: 0x%08x".format(hresult))
    }
}

/** A COM interface pointer, called by position in its method table. Closing it releases the reference. */
internal class ComObject(val pointer: Pointer) : AutoCloseable {
    private fun invoke(slot: Int, args: Array<out Any?>): Int =
        Function.getFunction(pointer.getPointer(0).getPointer(slot.toLong() * Native.POINTER_SIZE)).invokeInt((listOf<Any?>(pointer) + args.asList()).toTypedArray())

    /** The answer itself, for a method that says more than whether it went well. */
    fun code(slot: Int, vararg args: Any?): Int = invoke(slot, args)
    fun call(slot: Int, vararg args: Any?) = WinRt.check(invoke(slot, args), "Method $slot")
    fun set(slot: Int, value: Boolean) = call(slot, (if (value) 1 else 0).toByte())
    fun get(slot: Int, vararg args: Any?): ComObject = WinRt.out { invoke(slot, args.asList().plus(it).toTypedArray()) }
    fun query(iid: String): ComObject = WinRt.out { invoke(QUERY_INTERFACE, arrayOf(GUID(iid), it)) }
    override fun close() { invoke(RELEASE, emptyArray()) }

    private companion object {
        const val QUERY_INTERFACE = 0
        const val RELEASE = 2
    }
}

/**
 * A WinRT event handler (`TypedEventHandler`, interface [iid]) that passes the event arguments to
 * [onEvent]. The object must stay referenced from Kotlin as long as Windows may call it, so its
 * COM reference count is not used.
 */
internal class EventHandler(iid: String, private val onEvent: (ComObject) -> Unit) {
    private fun interface QueryInterface : StdCallLibrary.StdCallCallback { fun callback(self: Pointer?, iid: Pointer?, out: Pointer?): Int }
    private fun interface RefCount : StdCallLibrary.StdCallCallback { fun callback(self: Pointer?): Int }
    private fun interface Invoke : StdCallLibrary.StdCallCallback { fun callback(self: Pointer?, sender: Pointer?, args: Pointer?): Int }

    private val supported = setOf(GUID(IUNKNOWN), GUID(IAGILE_OBJECT), GUID(iid)).map { it.toGuidString() }
    private val query = QueryInterface { self, wanted, out ->
        when {
            out == null || wanted == null -> E_POINTER
            GUID(wanted).toGuidString() in supported -> { out.setPointer(0, self); S_OK }
            else -> { out.setPointer(0, null); E_NOINTERFACE }
        }
    }
    private val refCount = RefCount { 1 }
    private val invoke = Invoke { _, _, args ->
        // The arguments belong to the caller: they are not released here.
        if (args != null) onEvent(ComObject(args))
        S_OK
    }
    private val table = Memory(4L * Native.POINTER_SIZE).apply {
        listOf(query, refCount, refCount, invoke).forEachIndexed { i, callback ->
            setPointer(i.toLong() * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(callback))
        }
    }

    val pointer: Pointer = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, table) }

    private companion object {
        const val S_OK = 0
        const val E_POINTER = 0x80004003.toInt()
        const val E_NOINTERFACE = 0x80004002.toInt()
        const val IUNKNOWN = "{00000000-0000-0000-C000-000000000046}"
        const val IAGILE_OBJECT = "{94EA2B94-E9CC-49E0-C0FF-EE64CA8F5B90}"
    }
}
