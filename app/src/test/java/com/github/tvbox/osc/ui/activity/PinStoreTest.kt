package com.github.tvbox.osc.ui.activity

import org.junit.Assert.*
import org.junit.Test

class PinStoreTest {
    private class Store(public override var record: String = "") : PinStore() {
        val grants = mutableSetOf("unrelated")
        override fun release(id: String) { grants.remove(id) }
        fun pick(id: String) = replace(current(), id) { grants.add(id) }
    }

    @Test fun replaceAndRemoveReleaseOnlyTheSelectedGrant() {
        val store = Store()
        store.pick("one")
        store.pick("one")
        store.pick("two")
        store.remove("one")
        assertEquals("two", store.current())
        assertEquals(setOf("unrelated", "two"), store.grants)
        store.remove("two")
        store.remove("two")
        assertNull(store.current())
        assertEquals(setOf("unrelated"), store.grants)
    }

    @Test fun failedReplacementKeepsExistingSelection() {
        val store = Store()
        store.pick("one")
        assertThrows(SecurityException::class.java) {
            store.replace("one", "two") { throw SecurityException() }
        }
        assertEquals("one", store.current())
        assertEquals(setOf("unrelated", "one"), store.grants)
    }

    @Test fun crashEitherSideOfCommitReleasesPendingGrant() {
        for ((record, expected) in listOf("one/two" to "one", "two/one" to "two")) {
            val store = Store(record)
            store.grants.addAll(listOf("one", "two"))
            assertEquals(expected, store.current())
            assertEquals(expected, store.record)
            assertEquals(setOf("unrelated", expected), store.grants)
        }
    }

    @Test fun staleActionCannotReplaceANewerPin() {
        val store = Store()
        store.pick("one")
        assertThrows(IllegalStateException::class.java) {
            store.replace(null, "two") { fail("Unexpected grant request") }
        }
        assertEquals("one", store.current())
    }
}
