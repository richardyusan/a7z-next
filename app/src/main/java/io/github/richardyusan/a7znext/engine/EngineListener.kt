package io.github.richardyusan.a7znext.engine

/** Questions of the engine. They are called from the thread of the operation. */
interface EngineListener {
    /** @return password, or null to cancel */
    fun askPassword(): String?

    /**
     * Size is -1 and time is [Long.MIN_VALUE], if they are not known. Time is in milliseconds.
     * @return 0 - yes, 1 - yes to all, 2 - no, 3 - no to all, 4 - auto rename, another value - cancel
     */
    fun askOverwrite(
        oldPath: String, oldSize: Long, oldTime: Long,
        newPath: String, newSize: Long, newTime: Long, newIsFsFile: Boolean,
    ): Int

    /** @return negative value - cancel; bits 0-15: limit in GB, bit 16: save the limit, bit 17: remember, bit 18: skip the archive */
    fun askMemory(
        requiredGB: Int, limitGB: Int, arcPath: String, filePath: String,
        testMode: Boolean, showRemember: Boolean,
    ): Int
}

/** Error from C++ code. [code] is HRESULT value. */
class EngineException(val code: Int, message: String?) : RuntimeException(message)
