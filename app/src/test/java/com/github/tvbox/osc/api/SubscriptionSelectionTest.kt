package com.github.tvbox.osc.api

import com.github.tvbox.osc.bean.Subscription
import org.junit.Assert.*
import org.junit.Test

class SubscriptionSelectionTest {
    private val first = Subscription("A", "https://one.example/a").setChecked(true)
    private val second = Subscription("B", "https://two.example/b")
    private val items = mutableListOf(first, second)

    @Test fun deletingActiveNeverStartsAnotherSource() {
        second.setTop(true)
        assertEquals("", SubscriptionSelection.remove(items, first, first.url))
        assertEquals(listOf(second), items)
        assertFalse(second.isChecked)
    }

    @Test fun deletingInactiveLeavesSelectionIntact() {
        assertEquals(first.url, SubscriptionSelection.remove(items, second, first.url))
        assertTrue(first.isChecked)
    }

    @Test fun savedCheckmarksCannotSilentlyActivateAnAddress() {
        second.setChecked(true)
        SubscriptionSelection.sync(items, "")
        assertFalse(items.any { it.isChecked })
        SubscriptionSelection.sync(items, second.url)
        assertEquals(listOf(second), items.filter { it.isChecked })
    }

    @Test fun originOmitsPrivatePathQueryCredentialsAndKey() {
        assertEquals("https://one.example:8443", SubscriptionSelection.origin(
            "https://user:password@one.example:8443/private-token/config?auth=secret#part;pk;key"))
        assertEquals("http://[::1]", SubscriptionSelection.origin("http://[::1]:80/test"))
        assertNull(SubscriptionSelection.origin("local://identifier"))
        assertNull(SubscriptionSelection.origin("content://documents/private"))
        assertNull(SubscriptionSelection.origin("clan://localhost/data"))
    }
}
