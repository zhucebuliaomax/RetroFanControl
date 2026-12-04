@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package io.github.zhucebuliaomax.retrocontrol.ui

import android.graphics.Matrix
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.PathParser
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.data.IconMaskShape
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksState
import io.github.zhucebuliaomax.retrocontrol.designsystem.FocusScrollMargin
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsPreferenceRow
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsSegmentGroup
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsStandaloneFooterText

@StringRes
internal fun IconMaskShape.labelRes(): Int = when (this) {
    IconMaskShape.CIRCLE -> R.string.tools_icon_shape_circle
    IconMaskShape.SQUARE -> R.string.tools_icon_shape_square
    IconMaskShape.ROUNDED_RECT -> R.string.tools_icon_shape_rounded_rect
    IconMaskShape.ROUNDED_SQUARE -> R.string.tools_icon_shape_rounded_square
    IconMaskShape.SQUIRCLE -> R.string.tools_icon_shape_squircle
    IconMaskShape.TEARDROP -> R.string.tools_icon_shape_teardrop
    IconMaskShape.PEBBLE -> R.string.tools_icon_shape_pebble
    IconMaskShape.ARCH -> R.string.tools_icon_shape_arch
    IconMaskShape.HEXAGON -> R.string.tools_icon_shape_hexagon
    IconMaskShape.CLOVER -> R.string.tools_icon_shape_clover
}

@Composable
internal fun ToolsSection(
    state: Rp6TweaksState,
    hasRoot: Boolean,
    onSensorOrientEnabledChange: (Boolean) -> Unit,
    onLauncherUnfixEnabledChange: (Boolean) -> Unit,
    onIconMaskEnabledChange: (Boolean) -> Unit,
    onIconMaskShapeSelected: (IconMaskShape) -> Unit,
    modifier: Modifier = Modifier,
    sensorOrientModifier: Modifier = Modifier,
    launcherUnfixModifier: Modifier = Modifier,
    iconMaskModifier: Modifier = Modifier,
    iconMaskShapeModifier: Modifier = Modifier,
) {
    var showShapePicker by remember { mutableStateOf(false) }

    val sensorCanToggle = hasRoot && state.sensorOrientAvailable
    val launcherCanToggle = hasRoot && state.launcherUnfixAvailable
    val iconMaskCanToggle = hasRoot

    SettingsSegmentGroup(modifier) {
        SettingsPreferenceRow(
            index = 0,
            count = 1,
            title = stringResource(R.string.tools_sensor_orient_title),
            enabled = sensorCanToggle,
            onClick = { onSensorOrientEnabledChange(!state.sensorOrientEnabled) },
            modifier = sensorOrientModifier,
            trailingContent = {
                Switch(
                    checked = state.sensorOrientEnabled,
                    onCheckedChange = onSensorOrientEnabledChange,
                    enabled = sensorCanToggle,
                    modifier = Modifier.focusProperties { canFocus = false },
                )
            },
        )
    }
    SettingsStandaloneFooterText(
        text = AnnotatedString(stringResource(R.string.tools_sensor_orient_footer)),
    )

    Spacer(Modifier.height(20.dp))

    SettingsSegmentGroup {
        SettingsPreferenceRow(
            index = 0,
            count = 1,
            title = stringResource(R.string.tools_launcher_unfix_title),
            enabled = launcherCanToggle,
            onClick = { onLauncherUnfixEnabledChange(!state.launcherUnfixEnabled) },
            modifier = launcherUnfixModifier,
            trailingContent = {
                Switch(
                    checked = state.launcherUnfixEnabled,
                    onCheckedChange = onLauncherUnfixEnabledChange,
                    enabled = launcherCanToggle,
                    modifier = Modifier.focusProperties { canFocus = false },
                )
            },
        )
    }
    SettingsStandaloneFooterText(
        text = AnnotatedString(stringResource(R.string.tools_launcher_unfix_footer)),
    )

    Spacer(Modifier.height(20.dp))

    SettingsSegmentGroup {
        val itemCount = if (state.iconMaskEnabled) 2 else 1
        SettingsPreferenceRow(
            index = 0,
            count = itemCount,
            title = stringResource(R.string.tools_icon_mask_title),
            enabled = iconMaskCanToggle,
            onClick = { onIconMaskEnabledChange(!state.iconMaskEnabled) },
            modifier = iconMaskModifier,
            trailingContent = {
                Switch(
                    checked = state.iconMaskEnabled,
                    onCheckedChange = onIconMaskEnabledChange,
                    enabled = iconMaskCanToggle,
                    modifier = Modifier.focusProperties { canFocus = false },
                )
            },
        )
        if (state.iconMaskEnabled) {
            SettingsPreferenceRow(
                index = 1,
                count = itemCount,
                title = stringResource(R.string.tools_icon_mask_shape_title),
                summary = stringResource(state.iconMaskShape.labelRes()),
                enabled = iconMaskCanToggle,
                onClick = { showShapePicker = true },
                modifier = iconMaskShapeModifier,
                leadingContent = {
                    IconMaskShapePreview(
                        shape = state.iconMaskShape,
                        selected = true,
                        size = 24.dp,
                    )
                },
                trailingIcon = Icons.Default.ChevronRight,
            )
        }
    }
    SettingsStandaloneFooterText(
        text = AnnotatedString(stringResource(R.string.tools_icon_mask_footer)),
    )

    Spacer(Modifier.height(84.dp))

    if (showShapePicker) {
        IconMaskShapePickerDialog(
            selectedShape = state.iconMaskShape,
            onSelect = { shape ->
                showShapePicker = false
                if (shape != state.iconMaskShape) {
                    onIconMaskShapeSelected(shape)
                }
            },
            onDismiss = { showShapePicker = false },
        )
    }
}

