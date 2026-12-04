package io.github.zhucebuliaomax.retrocontrol.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppListFilterTest {
    private val music = InstalledAppInfo("Music", "test.player", null, isGame = false)
    private val game = InstalledAppInfo("Chess", "test.chess", null, isGame = true)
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
}
