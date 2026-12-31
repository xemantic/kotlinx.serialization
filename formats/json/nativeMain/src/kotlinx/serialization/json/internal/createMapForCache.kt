/*
 * Copyright 2017-2021 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license.
 */

package kotlinx.serialization.json.internal

import kotlin.concurrent.atomics.*

/**
 * Creates a map that can be used by several threads at once, like the ConcurrentHashMap on JVM.
 */
internal actual fun <K, V> createMapForCache(initialCapacity: Int): MutableMap<K, V> = CopyOnWriteMap()

/**
 * Reading takes no locks. Each change copies the map, which is fine for a cache with an entry per serializable class.
 */
@OptIn(ExperimentalAtomicApi::class)
private class CopyOnWriteMap<K, V> : AbstractMutableMap<K, V>() {
    // The maps in it are never modified.
    private val current = AtomicReference<Map<K, V>>(emptyMap())

    override fun get(key: K): V? = current.load()[key]

    override fun containsKey(key: K): Boolean = current.load().containsKey(key)

    override fun put(key: K, value: V): V? {
        while (true) {
            val old = current.load()
            val new = HashMap(old)
            val previous = new.put(key, value)
            if (current.compareAndSet(old, new)) return previous
        }
    }

    // A snapshot
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = HashMap(current.load()).entries
}
