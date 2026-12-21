package com.portalpad.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.portalpad.app.data.SideCorner
import com.portalpad.app.ui.theme.PhoneOnSurface
import com.portalpad.app.ui.theme.PhoneOnSurfaceDim
import com.portalpad.app.ui.theme.PhoneOnSurfaceMuted
import com.portalpad.app.ui.theme.PhonePrimary
import com.portalpad.app.ui.theme.PhonePrimaryBright
import com.portalpad.app.ui.theme.PhonePrimaryDim
import com.portalpad.app.ui.theme.PhoneSuccess
import com.portalpad.app.ui.theme.PhoneSurfaceElevated
import com.portalpad.app.ui.theme.PhoneSurfaceVariant
import com.portalpad.app.ui.theme.PhoneTeal
import com.portalpad.app.ui.theme.PhoneWarning
import com.portalpad.app.viture.LookDownPhase
import com.portalpad.app.viture.ParkSource
import com.portalpad.app.viture.VitureElectrochromicConfig
import com.portalpad.app.viture.VitureRuntimeState
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Independent Right-Tilt Pause & Dock settings section driven by head roll toward the right
 * shoulder. Mirrors all Look-Up Pause & Dock settings (on/off, 4-finger tap exit, docked corner
 * and size, mute toggle, optional double-tilt trigger, angle/re-arm/hold tuning, and live roll gauge).
 */
