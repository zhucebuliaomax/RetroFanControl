package io.github.zhucebuliaomax.retrocontrol.tile

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.topjohnwu.superuser.Shell
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.RootAccessManager
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.service.SystemControlService
import java.util.concurrent.atomic.AtomicLong

/** Tap cycles every button-layout profile; long-press opens the profile chooser. */
class ButtonLayoutQuickSettingsTile : TileService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshGeneration = AtomicLong(0L)
    @Volatile
    private var isListening = false
    @Volatile
    private var lastObservedLayout: FaceButtonLayout? = null

    override fun onStartListening() {
        super.onStartListening()
        isListening = true
        val generation = refreshGeneration.incrementAndGet()
        val catalog = currentCatalog()
        val prefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        val selected = ButtonLayoutTilePreferences.selectedProfileId(prefs, catalog)
            ?.let(catalog::profile)
        applyTileState(
            selected = selected,
            layout = selected?.layout ?: lastObservedLayout ?: FaceButtonLayout.NINTENDO,
        )
        if (selected == null) {
            Shell.EXECUTOR.execute {
                val observedLayout = GamepadController.readState().getOrNull()?.layout
                    ?: return@execute
                lastObservedLayout = observedLayout
                mainHandler.post {
                    if (!isListening || refreshGeneration.get() != generation) return@post
                    val latestCatalog = currentCatalog()
                    val latestPrefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
                    val latestSelected = ButtonLayoutTilePreferences.selectedProfileId(
                        latestPrefs,
                        latestCatalog,
                    )?.let(latestCatalog::profile)
                    applyTileState(
                        selected = latestSelected,
                        layout = latestSelected?.layout ?: observedLayout,
                    )
                }
            }
        }
    }

    override fun onStopListening() {
        isListening = false
        refreshGeneration.incrementAndGet()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        refreshGeneration.incrementAndGet()
        val prefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        val catalog = ButtonLayoutProfilePreferences.load(prefs)
        val selected = ButtonLayoutTilePreferences.selectNext(prefs, catalog)
        selected?.let { CurrentAppControls.setButtonLayout(this, prefs, it.id) }
        applyTileState(
            selected = selected,
            layout = selected?.layout ?: lastObservedLayout ?: FaceButtonLayout.NINTENDO,
        )
        if (selected == null) return

        RootAccessManager.ensureRoot { granted ->
            if (granted) {
                runCatching { SystemControlService.startOrUpdate(applicationContext) }
            }
            requestRefresh(applicationContext)
        }
    }

    private fun currentCatalog(): ButtonLayoutProfileCatalog =
        ButtonLayoutProfilePreferences.load(
            getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE),
        )

    private fun applyTileState(
        selected: ButtonLayoutProfile?,
        layout: FaceButtonLayout,
    ) {
        qsTile?.apply {
            icon = Icon.createWithResource(
                applicationContext,
                if (layout == FaceButtonLayout.XBOX) {
                    R.drawable.ic_tile_button_layout_xbox
                } else {
                    R.drawable.ic_tile_button_layout_nintendo
                },
            )
            label = getString(R.string.tile_button_layout_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = selected?.name ?: getString(R.string.follow_system)
            }
            state = Tile.STATE_ACTIVE
            updateTile()
        }
    }

    companion object {
        fun requestRefresh(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, ButtonLayoutQuickSettingsTile::class.java),
            )
        }
    }
}
