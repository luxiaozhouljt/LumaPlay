package com.github.tvbox.osc.ui.activity

/**
 * The first ID is the visible video. A second ID is a grant to release after
 * interruption. Never revoke a different feature's persisted permissions.
 * The caller serializes access, including recovery.
 */
internal abstract class PinStore {
    protected abstract var record: String
    protected abstract fun release(id: String)

    fun current(): String? {
        val saved = record
        val current = saved.substringBefore('/')
        val pending = saved.substringAfter('/', "")
        if (pending.isNotEmpty()) {
            release(pending)
            record = current
        }
        return current.ifEmpty { null }
    }

    fun replace(expected: String?, next: String, take: () -> Unit) {
        val old = current()
        check(expected == old)
        if (next == old) {
            take()
            return
        }
        // If acquisition or the final write fails, keep the previous selection.
        record = old.orEmpty() + "/" + next
        try {
            take()
            record = if (old == null) next else "$next/$old"
        } finally {
            current()
        }
    }

    fun remove(expected: String) {
        if (current() != expected) return
        release(expected)
        record = ""
    }
}