@Composable
internal fun VitureRightTiltSectionBlock(
    config: VitureElectrochromicConfig,
    state: VitureRuntimeState,
    onToggle: (Boolean) -> Unit,
    onCornerChange: (SideCorner) -> Unit,
    onSizeChange: (Int) -> Unit,
    onMuteToggle: (Boolean) -> Unit,
    onDoubleTapToggle: (Boolean) -> Unit,
    onFourFingerTapToggle: (Boolean) -> Unit,
    onTriggerAngleChange: (Float) -> Unit,
    onRearmAngleChange: (Float) -> Unit,
    onTriggerDwellChange: (Int) -> Unit,
    onResumeNow: () -> Unit,
) {
    val isRightTiltParkedHere = state.parkSource == ParkSource.RIGHT_TILT
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.55f))
            .border(
                width = 1.dp,
                color = when {
                    isRightTiltParkedHere -> PhoneTeal.copy(alpha = 0.65f)
                    config.rightTiltToggleEnabled -> PhonePrimary.copy(alpha = 0.55f)
                    else -> PhonePrimaryDim.copy(alpha = 0.35f)
                },
                shape = RoundedCornerShape(14.dp),
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onToggle(!config.rightTiltToggleEnabled) }
                .testTag("viture_right_tilt_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ScreenRotation,
                contentDescription = null,
                tint = when {
                    isRightTiltParkedHere -> PhoneTeal
                    config.rightTiltToggleEnabled -> PhonePrimaryBright
                    else -> PhoneOnSurfaceDim
                },
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Right-Tilt Pause & Dock",
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Tilt your ear toward your right shoulder to pause media, clear lens tint, and dock the screen.",
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = config.rightTiltToggleEnabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceVariant,
                ),
                modifier = Modifier.testTag("viture_right_tilt_switch"),
            )
        }

        AnimatedVisibility(visible = config.rightTiltToggleEnabled || isRightTiltParkedHere) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isRightTiltParkedHere) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PhoneTeal.copy(alpha = 0.14f))
                            .border(1.dp, PhoneTeal.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("viture_right_tilt_parked_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(PhoneTeal),
                        )
                        Text(
                            text = "Parked in ${lookUpCornerLabel(config.rightTiltSideCorner)} at ${config.rightTiltSideSizePct}% — tilt right or 4-finger tap to resume.",
                            color = PhoneTeal,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = onResumeNow,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("viture_right_tilt_resume_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Resume now",
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Resume",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                VitureRollTiltGauge(
                    config = config,
                    state = state,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                        .clickable { onFourFingerTapToggle(!config.rightTiltFourFingerTapEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("viture_right_tilt_four_finger_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.TouchApp,
                        contentDescription = null,
                        tint = if (config.rightTiltFourFingerTapEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "4-finger trackpad / air mouse tap",
                            color = PhoneOnSurface,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Exit any active gesture mode back to normal view with dim mode & recalibration.",
                            color = PhoneOnSurfaceDim,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Switch(
                        checked = config.rightTiltFourFingerTapEnabled,
                        onCheckedChange = onFourFingerTapToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PhoneOnSurface,
                            checkedTrackColor = PhonePrimary,
                            uncheckedThumbColor = PhoneOnSurfaceMuted,
                            uncheckedTrackColor = PhoneSurfaceElevated,
                        ),
                        modifier = Modifier.testTag("viture_right_tilt_four_finger_switch"),
                    )
                }

                Text(
                    text = "Docked position",
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                SideModeCornerGrid(
                    selectedCorner = config.rightTiltSideCorner,
                    testTagPrefix = "viture_right_tilt_corner",
                    onCornerChange = onCornerChange,
                )

                LabeledSettingSlider(
                    label = "Docked screen size",
                    valueLabel = "${config.rightTiltSideSizePct}%",
                    value = config.rightTiltSideSizePct.toFloat(),
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_SIDE_SIZE_PCT.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_SIDE_SIZE_PCT.toFloat(),
                    onValueChange = { onSizeChange(it.roundToInt()) },
                    testTag = "viture_right_tilt_size_slider",
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                        .clickable { onMuteToggle(!config.rightTiltMuteEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("viture_right_tilt_mute_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = null,
                        tint = if (config.rightTiltMuteEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mute audio while parked",
                            color = PhoneOnSurface,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Unmutes automatically when you resume.",
                            color = PhoneOnSurfaceDim,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Switch(
                        checked = config.rightTiltMuteEnabled,
                        onCheckedChange = onMuteToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PhoneOnSurface,
                            checkedTrackColor = PhonePrimary,
                            uncheckedThumbColor = PhoneOnSurfaceMuted,
                            uncheckedTrackColor = PhoneSurfaceElevated,
                        ),
                        modifier = Modifier.testTag("viture_right_tilt_mute_switch"),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                        .clickable { onDoubleTapToggle(!config.rightTiltDoubleTapEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("viture_right_tilt_double_tap_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenRotation,
                        contentDescription = null,
                        tint = if (config.rightTiltDoubleTapEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Require two quick right tilts",
                            color = PhoneOnSurface,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Prevents accidental leans from triggering Right-Tilt. One tilt or a 4-finger tap exits.",
                            color = PhoneOnSurfaceDim,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Switch(
                        checked = config.rightTiltDoubleTapEnabled,
                        onCheckedChange = onDoubleTapToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PhoneOnSurface,
                            checkedTrackColor = PhonePrimary,
                            uncheckedThumbColor = PhoneOnSurfaceMuted,
                            uncheckedTrackColor = PhoneSurfaceElevated,
                        ),
                        modifier = Modifier.testTag("viture_right_tilt_double_tap_switch"),
                    )
                }

                LabeledSettingSlider(
                    label = "Right-tilt trigger angle",
                    valueLabel = "+${config.rightTiltAngleTriggerDeg.roundToInt()}°",
                    value = config.rightTiltAngleTriggerDeg,
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_TRIGGER_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_UP_TRIGGER_ANGLE_DEG,
                    onValueChange = onTriggerAngleChange,
                    testTag = "viture_right_tilt_trigger_angle_slider",
                )

                LabeledSettingSlider(
                    label = "Re-arm angle",
                    valueLabel = "+${config.rightTiltRearmAngleDeg.roundToInt()}°",
                    value = config.rightTiltRearmAngleDeg,
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_REARM_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_UP_REARM_ANGLE_DEG,
                    onValueChange = onRearmAngleChange,
                    testTag = "viture_right_tilt_rearm_angle_slider",
                )

                LabeledSettingSlider(
                    label = "Right-tilt hold delay",
                    valueLabel = "${config.rightTiltTriggerDwellMs} ms",
                    value = config.rightTiltTriggerDwellMs.toFloat(),
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_TRIGGER_DWELL_MS.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_TRIGGER_DWELL_MS.toFloat(),
                    onValueChange = { onTriggerDwellChange((it / 50f).roundToInt() * 50) },
                    testTag = "viture_right_tilt_trigger_dwell_slider",
                )

                Text(
                    text = "Only resumes media that Right-Tilt paused, and restores Theater Mode if it was active. Manually turning lens tint off pauses head-tilt Right-Tilt.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun VitureRollTiltGauge(
    config: VitureElectrochromicConfig,
    state: VitureRuntimeState,
) {
    val relRoll = state.relativeRollDeg
    val minAxis = -45f
    val maxAxis = 45f
    val span = maxAxis - minAxis

    val targetFraction = if (relRoll != null) {
        ((relRoll - minAxis) / span).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    val animatedRoll by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(stiffness = 220f),
        label = "vitureRollMarker",
    )

    val gaugeTrackColor = PhoneSurfaceElevated
    val gaugeBandColor = PhoneWarning
    val gaugeLevelColor = PhoneSuccess
    val gaugeTriggerColor = PhonePrimaryBright
    val gaugeInactiveDot = PhoneOnSurfaceDim
    val gaugeInactiveInner = PhoneSurfaceVariant
    val gaugeActiveOuter = PhoneOnSurface

    val dotColor = when {
        relRoll == null -> gaugeInactiveDot
        state.lookDownPhase == LookDownPhase.PAUSED_TINT_OFF -> PhoneWarning
        state.parkSource == ParkSource.RIGHT_TILT -> PhoneTeal
        relRoll >= config.rightTiltAngleTriggerDeg -> PhonePrimaryBright
        relRoll > config.rightTiltRearmAngleDeg -> PhoneWarning
        else -> PhoneSuccess
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PhoneSurfaceVariant.copy(alpha = 0.7f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Live Head Roll",
                color = PhoneOnSurfaceMuted,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = relRoll?.let {
                    when {
                        it.roundToInt() < 0 -> "Left ${abs(it.roundToInt())}°"
                        it.roundToInt() > 0 -> "Right ${it.roundToInt()}°"
                        else -> "Level 0°"
                    }
                } ?: "—",
                color = PhoneOnSurface,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("viture_live_roll_text"),
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics { contentDescription = "Live head roll tilt gauge" },
        ) {
            val w = size.width
            val h = size.height
            val trackH = 10.dp.toPx()
            val trackTop = (h - trackH) / 2f
            val r = CornerRadius(trackH / 2f, trackH / 2f)

            val rearmFrac = ((config.rightTiltRearmAngleDeg - minAxis) / span).coerceIn(0f, 1f)
            val triggerFrac = ((config.rightTiltAngleTriggerDeg - minAxis) / span).coerceIn(0f, 1f)

            drawRoundRect(
                color = gaugeTrackColor,
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = r,
            )
            // Level safe zone (up to re-arm)
            drawRoundRect(
                color = gaugeLevelColor.copy(alpha = 0.35f),
                topLeft = Offset(0f, trackTop),
                size = Size(w * rearmFrac, trackH),
                cornerRadius = r,
            )
            // Hysteresis band (re-arm to trigger)
            drawRect(
                color = gaugeBandColor.copy(alpha = 0.40f),
                topLeft = Offset(w * rearmFrac, trackTop),
                size = Size((w * (triggerFrac - rearmFrac)).coerceAtLeast(2f), trackH),
            )
            // Right-tilt trigger zone
            drawRoundRect(
                color = gaugeTriggerColor.copy(alpha = 0.50f),
                topLeft = Offset(w * triggerFrac, trackTop),
                size = Size(w * (1f - triggerFrac), trackH),
                cornerRadius = r,
            )

            // Center 0° tick
            drawLine(
                color = gaugeLevelColor,
                start = Offset(w * 0.5f, 3.dp.toPx()),
                end = Offset(w * 0.5f, h - 3.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // Re-arm & trigger divider ticks
            drawLine(
                color = gaugeLevelColor,
                start = Offset(w * rearmFrac, 1.dp.toPx()),
                end = Offset(w * rearmFrac, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = gaugeTriggerColor,
                start = Offset(w * triggerFrac, 1.dp.toPx()),
                end = Offset(w * triggerFrac, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )

            val markerX = (w * animatedRoll).coerceIn(4.dp.toPx(), w - 4.dp.toPx())
            drawCircle(
                color = if (relRoll != null) gaugeActiveOuter else gaugeInactiveDot,
                radius = 7.dp.toPx(),
                center = Offset(markerX, h / 2f),
            )
            drawCircle(
                color = if (relRoll != null) dotColor else gaugeInactiveInner,
                radius = 3.5.dp.toPx(),
                center = Offset(markerX, h / 2f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Left (-45°)",
                color = PhoneOnSurfaceDim,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = "Re-arm ≤ +${config.rightTiltRearmAngleDeg.roundToInt()}° · Tilt ≥ +${config.rightTiltAngleTriggerDeg.roundToInt()}°",
                color = PhoneOnSurfaceDim,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = "Right (+45°)",
                color = PhonePrimaryBright,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        if (state.lookDownPhase == LookDownPhase.PENDING_RIGHT_TILT ||
            state.lookDownPhase == LookDownPhase.AWAITING_SECOND_RIGHT_TILT
        ) {
            LinearProgressIndicator(
                progress = { state.dwellProgress.coerceIn(0f, 1f) },
                color = PhoneWarning,
                trackColor = PhoneSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
        }
    }
}
