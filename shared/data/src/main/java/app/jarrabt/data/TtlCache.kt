package app.jarrabt.data

/**
 * Tiny in-memory cache with a time-to-live (U-05). Pure and thread-safe; the clock is injectable for tests.
 * A value older than [ttlMs] is treated as absent. It never serves a failed load: callers only [put] on success.
 */
class TtlCache<K : Any, V : Any>(private val ttlMs: Long, private val now: () -> Long = System::currentTimeMillis) {
    private class Entry<V>(val value: V, val at: Long)

    private val map = HashMap<K, Entry<V>>()

    @Synchronized fun get(key: K): V? {
        val e = map[key] ?: return null
        if (now() - e.at >= ttlMs) { map.remove(key); return null }
        return e.value
    }

    @Synchronized fun put(key: K, value: V) { map[key] = Entry(value, now()) }

    @Synchronized fun clear() { map.clear() }
}
