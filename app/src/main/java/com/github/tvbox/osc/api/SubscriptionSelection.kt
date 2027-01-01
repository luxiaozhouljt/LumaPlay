package com.github.tvbox.osc.api

import com.github.tvbox.osc.bean.Subscription
import okhttp3.HttpUrl

/** The active address is authoritative. A list reorder or deletion cannot opt into a new source. */
internal object SubscriptionSelection {
    fun sync(items: List<Subscription>, active: String) {
        val selected = items.firstOrNull { active.isNotBlank() && it.url == active }
        items.forEach { it.setChecked(it === selected) }
    }

    fun remove(items: MutableList<Subscription>, target: Subscription, active: String): String {
        if (!items.remove(target)) return active
        val next = if (target.url == active) "" else active
        sync(items, next)
        return next
    }

    fun origin(url: String): String? {
        val parsed = HttpUrl.parse(url.substringBefore(";pk;")) ?: return null
        return parsed.newBuilder().username("").password("").encodedPath("/")
            .query(null).fragment(null).build().toString().removeSuffix("/")
    }
}
