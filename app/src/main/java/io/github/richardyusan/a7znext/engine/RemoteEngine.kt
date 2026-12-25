package io.github.richardyusan.a7znext.engine

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Client for [RootServer]. [engine] has all functions of the engine that works with root access. */
class RemoteEngine(input: InputStream, output: OutputStream, private val onClose: () -> Unit) {
    private val inp = DataInputStream(input.buffered(1 shl 16))
    private val out = DataOutputStream(output.buffered(1 shl 16))
    private val calls = ConcurrentHashMap<Int, CompletableFuture<Any?>>()
    private val listeners = ConcurrentHashMap<Int, EngineListener>()
    private val listenerOfOp = ConcurrentHashMap<Long, Int>()
    private val lastId = AtomicInteger()
    private val pool = Executors.newCachedThreadPool { Thread(it, "a7z-ask").apply { isDaemon = true } }

    @Volatile var isClosed = false
        private set

    val engine: Engine = Proxy.newProxyInstance(
        Engine::class.java.classLoader, arrayOf(Engine::class.java),
        InvocationHandler { proxy, method, args -> invoke(proxy, method, args ?: emptyArray()) },
    ) as Engine

    /** It waits for the first message of the process. "su" can ask the user in that time. */
    fun connect() {
        if (inp.readInt() != Wire.HELLO.length) throw IOException("Incorrect answer")
        val hello = String(CharArray(Wire.HELLO.length) { inp.readChar() })
        if (hello != Wire.HELLO) throw IOException("Incorrect answer")
        Thread(::readLoop, "a7z-root-reader").apply { isDaemon = true }.start()
    }

    private fun invoke(proxy: Any, method: Method, args: Array<Any?>): Any? {
        when (method.name) {
            "equals" -> return proxy === args[0]
            "hashCode" -> return System.identityHashCode(proxy)
            "toString" -> return "RemoteEngine"
        }
        val id = lastId.incrementAndGet()
        val listener = args.getOrNull(0) as? EngineListener
        if (listener != null) listeners[id] = listener
        val future = CompletableFuture<Any?>()
        calls[id] = future
        try {
            if (isClosed) throw IOException()
            synchronized(out) {
                out.writeByte(Wire.CALL)
                out.writeInt(id)
                Wire.writeString(out, method.name)
                Wire.write(out, if (listener != null) arrayOf<Any?>(id) else args.copyOf())
                out.flush()
            }
        } catch (_: IOException) {
            calls.remove(id)
            close()
            throw EngineException(E_FAIL, LOST)
        }
        val res = try {
            future.get()
        } catch (e: ExecutionException) {
            if (listener != null) listeners.remove(id)
            throw e.cause ?: e
        }
        if (listener != null) listenerOfOp[res as Long] = id
        if (method.name == "opFree") listenerOfOp.remove(args[0] as Long)?.let(listeners::remove)
        return res
    }

    private fun readLoop() {
        try {
            while (true) {
                val type = inp.readUnsignedByte()
                val id = inp.readInt()
                when (type) {
                    Wire.RESULT -> calls.remove(id)?.complete(Wire.read(inp))
                    Wire.ERROR -> {
                        val code = inp.readInt()
                        val message = Wire.read(inp) as String?
                        calls.remove(id)?.completeExceptionally(EngineException(code, message))
                    }
                    Wire.ASK -> {
                        val listener = listeners[inp.readInt()]
                        val name = Wire.readString(inp)
                        @Suppress("UNCHECKED_CAST") val a = Wire.read(inp) as Array<Any?>
                        pool.execute { answer(id, listener, name, a) }
                    }
                    else -> throw IOException("Incorrect answer")
                }
            }
        } catch (_: IOException) {
        } finally {
            close()
        }
    }

    private fun answer(id: Int, listener: EngineListener?, name: String, a: Array<Any?>) {
        val value: Any? = when {
            listener == null -> if (name == "askPassword") null else -1
            name == "askPassword" -> listener.askPassword()
            name == "askOverwrite" -> listener.askOverwrite(
                a[0] as String, a[1] as Long, a[2] as Long, a[3] as String, a[4] as Long, a[5] as Long, a[6] as Boolean,
            )
            else -> listener.askMemory(
                a[0] as Int, a[1] as Int, a[2] as String, a[3] as String, a[4] as Boolean, a[5] as Boolean,
            )
        }
        try {
            synchronized(out) {
                out.writeByte(Wire.ANSWER)
                out.writeInt(id)
                Wire.write(out, value)
                out.flush()
            }
        } catch (_: IOException) {
            close()
        }
    }

    fun close() {
        synchronized(this) {
            if (isClosed) return
            isClosed = true
        }
        runCatching { out.close() }
        runCatching { inp.close() }
        for (id in calls.keys) calls.remove(id)?.completeExceptionally(EngineException(E_FAIL, LOST))
        pool.shutdown()
        onClose()
    }

    private companion object {
        const val LOST = "The connection to the root process was closed"
    }
}
