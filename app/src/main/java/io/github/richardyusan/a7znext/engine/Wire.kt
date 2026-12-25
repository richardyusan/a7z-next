package io.github.richardyusan.a7znext.engine

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Format of values for connection between the app and the process with root access */
internal object Wire {
    private const val NULL = 0
    private const val FALSE = 1
    private const val TRUE = 2
    private const val INT = 3
    private const val LONG = 4
    private const val STRING = 5
    private const val BYTES = 6
    private const val INTS = 7
    private const val LONGS = 8
    private const val STRINGS = 9
    private const val OBJECTS = 10

    fun writeString(out: DataOutputStream, s: String) {
        // Names of files can contain unpaired surrogates, so UTF-8 is not used here
        out.writeInt(s.length)
        val bytes = ByteArray(s.length * 2)
        for (i in s.indices) {
            val c = s[i].code
            bytes[i * 2] = (c shr 8).toByte()
            bytes[i * 2 + 1] = c.toByte()
        }
        out.write(bytes)
    }

    fun readString(input: DataInputStream): String {
        val bytes = ByteArray(input.readInt() * 2)
        input.readFully(bytes)
        val chars = CharArray(bytes.size / 2) {
            (((bytes[it * 2].toInt() and 0xFF) shl 8) or (bytes[it * 2 + 1].toInt() and 0xFF)).toChar()
        }
        return String(chars)
    }

    fun write(out: DataOutputStream, v: Any?) {
        when (v) {
            null, Unit -> out.writeByte(NULL)
            is Boolean -> out.writeByte(if (v) TRUE else FALSE)
            is Int -> { out.writeByte(INT); out.writeInt(v) }
            is Long -> { out.writeByte(LONG); out.writeLong(v) }
            is String -> { out.writeByte(STRING); writeString(out, v) }
            is ByteArray -> { out.writeByte(BYTES); out.writeInt(v.size); out.write(v) }
            is IntArray -> { out.writeByte(INTS); out.writeInt(v.size); v.forEach(out::writeInt) }
            is LongArray -> { out.writeByte(LONGS); out.writeInt(v.size); v.forEach(out::writeLong) }
            is Array<*> -> {
                val strings = v.javaClass.componentType == String::class.java
                out.writeByte(if (strings) STRINGS else OBJECTS)
                out.writeInt(v.size)
                v.forEach { write(out, it) }
            }
            else -> throw IOException("Unsupported type: ${v.javaClass}")
        }
    }

    fun read(input: DataInputStream): Any? = when (val type = input.readUnsignedByte()) {
        NULL -> null
        FALSE -> false
        TRUE -> true
        INT -> input.readInt()
        LONG -> input.readLong()
        STRING -> readString(input)
        BYTES -> ByteArray(input.readInt()).also(input::readFully)
        INTS -> IntArray(input.readInt()) { input.readInt() }
        LONGS -> LongArray(input.readInt()) { input.readLong() }
        STRINGS -> arrayOfNulls<String>(input.readInt()).also { a -> for (i in a.indices) a[i] = read(input) as String? }
        OBJECTS -> arrayOfNulls<Any?>(input.readInt()).also { a -> for (i in a.indices) a[i] = read(input) }
        else -> throw IOException("Incorrect data: $type")
    }

    // types of messages
    const val CALL = 1        // id, name of function, arguments
    const val RESULT = 2      // id, value
    const val ERROR = 3       // id, code, message
    const val ASK = 4         // id, id of listener, name of function, arguments
    const val ANSWER = 5      // id, value

    const val HELLO = "a7z-next root 1"
}
