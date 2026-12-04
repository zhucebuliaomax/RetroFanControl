package io.github.zhucebuliaomax.retrocontrol.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsPreferenceRow
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsSectionTitle
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsSegmentGroup
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsStandaloneFooterText
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsTokens

internal data class TileGuideIconItem(
    @param:DrawableRes val iconRes: Int,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
)

internal data class TileGuideCard(
    @param:StringRes val titleRes: Int,
    @param:StringRes val footerRes: Int,
    val items: List<TileGuideIconItem>,
)

internal val TileGuideCatalog: List<TileGuideCard> = listOf(
    TileGuideCard(
        titleRes = R.string.tile_fan_label,
        footerRes = R.string.tile_guide_fan_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_fan_on,
                titleRes = R.string.tile_on,
                descriptionRes = R.string.tile_guide_fan_on_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_fan_off,
                titleRes = R.string.tile_off,
                descriptionRes = R.string.tile_guide_fan_off_desc,
            ),
        ),
    ),
    TileGuideCard(
        titleRes = R.string.tile_joystick_label,
        footerRes = R.string.tile_guide_joystick_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_joystick_on,
                titleRes = R.string.tile_on,
                descriptionRes = R.string.tile_guide_joystick_on_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_joystick_off,
                titleRes = R.string.tile_off,
                descriptionRes = R.string.tile_guide_joystick_off_desc,
            ),
        ),
    ),
    TileGuideCard(
        titleRes = R.string.tile_button_layout_label,
        footerRes = R.string.tile_guide_button_layout_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_button_layout_nintendo,
                titleRes = R.string.button_layout_nintendo,
                descriptionRes = R.string.tile_guide_button_nintendo_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_button_layout_xbox,
                titleRes = R.string.button_layout_xbox,
                descriptionRes = R.string.tile_guide_button_xbox_desc,
            ),
        ),
    ),
    TileGuideCard(
        titleRes = R.string.tile_performance_label,
        footerRes = R.string.tile_guide_freq_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_freq_stock,
                titleRes = R.string.performance_stock,
                descriptionRes = R.string.tile_guide_freq_stock_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_freq_balanced,
                titleRes = R.string.performance_balanced,
                descriptionRes = R.string.tile_guide_freq_balanced_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_freq_eco,
                titleRes = R.string.performance_efficient,
                descriptionRes = R.string.tile_guide_freq_eco_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_freq_ultra_eco,
                titleRes = R.string.performance_battery_saver,
                descriptionRes = R.string.tile_guide_freq_ultra_eco_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_freq_custom,
                titleRes = R.string.tile_guide_freq_custom_title,
                descriptionRes = R.string.tile_guide_freq_custom_desc,
            ),
        ),
    ),
    TileGuideCard(
        titleRes = R.string.tile_ambilight_label,
        footerRes = R.string.tile_guide_ambilight_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_ambilight_on,
                titleRes = R.string.tile_on,
                descriptionRes = R.string.tile_guide_ambilight_on_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_ambilight_off,
                titleRes = R.string.tile_off,
                descriptionRes = R.string.tile_guide_ambilight_off_desc,
            ),
        ),
    ),
    TileGuideCard(
        titleRes = R.string.tile_overlay_label,
        footerRes = R.string.tile_guide_overlay_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_tile_overlay,
                titleRes = R.string.tile_guide_overlay_title,
                descriptionRes = R.string.tile_guide_overlay_desc,
            ),
        ),
    ),
    TileGuideCard(
        titleRes = R.string.tile_charge_speed_label,
        footerRes = R.string.tile_guide_charge_footer,
        items = listOf(
            TileGuideIconItem(
                iconRes = R.drawable.ic_charge_rapid,
                titleRes = R.string.charge_speed_rapid,
                descriptionRes = R.string.tile_guide_charge_rapid_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_charge_slow,
                titleRes = R.string.charge_speed_slow,
                descriptionRes = R.string.tile_guide_charge_slow_desc,
            ),
            TileGuideIconItem(
                iconRes = R.drawable.ic_charge_off,
                titleRes = R.string.charge_speed_not_charging,
                descriptionRes = R.string.tile_guide_charge_off_desc,
            ),
        ),
    ),
)

/** Read-only Quick Settings tiles guide shown inside Settings. */
@Composable
internal fun TilesGuideSection(
    modifier: Modifier = Modifier,
) {
    val totalItemCount = remember { TileGuideCatalog.sumOf { it.items.size } }
    val rowFocusRequesters = remember(totalItemCount) {
        List(totalItemCount) { FocusRequester() }
    }
    var flatIndex = 0

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.tiles_guide_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = SettingsTokens.sectionTitleInset),
        )
        Spacer(Modifier.height(20.dp))
        TileGuideCatalog.forEachIndexed { cardIndex, card ->
            SettingsSectionTitle(
                text = stringResource(card.titleRes),
                modifier = Modifier.padding(bottom = SettingsTokens.sectionTitleBottomPadding),
            )
            SettingsSegmentGroup {
                card.items.forEachIndexed { itemIndex, item ->
                    val currentFlatIndex = flatIndex++
                    SettingsPreferenceRow(
                        index = itemIndex,
                        count = card.items.size,
                        title = stringResource(item.titleRes),
                        summary = stringResource(item.descriptionRes),
                        onClick = {},
                        modifier = Modifier
                            .focusRequester(rowFocusRequesters[currentFlatIndex])
                            .focusProperties {
                                up = if (currentFlatIndex == 0) {
                                    FocusRequester.Default
                                } else {
                                    rowFocusRequesters[currentFlatIndex - 1]
                                }
                                down = if (currentFlatIndex == totalItemCount - 1) {
                                    FocusRequester.Default
                                } else {
                                    rowFocusRequesters[currentFlatIndex + 1]
                                }
                                left = FocusRequester.Default
                                right = FocusRequester.Default
                            },
                        leadingContent = {
                            Icon(
                                painter = painterResource(item.iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                    )
                }
            }
            SettingsStandaloneFooterText(
                text = AnnotatedString(stringResource(card.footerRes)),
            )
            if (cardIndex < TileGuideCatalog.lastIndex) {
                Spacer(Modifier.height(20.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
