package org.motivepick.domain.model

/**
 * Keys that order the tasks of a list: a key between two others is always there, so a move changes one task. The
 * keys compare as plain strings, byte by byte. A port of fractional-indexing 3.2.0 by Rocicorp (CC0), the clients use
 * the same algorithm: https://github.com/rocicorp/fractional-indexing
 */
object OrderKeys {

    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private const val ZERO = '0'
    private val SMALLEST_INTEGER = "A" + "0".repeat(26)

    /** A key after a and before b, null means the start or the end. */
    fun between(a: String?, b: String?): String {
        a?.let(::validate)
        b?.let(::validate)
        require(a == null || b == null || a < b) { "$a >= $b" }
        if (a == null) {
            if (b == null) return "a$ZERO"
            val ib = integerPart(b)
            val fb = b.substring(ib.length)
            if (ib == SMALLEST_INTEGER) return ib + midpoint("", fb)
            if (ib < b) return ib
            return decrement(ib) ?: throw IllegalArgumentException("cannot decrement any more")
        }
        if (b == null) {
            val ia = integerPart(a)
            val fa = a.substring(ia.length)
            return increment(ia) ?: (ia + midpoint(fa, null))
        }
        val ia = integerPart(a)
        val fa = a.substring(ia.length)
        val ib = integerPart(b)
        val fb = b.substring(ib.length)
        if (ia == ib) return ia + midpoint(fa, fb)
        val i = increment(ia) ?: throw IllegalArgumentException("cannot increment any more")
        return if (i < b) i else ia + midpoint(fa, null)
    }

    /** n keys in order after a and before b, short ones if both are given. */
    fun between(a: String?, b: String?, n: Int): List<String> {
        if (n == 0) return emptyList()
        if (n == 1) return listOf(between(a, b))
        if (b == null) return generateSequence(between(a, null)) { between(it, null) }.take(n).toList()
        if (a == null) return generateSequence(between(null, b)) { between(null, it) }.take(n).toList().reversed()
        val mid = n / 2
        val c = between(a, b)
        return between(a, c, mid) + c + between(c, b, n - mid - 1)
    }

    fun isValid(key: String): Boolean = runCatching { validate(key) }.isSuccess

    private fun midpoint(a: String, b: String?): String {
        require(b == null || a < b) { "$a >= $b" }
        require(a.lastOrNull() != ZERO && b?.lastOrNull() != ZERO) { "trailing zero" }
        if (b != null) {
            var n = 0
            while ((a.getOrNull(n) ?: ZERO) == b[n]) n++
            if (n > 0) return b.substring(0, n) + midpoint(a.substring(n), b.substring(n))
        }
        val digitA = if (a.isNotEmpty()) DIGITS.indexOf(a[0]) else 0
        val digitB = if (b != null) DIGITS.indexOf(b[0]) else DIGITS.length
        return if (digitB - digitA > 1) {
            DIGITS[(digitA + digitB + 1) / 2].toString()
        } else if (b != null && b.length > 1) {
            b.substring(0, 1)
        } else {
            DIGITS[digitA] + midpoint(a.drop(1), null)
        }
    }

    private fun integerLength(head: Char): Int = when (head) {
        in 'a'..'z' -> head - 'a' + 2
        in 'A'..'Z' -> 'Z' - head + 2
        else -> throw IllegalArgumentException("invalid order key head: $head")
    }

    private fun integerPart(key: String): String {
        val length = integerLength(key[0])
        require(length <= key.length) { "invalid order key: $key" }
        return key.substring(0, length)
    }

    private fun validate(key: String) {
        require(key.isNotEmpty() && key != SMALLEST_INTEGER) { "invalid order key: $key" }
        require(key.all { it in DIGITS }) { "invalid order key: $key" }
        val i = integerPart(key)
        require(key.substring(i.length).lastOrNull() != ZERO) { "invalid order key: $key" }
    }

    private fun validateInteger(x: String) = require(x.length == integerLength(x[0])) { "invalid integer part of order key: $x" }

    private fun increment(x: String): String? {
        validateInteger(x)
        val head = x[0]
        val digits = x.substring(1).toMutableList()
        var carry = true
        var i = digits.size - 1
        while (carry && i >= 0) {
            val d = DIGITS.indexOf(digits[i]) + 1
            if (d == DIGITS.length) digits[i] = ZERO else {
                digits[i] = DIGITS[d]
                carry = false
            }
            i--
        }
        if (!carry) return head + digits.joinToString("")
        if (head == 'Z') return "a$ZERO"
        if (head == 'z') return null
        val h = head + 1
        if (h > 'a') digits.add(ZERO) else digits.removeAt(digits.size - 1)
        return h + digits.joinToString("")
    }

    private fun decrement(x: String): String? {
        validateInteger(x)
        val head = x[0]
        val digits = x.substring(1).toMutableList()
        var borrow = true
        var i = digits.size - 1
        while (borrow && i >= 0) {
            val d = DIGITS.indexOf(digits[i]) - 1
            if (d == -1) digits[i] = DIGITS.last() else {
                digits[i] = DIGITS[d]
                borrow = false
            }
            i--
        }
        if (!borrow) return head + digits.joinToString("")
        if (head == 'a') return "Z" + DIGITS.last()
        if (head == 'A') return null
        val h = head - 1
        if (h < 'Z') digits.add(DIGITS.last()) else digits.removeAt(digits.size - 1)
        return h + digits.joinToString("")
    }
}
