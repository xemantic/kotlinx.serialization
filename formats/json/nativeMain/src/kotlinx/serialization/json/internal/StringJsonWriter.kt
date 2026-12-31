package kotlinx.serialization.json.internal

/**
 * Collects the output in a [CharArray], like the implementation for JVM. A string is copied as a whole, and then searched for chars to escape.
 */
internal actual class StringJsonWriter actual constructor() : InternalJsonWriter {
    private var array: CharArray = CharArray(128)
    private var size = 0

    actual override fun writeLong(value: Long) {
        if (value == Long.MIN_VALUE) return write(value.toString()) // has no absolute value
        var rest = if (value < 0) -value else value
        var length = if (value < 0) 2 else 1
        var limit = rest
        while (limit >= 10) {
            limit /= 10
            ++length
        }
        ensureAdditionalCapacity(length)
        val arr = array
        var position = size + length
        size = position
        do {
            val next = rest / 10
            arr[--position] = '0' + (rest - next * 10).toInt()
            rest = next
        } while (rest != 0L)
        if (value < 0) arr[--position] = '-'
    }

    actual override fun writeChar(char: Char) {
        ensureAdditionalCapacity(1)
        array[size++] = char
    }

    actual override fun write(text: String) {
        val length = text.length
        if (length == 0) return
        ensureAdditionalCapacity(length)
        text.toCharArray(array, size, 0, text.length)
        size += length
    }

    actual override fun writeQuoted(text: String) {
        ensureAdditionalCapacity(text.length + 2)
        val arr = array
        var sz = size
        arr[sz++] = '"'
        val length = text.length
        text.toCharArray(arr, sz, 0, length)
        for (i in sz until sz + length) {
            val ch = arr[i].code
            // Do we have unescaped symbols?
            if (isCodePointRequiringEscapeSequence(ch)) {
                // Go to slow path
                return appendStringSlowPath(i - sz, i, text)
            }
        }
        // Update the state
        // Capacity is not ensured because we didn't hit the slow path and thus guessed it properly in the beginning
        sz += length
        arr[sz++] = '"'
        size = sz
    }

    private fun appendStringSlowPath(firstEscapedChar: Int, currentSize: Int, string: String) {
        var sz = currentSize
        for (i in firstEscapedChar until string.length) {
            /*
             * We ar already on slow path and haven't guessed the capacity properly.
             * Reserve +2 for backslash-escaped symbols on each iteration
             */
            sz = ensureTotalCapacity(sz, 2)
            val ch = string[i].code
            // Do we have unescaped symbols?
            if (ch < ESCAPE_MARKERS.size) {
                /*
                * Escape markers are populated for backslash-escaped symbols.
                * E.g. ESCAPE_MARKERS['\b'] == 'b'.toByte()
                * Everything else is populated with either zeros (no escapes)
                * or ones (unicode escape)
                */
                when (val marker = ESCAPE_MARKERS[ch]) {
                    0.toByte() -> {
                        array[sz++] = ch.toChar()
                    }
                    1.toByte() -> {
                        val escapedString = ESCAPE_STRINGS[ch]!!
                        sz = ensureTotalCapacity(sz, escapedString.length)
                        escapedString.toCharArray(array, sz, 0, escapedString.length)
                        sz += escapedString.length
                        size = sz // Update size so the next resize will take it into account
                    }
                    else -> {
                        array[sz] = '\\'
                        array[sz + 1] = marker.toInt().toChar()
                        sz += 2
                        size = sz // Update size so the next resize will take it into account
                    }
                }
            } else {
                array[sz++] = ch.toChar()
            }
        }
        sz = ensureTotalCapacity(sz, 1)
        array[sz++] = '"'
        size = sz
    }

    actual override fun release() {
        // nothing to flush
    }

    actual override fun toString(): String {
        return array.concatToString(0, size)
    }

    private fun ensureAdditionalCapacity(expected: Int) {
        ensureTotalCapacity(size, expected)
    }

    // Old size is passed and returned separately to avoid excessive [size] field read
    @IgnorableReturnValue
    private fun ensureTotalCapacity(oldSize: Int, additional: Int): Int {
        val newSize = oldSize + additional
        if (array.size <= newSize) {
            array = array.copyOf(newSize.coerceAtLeast(oldSize * 2))
        }
        return oldSize
    }
}
