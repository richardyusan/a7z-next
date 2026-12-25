package io.github.richardyusan.a7znext.engine

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/**
 * The process with root access. It's started with "su": app_process runs this class from the APK file.
 * It reads calls of [Engine] functions from stdin and writes results to stdout.
 * The process is closed, when the app closes the pipe.
 */
object RootServer {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            System.setProperty("a7z.engine", args[0])
            // another code must not write to our stdout
            val out = FileOutputStream(FileDescriptor.out)
            System.setOut(System.err)
            Native.init()
            serve(FileInputStream(FileDescriptor.`in`), out, Native)
        } catch (e: Throwable) {
            e.printStackTrace()
            exitProcess(1)
        }
        exitProcess(0)
    }

    fun serve(input: InputStream, output: OutputStream, engine: Engine) {
        val inp = DataInputStream(input.buffered(1 shl 16))
        val out = DataOutputStream(output.buffered(1 shl 16))
        val pool = Executors.newCachedThreadPool { Thread(it, "a7z-root").apply { isDaemon = true } }
        val methods = Engine::class.java.methods.associateBy { it.name }
        val answers = ConcurrentHashMap<Int, CompletableFuture<Any?>>()
        val askId = AtomicInteger()

        fun send(block: () -> Unit) = synchronized(out) { block(); out.flush() }

        class Listener(val id: Int) : EngineListener {
            private fun ask(name: String, vararg args: Any?): Any? {
                val n = askId.incrementAndGet()
                val future = CompletableFuture<Any?>()
                answers[n] = future
                send {
                    out.writeByte(Wire.ASK)
                    out.writeInt(n)
                    out.writeInt(id)
                    Wire.writeString(out, name)
                    Wire.write(out, arrayOf(*args))
                }
                return future.get()
            }

            override fun askPassword() = ask("askPassword") as String?

            override fun askOverwrite(
                oldPath: String, oldSize: Long, oldTime: Long,
                newPath: String, newSize: Long, newTime: Long, newIsFsFile: Boolean,
            ) = ask("askOverwrite", oldPath, oldSize, oldTime, newPath, newSize, newTime, newIsFsFile) as Int

            override fun askMemory(
                requiredGB: Int, limitGB: Int, arcPath: String, filePath: String,
                testMode: Boolean, showRemember: Boolean,
            ) = ask("askMemory", requiredGB, limitGB, arcPath, filePath, testMode, showRemember) as Int
        }

        send { Wire.writeString(out, Wire.HELLO) }
        try {
            while (true) {
                when (inp.readUnsignedByte()) {
                    Wire.CALL -> {
                        val id = inp.readInt()
                        val name = Wire.readString(inp)
                        @Suppress("UNCHECKED_CAST") val args = Wire.read(inp) as Array<Any?>
                        pool.execute {
                            try {
                                // the listener is sent as its number
                                if (name == "opNew") args[0] = Listener(args[0] as Int)
                                val method = methods[name] ?: throw EngineException(E_FAIL, "Unknown function: $name")
                                val res = method.invoke(engine, *args)
                                send { out.writeByte(Wire.RESULT); out.writeInt(id); Wire.write(out, res) }
                            } catch (t: Throwable) {
                                val e = (t as? InvocationTargetException)?.targetException ?: t
                                send {
                                    out.writeByte(Wire.ERROR)
                                    out.writeInt(id)
                                    out.writeInt((e as? EngineException)?.code ?: E_FAIL)
                                    Wire.write(out, e.message ?: e.toString())
                                }
                            }
                        }
                    }
                    Wire.ANSWER -> {
                        val id = inp.readInt()
                        val value = Wire.read(inp)
                        answers.remove(id)?.complete(value)
                    }
                    else -> throw EOFException()
                }
            }
        } catch (_: EOFException) {
        } finally {
            pool.shutdownNow()
        }
    }
}
