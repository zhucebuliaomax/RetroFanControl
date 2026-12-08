package io.github.zhucebuliaomax.retrocontrol.ui

import android.app.Application
import android.content.pm.LauncherApps
import android.os.Process
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class BoundedIconCache<K, V>(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxMissingEntries: Int = DEFAULT_MAX_MISSING_ENTRIES,
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxMissingEntries > 0) { "maxMissingEntries must be positive" }
    }

    private val lock = Any()
    private val entries = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }
    private val missing = object : LinkedHashMap<K, Unit>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Unit>?): Boolean =
            size > maxMissingEntries
    }

    val size: Int
        get() = synchronized(lock) { entries.size }

    fun get(key: K): V? = synchronized(lock) { entries[key] }

    fun put(key: K, value: V) {
        synchronized(lock) {
            missing.remove(key)
            entries[key] = value
        }
    }

    fun remove(key: K) {
        synchronized(lock) {
            entries.remove(key)
            missing.remove(key)
        }
    }

    fun containsKey(key: K): Boolean = synchronized(lock) { entries.containsKey(key) }

    fun isMissing(key: K): Boolean = synchronized(lock) { missing[key] != null }

    fun markMissing(key: K) {
        synchronized(lock) {
            entries.remove(key)
            missing[key] = Unit
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            missing.clear()
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 48
        const val DEFAULT_MAX_MISSING_ENTRIES = 128
    }
}

internal class AsyncIconCoordinator<K, V>(
    private val cache: BoundedIconCache<K, V>,
    maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val loader: suspend (K) -> V?,
) {
    init {
        require(maxConcurrency > 0) { "maxConcurrency must be positive" }
    }

    private class InFlightEntry<V>(
        val deferred: Deferred<V?>,
        var subscribers: Int = 0,
    )

    private val lock = Any()
    private val inFlight = HashMap<K, InFlightEntry<V>>()
    private val semaphore = Semaphore(maxConcurrency)

    fun getCached(key: K): V? = cache.get(key)

    suspend fun load(key: K): V? {
        cache.get(key)?.let { return it }
        if (cache.isMissing(key)) return null

        val entry = synchronized(lock) {
            cache.get(key)?.let { return it }
            if (cache.isMissing(key)) return null

            val existing = inFlight[key]?.takeIf { !it.deferred.isCancelled }
            if (existing != null) {
                existing.subscribers++
                existing
            } else {
                lateinit var created: InFlightEntry<V>
                val deferred = scope.async(start = CoroutineStart.LAZY) {
                    try {
                        semaphore.withPermit {
                            val loaded = loader(key)
                            if (loaded != null) {
                                cache.put(key, loaded)
                            } else {
                                cache.markMissing(key)
                            }
                            loaded
                        }
                    } finally {
                        synchronized(lock) {
                            if (inFlight[key] === created) {
                                inFlight.remove(key)
                            }
                        }
                    }
                }
                created = InFlightEntry(deferred = deferred, subscribers = 1)
                inFlight[key] = created
                created
            }
        }

        return try {
            entry.deferred.await()
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            null
        } finally {
            var shouldCancel = false
            synchronized(lock) {
                entry.subscribers = (entry.subscribers - 1).coerceAtLeast(0)
                if (entry.subscribers == 0 && !entry.deferred.isCompleted) {
                    if (inFlight[key] === entry) {
                        inFlight.remove(key)
                    }
                    shouldCancel = true
                }
            }
            if (shouldCancel) {
                entry.deferred.cancel()
            }
        }
    }

    fun clear() {
        val toCancel = synchronized(lock) {
            val snapshot = inFlight.values.toList()
            inFlight.clear()
            snapshot
        }
        toCancel.forEach { it.deferred.cancel() }
        scope.coroutineContext.cancelChildren()
        cache.clear()
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENCY = 3
    }
}

class AppIconLoader(
    private val application: Application,
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val iconSizePx: Int = DEFAULT_ICON_SIZE_PX,
    maxConcurrency: Int = AsyncIconCoordinator.DEFAULT_MAX_CONCURRENCY,
) {
    private val cache = BoundedIconCache<String, ImageBitmap>(maxEntries = maxEntries)
    private val coordinator = AsyncIconCoordinator(
        cache = cache,
        maxConcurrency = maxConcurrency,
        loader = { packageName -> decodeIcon(packageName) },
    )

    fun getCached(packageName: String): ImageBitmap? = coordinator.getCached(packageName)

    suspend fun load(packageName: String): ImageBitmap? = coordinator.load(packageName)

    fun clear() {
        coordinator.clear()
    }

    private fun decodeIcon(packageName: String): ImageBitmap? {
        val drawable = runCatching {
            application.getSystemService(LauncherApps::class.java)
                ?.getActivityList(packageName, Process.myUserHandle())
                ?.firstOrNull()
                ?.getBadgedIcon(0)
        }.getOrNull() ?: runCatching {
            application.packageManager.getApplicationIcon(packageName)
        }.getOrNull() ?: return null

        return runCatching {
            drawable.toBitmap(width = iconSizePx, height = iconSizePx).asImageBitmap()
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = BoundedIconCache.DEFAULT_MAX_ENTRIES
        const val DEFAULT_ICON_SIZE_PX = 96
    }
}
