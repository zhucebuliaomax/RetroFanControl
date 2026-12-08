package io.github.zhucebuliaomax.retrocontrol.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AppListFilterTest {
    private val music = InstalledAppInfo("Music", "test.player", isGame = false)
    private val game = InstalledAppInfo("Chess", "test.chess", isGame = true)
    private val catalog = listOf(music, game)

    @Test
    fun blankSearchUsesTheSelectedCategory() {
        assertEquals(catalog, filterInstalledApps(catalog, AppListFilter.ALL, ""))
        assertEquals(listOf(game), filterInstalledApps(catalog, AppListFilter.GAME, "  "))
        assertEquals(listOf(music), filterInstalledApps(catalog, AppListFilter.OTHER, ""))
    }

    @Test
    fun searchMatchesNamesAndPackagesAcrossCategories() {
        assertEquals(listOf(music), filterInstalledApps(catalog, AppListFilter.GAME, " PLAYER "))
        assertEquals(listOf(game), filterInstalledApps(catalog, AppListFilter.OTHER, "chEsS"))
        assertEquals(emptyList<InstalledAppInfo>(), filterInstalledApps(catalog, AppListFilter.ALL, "absent"))
    }

    @Test
    fun boundedIconCacheEvictsLeastRecentlyUsedAndPromotesOnGet() {
        val cache = BoundedIconCache<String, String>(maxEntries = 2)
        cache.put("a", "icon-a")
        cache.put("b", "icon-b")
        // Touch "a" so "b" becomes the least recently used entry.
        assertEquals("icon-a", cache.get("a"))

        cache.put("c", "icon-c")

        assertEquals(2, cache.size)
        assertTrue(cache.containsKey("a"))
        assertFalse(cache.containsKey("b"))
        assertTrue(cache.containsKey("c"))
        assertNull(cache.get("b"))
        assertEquals("icon-c", cache.get("c"))
    }

    @Test
    fun boundedIconCacheRespectsCapacityBoundAndRemove() {
        val cache = BoundedIconCache<String, Int>(maxEntries = 4)
        for (i in 0 until 20) {
            cache.put("pkg.$i", i)
        }

        assertEquals(4, cache.size)
        for (i in 0 until 16) {
            assertFalse(cache.containsKey("pkg.$i"))
        }
        for (i in 16 until 20) {
            assertTrue(cache.containsKey("pkg.$i"))
        }

        cache.remove("pkg.18")
        assertEquals(3, cache.size)
        assertFalse(cache.containsKey("pkg.18"))
    }

    @Test
    fun boundedIconCacheNegativeCacheBoundsAndClearsOnPut() {
        val cache = BoundedIconCache<String, String>(maxEntries = 4, maxMissingEntries = 3)
        cache.markMissing("m0")
        cache.markMissing("m1")
        cache.markMissing("m2")
        cache.markMissing("m3")

        assertFalse(cache.isMissing("m0"))
        assertTrue(cache.isMissing("m1"))
        assertTrue(cache.isMissing("m2"))
        assertTrue(cache.isMissing("m3"))

        cache.put("m2", "recovered")
        assertFalse(cache.isMissing("m2"))
        assertEquals("recovered", cache.get("m2"))

        cache.clear()
        assertEquals(0, cache.size)
        assertFalse(cache.isMissing("m1"))
        assertFalse(cache.isMissing("m3"))
    }

    @Test
    fun asyncIconCoordinatorDeduplicatesConcurrentRequests() = runBlocking {
        withTimeout(5_000L) {
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val cache = BoundedIconCache<String, String>(maxEntries = 8)
            val invocations = AtomicInteger(0)
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val coordinator = AsyncIconCoordinator(
                cache = cache,
                maxConcurrency = 3,
                scope = scope,
            ) { key ->
                invocations.incrementAndGet()
                started.complete(Unit)
                gate.await()
                "icon-$key"
            }

            try {
                val first = async(start = CoroutineStart.UNDISPATCHED) { coordinator.load("pkg.a") }
                val second = async(start = CoroutineStart.UNDISPATCHED) { coordinator.load("pkg.a") }

                started.await()
                gate.complete(Unit)

                assertEquals("icon-pkg.a", first.await())
                assertEquals("icon-pkg.a", second.await())
                assertEquals(1, invocations.get())
                assertEquals("icon-pkg.a", coordinator.getCached("pkg.a"))
                // Subsequent load hits cache without invoking loader again.
                assertEquals("icon-pkg.a", coordinator.load("pkg.a"))
                assertEquals(1, invocations.get())
            } finally {
                coordinator.clear()
                scope.cancel()
            }
        }
    }

    @Test
    fun asyncIconCoordinatorCancelsDecodeWhenSoleSubscriberCancels() = runBlocking {
        withTimeout(5_000L) {
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val cache = BoundedIconCache<String, String>(maxEntries = 8)
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val invocations = AtomicInteger(0)
            val coordinator = AsyncIconCoordinator(
                cache = cache,
                maxConcurrency = 3,
                scope = scope,
            ) { key ->
                val attempt = invocations.incrementAndGet()
                if (attempt == 1) {
                    started.complete(Unit)
                    try {
                        gate.await()
                    } catch (e: CancellationException) {
                        cancelled.complete(Unit)
                        throw e
                    }
                }
                "icon-$key"
            }

            try {
                val job = launch(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.load("pkg.cancel")
                }
                started.await()
                job.cancelAndJoin()
                cancelled.await()

                assertFalse(cache.isMissing("pkg.cancel"))
                assertNull(coordinator.getCached("pkg.cancel"))
                // Subsequent request can load cleanly after prior cancellation.
                assertEquals("icon-pkg.cancel", coordinator.load("pkg.cancel"))
                assertEquals(2, invocations.get())
            } finally {
                coordinator.clear()
                scope.cancel()
            }
        }
    }

    @Test
    fun asyncIconCoordinatorKeepsDecodeRunningWhenOneOfTwoSubscribersCancels() = runBlocking {
        withTimeout(5_000L) {
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val cache = BoundedIconCache<String, String>(maxEntries = 8)
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val invocations = AtomicInteger(0)
            val coordinator = AsyncIconCoordinator(
                cache = cache,
                maxConcurrency = 3,
                scope = scope,
            ) { key ->
                invocations.incrementAndGet()
                started.complete(Unit)
                try {
                    gate.await()
                } catch (e: CancellationException) {
                    cancelled.complete(Unit)
                    throw e
                }
                "icon-$key"
            }

            try {
                val first = launch(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.load("pkg.shared")
                }
                val second = async(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.load("pkg.shared")
                }

                started.await()
                first.cancelAndJoin()
                assertFalse(cancelled.isCompleted)

                gate.complete(Unit)
                assertEquals("icon-pkg.shared", second.await())
                assertEquals(1, invocations.get())
                assertFalse(cancelled.isCompleted)
            } finally {
                coordinator.clear()
                scope.cancel()
            }
        }
    }

    @Test
    fun asyncIconCoordinatorRespectsMaxConcurrency() = runBlocking {
        withTimeout(5_000L) {
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val cache = BoundedIconCache<String, String>(maxEntries = 16)
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val reachedLimit = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val coordinator = AsyncIconCoordinator(
                cache = cache,
                maxConcurrency = 2,
                scope = scope,
            ) { key ->
                val current = active.incrementAndGet()
                maxObserved.accumulateAndGet(current) { prev, next -> maxOf(prev, next) }
                if (current == 2) {
                    reachedLimit.complete(Unit)
                }
                try {
                    gate.await()
                    "icon-$key"
                } finally {
                    active.decrementAndGet()
                }
            }

            try {
                val keys = (0 until 6).map { "pkg.$it" }
                val deferreds = keys.map { key ->
                    async(start = CoroutineStart.UNDISPATCHED) {
                        coordinator.load(key)
                    }
                }

                reachedLimit.await()
                assertEquals(2, maxObserved.get())
                gate.complete(Unit)

                val results = deferreds.awaitAll()
                assertEquals(keys.map { "icon-$it" }, results)
                assertTrue(maxObserved.get() <= 2)
                assertEquals(0, active.get())
            } finally {
                coordinator.clear()
                scope.cancel()
            }
        }
    }
}
