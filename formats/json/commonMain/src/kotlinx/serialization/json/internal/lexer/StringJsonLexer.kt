/*
 * Copyright 2017-2021 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license.
 */

package kotlinx.serialization.json.internal

import kotlinx.serialization.json.*

internal fun StringJsonLexer(json: Json, source: String) =
    if (!json.configuration.allowComments)
        StringJsonLexer(source, json.configuration)
    else
        StringJsonLexerWithComments(source, json.configuration)

private const val MAX_EXACT_MANTISSA = 1L shl 53

private val EXACT_POWERS_OF_TEN = doubleArrayOf(
    1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11,
    1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18, 1e19, 1e20, 1e21, 1e22
)

@Suppress("unused")
internal open class StringJsonLexer(
    override val source: String,
    configuration: JsonConfiguration
) : AbstractJsonLexer(configuration) {

    override fun prefetchOrEof(position: Int): Int = if (position < source.length) position else -1

    override fun consumeNextToken(): Byte {
        val source = source
        var cpos = currentPosition
        while (cpos != -1 && cpos < source.length) {
            val c = source[cpos++]
            if (c.isWs()) continue
            currentPosition = cpos
            return charToTokenClass(c)
        }
        currentPosition = source.length
        return TC_EOF
    }

    override fun canConsumeValue(): Boolean {
        var current = currentPosition
        if (current == -1) return false
        val source = source
        while (current < source.length) {
            val c = source[current]
            // Inlined skipWhitespaces without field spill and nested loop. Also faster then char2TokenClass
            if (c.isWs()) {
                ++current
                continue
            }
            currentPosition = current
            return isValidValueStart(c)
        }
        currentPosition = current
        return false
    }

    override fun skipWhitespaces(): Int {
        var current = currentPosition
        if (current == -1) return current
        val source = source
        // Skip whitespaces
        while (current < source.length) {
            val c = source[current]
            // Faster than char2TokenClass actually
            if (c.isWs()) {
                ++current
            } else {
                break
            }
        }
        currentPosition = current
        return current
    }

    override fun consumeNextToken(expected: Char) {
        if (currentPosition == -1) unexpectedToken(expected)
        val source = source
        var cpos = currentPosition
        while (cpos < source.length) {
            val c = source[cpos++]
            if (c.isWs()) continue
            currentPosition = cpos
            if (c == expected) return
            unexpectedToken(expected)
        }
        currentPosition = -1 // for correct EOF reporting
        unexpectedToken(expected) // EOF
    }

    override fun consumeKeyString(): String {
        /*
         * For strings we assume that escaped symbols are rather an exception, so firstly
         * we optimistically scan for closing quote via intrinsified and blazing-fast 'indexOf',
         * than do our pessimistic check for backslash and fallback to slow-path if necessary.
         */
        consumeNextToken(STRING)
        val current = currentPosition
        val closingQuote = source.indexOf('"', current)
        if (closingQuote == -1) {
            // advance currentPosition to a token after the end of the string to guess position in the error msg
            // (not always correct, as `:`/`,` are valid contents of the string, but good guess anyway)
            val _ = consumeStringLenient()
            fail(TC_STRING, wasConsumed = false)
        }
        // Now we _optimistically_ know where the string ends (it might have been an escaped quote)
        for (i in current until closingQuote) {
            // Encountered escape sequence, should fallback to "slow" path and symbolic scanning
            if (source[i] == STRING_ESC) {
                return consumeString(source, currentPosition, i)
            }
        }
        this.currentPosition = closingQuote + 1
        return source.substring(current, closingQuote)
    }

    override fun consumeStringChunked(isLenient: Boolean, consumeChunk: (stringChunk: String) -> Unit) {
        (if (isLenient) consumeStringLenient() else consumeString()).chunked(BATCH_SIZE).forEach(consumeChunk)
    }

    /*
     * Skips an element without materializing its strings and literals and without boxing the stack of brackets.
     * Everything unusual (escape sequences, malformed or very deeply nested input) is left to 'skipElementByTokens',
     * which starts over from the beginning of the element, so the outcome and error messages are the same.
     */
    override fun skipElement(allowLenientStrings: Boolean) {
        val start = skipWhitespaces()
        val end = if (allowLenientStrings || peekedString != null) -1 else endOfElement(start)
        if (end == -1) skipElementByTokens(allowLenientStrings) else currentPosition = end
    }

    // Position after the element that starts at 'start', or -1 if it has to be processed token by token
    private fun endOfElement(start: Int): Int {
        val source = source
        val length = source.length
        if (start == -1 || start >= length) return -1
        var position = start
        when (source[start]) {
            BEGIN_LIST, BEGIN_OBJ -> {}
            STRING -> return endOfSimpleString(start)
            else -> {
                while (position < length && charToTokenClass(source[position]) == TC_OTHER) ++position
                return if (position == start) -1 else position
            }
        }
        var brackets = 0L // one bit per open bracket, the innermost is the lowest: 1 for '{', 0 for '['
        var depth = 0
        while (position < length) {
            when (source[position]) {
                STRING -> {
                    position = endOfSimpleString(position)
                    if (position == -1) return -1
                    continue
                }
                BEGIN_LIST, BEGIN_OBJ -> {
                    if (depth == Long.SIZE_BITS) return -1
                    brackets = (brackets shl 1) or (if (source[position] == BEGIN_OBJ) 1L else 0L)
                    ++depth
                }
                END_LIST, END_OBJ -> {
                    if ((brackets and 1L == 1L) != (source[position] == END_OBJ)) return -1
                    brackets = brackets ushr 1
                    if (--depth == 0) return position + 1
                }
            }
            ++position
        }
        return -1
    }

    // Position after the closing quote, or -1 if there is none or if the string contains an escape sequence
    private fun endOfSimpleString(openingQuote: Int): Int {
        val source = source
        for (i in openingQuote + 1 until source.length) {
            val c = source[i]
            if (c == STRING) return i + 1
            if (c == STRING_ESC) return -1
        }
        return -1
    }

    /*
     * If both the digits and the power of ten are exactly representable as doubles, a single multiplication or division
     * gives the correctly rounded result (W. D. Clinger, 1990), the same one as 'String.toDouble()'.
     */
    override fun tryConsumeSimpleDouble(): Double {
        var current = skipWhitespaces()
        if (current == -1 || peekedString != null) return Double.NaN
        val source = source
        val length = source.length
        val isNegative = current < length && source[current] == '-'
        if (isNegative) ++current

        var mantissa = 0L
        val start = current
        while (current < length) {
            val digit = source[current] - '0'
            if (digit !in 0..9) break
            if (mantissa > MAX_EXACT_MANTISSA) return Double.NaN
            mantissa = mantissa * 10 + digit
            ++current
        }
        if (current == start) return Double.NaN

        var fractionDigits = 0
        if (current < length && source[current] == '.') {
            val fractionStart = ++current
            while (current < length) {
                val digit = source[current] - '0'
                if (digit !in 0..9) break
                if (mantissa > MAX_EXACT_MANTISSA) return Double.NaN
                mantissa = mantissa * 10 + digit
                ++current
            }
            fractionDigits = current - fractionStart
            if (fractionDigits == 0) return Double.NaN
        }
        // An exponent, a suffix, or something malformed
        if (current < length && charToTokenClass(source[current]) == TC_OTHER) return Double.NaN
        if (mantissa > MAX_EXACT_MANTISSA || fractionDigits >= EXACT_POWERS_OF_TEN.size) return Double.NaN

        currentPosition = current
        val result = mantissa.toDouble() / EXACT_POWERS_OF_TEN[fractionDigits]
        return if (isNegative) -result else result
    }

    override fun tryConsumeKey(key: String): Boolean {
        val source = source
        val start = currentPosition + 1
        val end = start + key.length
        if (start == 0 || end >= source.length || source[start - 1] != STRING || source[end] != STRING) return false
        for (i in key.indices) {
            val c = key[i]
            if (c != source[start + i] || c == STRING || c == STRING_ESC) return false
        }
        currentPosition = end + 1
        return true
    }

    override fun peekLeadingMatchingValue(keyToMatch: String, isLenient: Boolean): String? {
        val positionSnapshot = currentPosition
        try {
            if (consumeNextToken() != TC_BEGIN_OBJ) return null // Malformed JSON, bailout
            val firstKey = peekString(isLenient)
            if (firstKey != keyToMatch) return null
            discardPeeked() // consume firstKey
            if (consumeNextToken() != TC_COLON) return null
            return peekString(isLenient)
        } finally {
            // Restore the position
            currentPosition = positionSnapshot
            discardPeeked()
        }
    }
}
