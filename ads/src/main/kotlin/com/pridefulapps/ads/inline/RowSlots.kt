package com.pridefulapps.ads.inline

/**
 * Remembers one ad place per key. List rows are limited, because every loaded ad costs memory:
 * past [maxRows] the row that was used longest ago and is off screen gives up its ad.
 */
internal class RowSlots<T : Any>(
    private val maxRows: Int,
    private val isOnScreen: (T) -> Boolean,
    private val destroy: (T) -> Unit,
) {
    private val fixed = mutableMapOf<Int, T>()
    private val rows = linkedMapOf<String, T>()

    val all: List<T> get() = fixed.values + rows.values

    /** The place of a container on the screen. [isSame] is false when the caller now wants another kind of ad there. */
    fun container(id: Int, isSame: (T) -> Boolean, create: () -> T): T {
        fixed[id]?.let { if (isSame(it)) return it else destroy(it) }
        return create().also { fixed[id] = it }
    }

    fun row(key: String, isSame: (T) -> Boolean, create: () -> T): T {
        val known = rows.remove(key)
        val slot = known?.takeIf(isSame) ?: create().also { if (known != null) destroy(known) }
        // Put back at the end: the first entry is always the one used longest ago.
        rows[key] = slot
        while (rows.size > maxRows) {
            val oldest = rows.entries.firstOrNull { it.key != key && !isOnScreen(it.value) } ?: break
            rows.remove(oldest.key)
            destroy(oldest.value)
        }
        return slot
    }
}
