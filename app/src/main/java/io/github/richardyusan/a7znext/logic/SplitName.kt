package io.github.richardyusan.a7znext.logic

/** Name of volume: "file.7z.001", "file.aa" (split of Linux). It's CSplitVolName from MultiStream.h of 7-Zip. */
class SplitName private constructor(private val prefix: String, private var changed: StringBuilder) {
    private val isLatin = changed.last() != '0' && changed.last() != '1'
    private val postfixChar = if (isLatin) changed.last() else '0'
    private var specPos = 0
    var isComplicated = false
        private set

    val name get() = prefix + changed

    /** Name of combined file */
    val combined: String = prefix.removeSuffix(".").ifEmpty { "file" }

    /** split of Linux adds 2 characters to names after "z": "yz" -> "zaaa" */
    fun addPostfix() {
        changed.append(postfixChar).append(postfixChar)
        specPos++
    }

    fun next(): Boolean {
        isComplicated = false
        var i = changed.length
        while (true) {
            i--
            val c = changed[i]
            if (isLatin) {
                if (c.lowercaseChar() != 'z') {
                    changed[i] = c + 1
                    if (changed[i].lowercaseChar() != 'z') return true
                    break
                }
                changed[i] = c - ('z' - 'a')
                if (i == 0) return false
            } else {
                if (c != '9') {
                    changed[i] = c + 1
                    if (changed[i] != '9') return true
                    break
                }
                changed[i] = '0'
                if (i == 0) {
                    specPos = -1
                    changed.insert(0, '1')
                    return true
                }
            }
        }
        if (i != specPos) return true
        if (i == 0) isComplicated = true else addPostfix()
        return true
    }

    companion object {
        fun parse(name: String): SplitName? {
            if (name.length < 2) return null
            var pos = name.length - 2
            if (name.endsWith("aa", true)) {
                while (pos > 0 && name[pos - 1].equals('a', true)) pos--
            } else {
                pos++
                if (name[pos] != '0' && name[pos] != '1') return null
                while (pos > 0 && name[pos - 1] == '0') pos--
                if (name.length - pos < 2 || pos == 0 || name[pos - 1] != '.') return null
            }
            return SplitName(name.substring(0, pos), StringBuilder(name.substring(pos)))
        }
    }
}
