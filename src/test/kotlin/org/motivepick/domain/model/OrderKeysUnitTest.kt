package org.motivepick.domain.model

import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.api.Test

// The cases of fractional-indexing, so the keys are the same as the clients make
class OrderKeysUnitTest {

    @ParameterizedTest
    @CsvSource(
        nullValues = ["null"],
        value = [
            "null, null, a0",
            "null, a0, Zz",
            "null, Zz, Zy",
            "a0, null, a1",
            "a1, null, a2",
            "a0, a1, a0V",
            "a1, a2, a1V",
            "a0V, a1, a0l",
            "Zz, a0, ZzV",
            "Zz, a1, a0",
            "null, Y00, Xzzz",
            "bzz, null, c000",
            "a0, a0V, a0G",
            "a0, a0G, a08",
            "b125, b129, b127",
            "a0, a1V, a1",
            "Zz, a01, a0",
            "null, a0V, a0",
            "null, b999, b99",
            "null, A00000000000000000000000000, invalid order key: A00000000000000000000000000",
            "null, A000000000000000000000000001, A000000000000000000000000000V",
            "zzzzzzzzzzzzzzzzzzzzzzzzzzy, null, zzzzzzzzzzzzzzzzzzzzzzzzzzz",
            "zzzzzzzzzzzzzzzzzzzzzzzzzzz, null, zzzzzzzzzzzzzzzzzzzzzzzzzzzV",
            "a00, null, invalid order key: a00",
            "a00, a1, invalid order key: a00",
            "0, 1, invalid order key head: 0",
            "a1, a0, a1 >= a0"
        ]
    )
    fun `should make the same keys as fractional-indexing`(a: String?, b: String?, expected: String) {
        val actual = try {
            OrderKeys.between(a, b)
        } catch (e: IllegalArgumentException) {
            e.message
        }
        assertThat(actual, equalTo(expected))
    }

    @Test
    fun `should make keys in order`() {
        assertThat(OrderKeys.between(null, null, 3), equalTo(listOf("a0", "a1", "a2")))
        assertThat(OrderKeys.between(null, "a0", 2), equalTo(listOf("Zy", "Zz")))
        val keys = OrderKeys.between("a0", "a1", 20)
        assertThat(keys, equalTo(keys.sorted()))
        assertThat(keys.toSet().size, equalTo(20))
    }
}
