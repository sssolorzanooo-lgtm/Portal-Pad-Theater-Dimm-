package com.portalpad.app.ui.trackpad

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.portalpad.app.R
import com.portalpad.app.ui.theme.PhoneOnSurface
import com.portalpad.app.ui.theme.PhoneOnSurfaceMuted
import com.portalpad.app.ui.theme.PhonePrimary
import com.portalpad.app.ui.theme.PhonePrimaryBright
import com.portalpad.app.ui.theme.PhoneSurface
import com.portalpad.app.ui.theme.PhoneSurfaceElevated
import com.portalpad.app.ui.theme.PhoneTeal
import com.portalpad.app.ui.theme.PhoneWarning

@Composable
fun TrackpadTopBar(
    mode: TrackpadViewMode,
    onSelectMode: (TrackpadViewMode) -> Unit,
    onHideClick: () -> Unit,
    onSettingsClick: () -> Unit,
    theaterActive: Boolean = false,
    onTheaterClick: () -> Unit = {},
    theaterMenuContent: @Composable () -> Unit = {},
    showRecalibrate: Boolean = false,
    recalibrateHighlighted: Boolean = false,
    onRecalibrateClick: () -> Unit = {},
    showHeadGesturesToggle: Boolean = false,
    headGesturesEnabled: Boolean = true,
    onHeadGesturesToggleClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val hasGlassesQuickActions = showHeadGesturesToggle || showRecalibrate

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(PhoneSurface, RoundedCornerShape(28.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        val useInlineGlassesActions = maxWidth >= 520.dp

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Hide button — top-left corner; moves PortalPad back to the previous app
                // without sending a Home command to the external display.
                IconBubble(
                    onClick = onHideClick,
                    modifier = Modifier.testTag("top_bar_hide_button"),
                ) {
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = stringResource(R.string.hide_to_previous_app),
                        tint = PhoneOnSurfaceMuted,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(PhoneSurfaceElevated),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SegmentButton(
                        label = "Air Mouse",
                        selected = mode == TrackpadViewMode.AIR_MOUSE,
                        onClick = { onSelectMode(TrackpadViewMode.AIR_MOUSE) },
                        modifier = Modifier.weight(1f),
                    )
                    SegmentButton(
                        label = "Trackpad",
                        selected = mode == TrackpadViewMode.TRACKPAD,
                        onClick = { onSelectMode(TrackpadViewMode.TRACKPAD) },
                        modifier = Modifier.weight(1f),
                    )
                    SegmentButton(
                        label = "Remote",
                        selected = mode == TrackpadViewMode.REMOTE,
                        onClick = { onSelectMode(TrackpadViewMode.REMOTE) },
                        modifier = Modifier.weight(1f),
                    )
                }

                Box {
                    IconBubble(
                        onClick = onTheaterClick,
                        highlighted = theaterActive,
                        modifier = Modifier.testTag("top_bar_theater_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Theaters,
                            contentDescription = stringResource(R.string.theater_mode_cd),
                            tint = if (theaterActive) PhonePrimaryBright else PhoneOnSurfaceMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    theaterMenuContent()
                }

                if (useInlineGlassesActions && showHeadGesturesToggle) {
                    HeadGesturesIconButton(
                        enabled = headGesturesEnabled,
                        onClick = onHeadGesturesToggleClick,
                    )
                }

                if (useInlineGlassesActions && showRecalibrate) {
                    RecalibrateIconButton(
                        highlighted = recalibrateHighlighted,
                        onClick = onRecalibrateClick,
                    )
                }

                IconBubble(
                    onClick = onSettingsClick,
                    modifier = Modifier.testTag("top_bar_settings_button"),
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Open settings", tint = PhoneOnSurfaceMuted)
                }
            }

            // On portrait phones, keep the mode tabs spacious by placing connected glasses
            // quick actions on a slim integrated second row inside the top bar.
            if (!useInlineGlassesActions && hasGlassesQuickActions) {
                HorizontalDivider(
                    color = PhoneSurfaceElevated,
                    thickness = 1.dp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showHeadGesturesToggle) {
                        HeadGesturesActionPill(
                            enabled = headGesturesEnabled,
                            onClick = onHeadGesturesToggleClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (showRecalibrate) {
                        RecalibrateActionPill(
                            highlighted = recalibrateHighlighted,
                            onClick = onRecalibrateClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeadGesturesIconButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (enabled) PhoneTeal.copy(alpha = 0.18f) else PhoneWarning.copy(alpha = 0.18f),
        animationSpec = spring(),
        label = "headGesturesBg",
    )
    val border by animateColorAsState(
        targetValue = if (enabled) PhoneTeal.copy(alpha = 0.72f) else PhoneWarning.copy(alpha = 0.72f),
        animationSpec = spring(),
        label = "headGesturesBorder",
    )
    val tint by animateColorAsState(
        targetValue = if (enabled) PhoneTeal else PhoneWarning,
        animationSpec = spring(),
        label = "headGesturesTint",
    )
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable {
                runCatching { com.portalpad.app.PortalPadApp.instance.injector.buzz(longPress = false) }
                onClick()
            }
            .testTag("top_bar_head_gestures_button"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(bg)
                .border(1.dp, border, RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (enabled) Icons.Default.Sensors else Icons.Default.SensorsOff,
                contentDescription = stringResource(
                    if (enabled) R.string.head_gestures_on_cd else R.string.head_gestures_off_cd,
                ),
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun RecalibrateIconButton(
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable {
                runCatching { com.portalpad.app.PortalPadApp.instance.injector.buzz(longPress = false) }
                onClick()
            }
            .testTag("top_bar_recalibrate_button"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    if (highlighted) PhoneTeal.copy(alpha = 0.22f)
                    else PhoneSurfaceElevated,
                )
                .then(
                    if (highlighted) {
                        Modifier.border(
                            1.dp,
                            PhoneTeal.copy(alpha = 0.78f),
                            RoundedCornerShape(22.dp),
                        )
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.CenterFocusStrong,
                contentDescription = stringResource(R.string.recalibrate_normal_view_cd),
                tint = if (highlighted) PhoneTeal else PhoneOnSurfaceMuted,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun HeadGesturesActionPill(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (enabled) PhoneTeal.copy(alpha = 0.16f) else PhoneWarning.copy(alpha = 0.18f),
        animationSpec = spring(),
        label = "headGesturesPillBg",
    )
    val border by animateColorAsState(
        targetValue = if (enabled) PhoneTeal.copy(alpha = 0.65f) else PhoneWarning.copy(alpha = 0.72f),
        animationSpec = spring(),
        label = "headGesturesPillBorder",
    )
    val tint by animateColorAsState(
        targetValue = if (enabled) PhoneTeal else PhoneWarning,
        animationSpec = spring(),
        label = "headGesturesPillTint",
    )
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(20.dp))
            .clickable {
                runCatching { com.portalpad.app.PortalPadApp.instance.injector.buzz(longPress = false) }
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("top_bar_head_gestures_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = if (enabled) Icons.Default.Sensors else Icons.Default.SensorsOff,
            contentDescription = stringResource(
                if (enabled) R.string.head_gestures_on_cd else R.string.head_gestures_off_cd,
            ),
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringResource(
                if (enabled) R.string.head_gestures_on_label else R.string.head_gestures_off_label,
            ),
            color = tint,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun RecalibrateActionPill(
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (highlighted) PhoneTeal.copy(alpha = 0.22f) else PhoneSurfaceElevated,
        animationSpec = spring(),
        label = "recalibratePillBg",
    )
    val tint by animateColorAsState(
        targetValue = if (highlighted) PhoneTeal else PhoneOnSurface,
        animationSpec = spring(),
        label = "recalibratePillTint",
    )
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .then(
                if (highlighted) {
                    Modifier.border(
                        1.dp,
                        PhoneTeal.copy(alpha = 0.78f),
                        RoundedCornerShape(20.dp),
                    )
                } else {
                    Modifier
                },
            )
            .clickable {
                runCatching { com.portalpad.app.PortalPadApp.instance.injector.buzz(longPress = false) }
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("top_bar_recalibrate_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = Icons.Default.CenterFocusStrong,
            contentDescription = stringResource(R.string.recalibrate_normal_view_cd),
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringResource(R.string.recalibrate_short_label),
            color = tint,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The three modes selectable from the trackpad interface's top tab row. */
enum class TrackpadViewMode { AIR_MOUSE, TRACKPAD, REMOTE }

@Composable
private fun SegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) PhonePrimary else Color.Transparent
    val fg = if (selected) PhoneOnSurface else PhoneOnSurfaceMuted
    Box(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(bg)
            .clickable {
                runCatching { com.portalpad.app.PortalPadApp.instance.injector.buzz(longPress = false) }
                onClick()
            }
            .padding(vertical = 12.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun IconBubble(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                if (highlighted) PhonePrimary.copy(alpha = 0.25f)
                else PhoneSurfaceElevated,
            )
            .then(
                if (highlighted) {
                    Modifier.border(
                        1.dp,
                        PhonePrimaryBright.copy(alpha = 0.72f),
                        RoundedCornerShape(22.dp),
                    )
                } else {
                    Modifier
                },
            )
            .clickable {
                runCatching { com.portalpad.app.PortalPadApp.instance.injector.buzz(longPress = false) }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}