@Composable
internal fun ToolsRebootFloatingActionButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn() + fadeIn(),
        exit = scaleOut() + fadeOut(),
    ) {
        ExtendedFloatingActionButton(
            onClick = onClick,
            modifier = modifier,
            icon = {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                )
            },
            text = { Text(stringResource(R.string.tools_reboot_fab)) },
        )
    }
}

@Composable
internal fun RebootConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.RestartAlt,
                contentDescription = null,
            )
        },
        title = { Text(stringResource(R.string.tools_reboot_dialog_title)) },
        text = { Text(stringResource(R.string.tools_reboot_dialog_message)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.tools_reboot_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun IconMaskShapePickerDialog(
    selectedShape: IconMaskShape,
    onSelect: (IconMaskShape) -> Unit,
    onDismiss: () -> Unit,
) {
    val shapes = IconMaskShape.entries
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(360.dp)
            .heightIn(max = 540.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.padding(
                    start = 24.dp,
                    top = 24.dp,
                    end = 24.dp,
                    bottom = 12.dp,
                )
            ) {
                Text(
                    text = stringResource(R.string.tools_icon_mask_shape_title),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.tools_icon_mask_shape_dialog_description),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                Box(Modifier.weight(1f, fill = false)) {
                    FocusScrollMargin(margin = 24.dp, topInset = 0.dp) {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                        ) {
                            shapes.forEachIndexed { index, shape ->
                                val isSelected = shape == selectedShape
                                SegmentedListItem(
                                    onClick = { onSelect(shape) },
                                    shapes = ListItemDefaults.segmentedShapes(index, shapes.size),
                                    leadingContent = {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = { onSelect(shape) },
                                            modifier = Modifier.focusProperties { canFocus = false },
                                        )
                                    },
                                    trailingContent = {
                                        IconMaskShapePreview(
                                            shape = shape,
                                            selected = isSelected,
                                            size = 26.dp,
                                        )
                                    },
                                    content = {
                                        Text(
                                            text = stringResource(shape.labelRes()),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun IconMaskShapePreview(
    shape: IconMaskShape,
    selected: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val fillColor: Color = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val strokeColor: Color = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val basePath = remember(shape.previewPathData) {
        runCatching { PathParser.createPathFromPathData(shape.previewPathData) }.getOrNull()
    }
    Canvas(modifier = modifier.size(size)) {
        if (basePath != null) {
            val inset = 1.5.dp.toPx()
            val scale = (this.size.minDimension - inset * 2f) / 100f
            val scaled = android.graphics.Path(basePath)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(inset, inset)
            }
            scaled.transform(matrix)
            val composePath = scaled.asComposePath()
            drawPath(path = composePath, color = fillColor)
            drawPath(
                path = composePath,
                color = strokeColor,
                style = Stroke(width = 1.75.dp.toPx()),
            )
        }
    }
}
