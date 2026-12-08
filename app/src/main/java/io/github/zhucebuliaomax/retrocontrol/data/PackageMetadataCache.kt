package io.github.zhucebuliaomax.retrocontrol.data

import android.content.Context
import android.content.pm.ApplicationInfo

data class PackageMetadata(
    val isGame: Boolean,
    val label: String,
)

/**
 * Thread-safe bounded LRU cache for package classification (`isGame`) and application labels.
 *
 * Avoids repeated `PackageManager.getApplicationInfo` / `getApplicationLabel` Binder IPCs on hot
 * foreground-switch and Quick Settings tile paths.
 */
class PackageMetadataCache(
    val maxEntries: Int = 128,
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be at least 1" }
    }

    private val lock = Any()
    private val entries = object : LinkedHashMap<String, PackageMetadata>(
        maxEntries.coerceAtMost(128),
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, PackageMetadata>?,
        ): Boolean = size > maxEntries
    }

    private var _missCount: Int = 0
    private var _hitCount: Int = 0

    val size: Int
        get() = synchronized(lock) { entries.size }

    internal val missCount: Int
        get() = synchronized(lock) { _missCount }

    internal val hitCount: Int
        get() = synchronized(lock) { _hitCount }

    fun getOrCompute(
        packageName: String,
        loader: (String) -> PackageMetadata,
    ): PackageMetadata {
        synchronized(lock) {
            entries[packageName]?.let { cached ->
                _hitCount += 1
                return cached
            }
            _missCount += 1
        }
        val computed = loader(packageName)
        synchronized(lock) {
            entries[packageName]?.let { existing ->
                return existing
            }
            entries[packageName] = computed
            return computed
        }
    }

    fun isGame(
        packageName: String?,
        loader: (String) -> PackageMetadata,
    ): Boolean {
        if (packageName.isNullOrBlank()) return false
        return getOrCompute(packageName, loader).isGame
    }

    fun label(
        packageName: String?,
        loader: (String) -> PackageMetadata,
    ): String? {
        if (packageName.isNullOrBlank()) return null
        return getOrCompute(packageName, loader).label
    }

    fun invalidate(packageName: String) {
        synchronized(lock) {
            entries.remove(packageName)
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    fun getOrLoad(context: Context, packageName: String): PackageMetadata {
        if (packageName.isBlank()) {
            return PackageMetadata(isGame = false, label = packageName)
        }
        return getOrCompute(packageName) { pkg ->
            runCatching {
                val packageManager = context.packageManager
                val info = packageManager.getApplicationInfo(pkg, 0)
                val isGame = info.category == ApplicationInfo.CATEGORY_GAME
                val label = packageManager.getApplicationLabel(info)
                    .toString()
                    .takeIf(String::isNotBlank)
                    ?: pkg
                PackageMetadata(isGame = isGame, label = label)
            }.getOrElse {
                PackageMetadata(isGame = false, label = pkg)
            }
        }
    }

    fun isGame(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return getOrLoad(context, packageName).isGame
    }

    fun label(context: Context, packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        return getOrLoad(context, packageName).label
    }

    companion object {
        val shared: PackageMetadataCache = PackageMetadataCache()
    }
}
