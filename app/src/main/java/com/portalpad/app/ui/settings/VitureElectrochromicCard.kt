package com.portalpad.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.portalpad.app.PortalPadApp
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
import com.portalpad.app.viture.ClearTrigger
import com.portalpad.app.viture.LookAwayDirection
import com.portalpad.app.viture.LookDownPhase
import com.portalpad.app.viture.ParkSource
import com.portalpad.app.viture.VitureConnectionStatus
import com.portalpad.app.viture.VitureElectrochromicConfig
import com.portalpad.app.viture.VitureRuntimeState
import kotlin.math.roundToInt

@Composable
internal fun VitureElectrochromicSectionCard(
    defaultExpanded: Boolean = false,
) {
    val app = PortalPadApp.instance
    val prefs = app.prefs
    val controller = app.vitureGlasses
    val config by prefs.vitureElectrochromicConfig.collectAsState(initial = VitureElectrochromicConfig())
    val state by controller.state.collectAsState()

    CollapsibleCard(
        title = "Electrochromic Tint",
        defaultExpanded = defaultExpanded,
        modifier = Modifier.testTag("viture_electrochromic_card"),
        headerTestTag = "viture_electrochromic_card_header",
    ) {
        VitureElectrochromicCardBody(
            config = config,
            state = state,
            onConnectClick = {
                app.injector.buzz(longPress = false)
                controller.scanAndConnect(requestPermissionIfMissing = true)
            },
            onTintChange = { voltage ->
                controller.setManualFilmVoltage(voltage)
            },
            onAutoClearToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(autoClearEnabled = enabled) }
            },
            onLookDownAngleChange = { deg ->
                controller.updateConfig { it.withLookDownAngle(deg) }
            },
            onLookUpAngleChange = { deg ->
                controller.updateConfig { it.withLookUpAngle(deg) }
            },
            onLookDownDwellChange = { ms ->
                controller.updateConfig { it.copy(lookDownDwellMs = ms) }
            },
            onLookUpDwellChange = { ms ->
                controller.updateConfig { it.copy(lookUpDwellMs = ms) }
            },
            onLookAwayToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookAwayEnabled = enabled) }
            },
            onLookAwayAngleChange = { deg ->
                controller.updateConfig { it.withLookAwayAngle(deg) }
            },
            onLookAwayRestoreAngleChange = { deg ->
                controller.updateConfig { it.withLookAwayRestoreAngle(deg) }
            },
            onLookAwayDwellChange = { ms ->
                controller.updateConfig { it.copy(lookAwayDwellMs = ms) }
            },
            onLookAwayRestoreDwellChange = { ms ->
                controller.updateConfig { it.copy(lookAwayRestoreDwellMs = ms) }
            },
            onLookUpToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookUpToggleEnabled = enabled) }
            },
            onLookUpCornerChange = { corner ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookUpSideCorner = corner) }
            },
            onLookUpSizeChange = { pct ->
                controller.updateConfig { it.copy(lookUpSideSizePct = pct) }
            },
            onLookUpMuteToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookUpMuteEnabled = enabled) }
            },
            onLookUpDoubleTapToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookUpDoubleTapEnabled = enabled) }
            },
            onLookUpFourFingerTapToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookUpFourFingerTapEnabled = enabled) }
            },
            onLookDownSideModeToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookDownSideModeEnabled = enabled) }
            },
            onLookDownSideCornerChange = { corner ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookDownSideCorner = corner) }
            },
            onLookDownSideSizeChange = { pct ->
                controller.updateConfig { it.copy(lookDownSideSizePct = pct) }
            },
            onLookAwaySideModeToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookAwaySideModeEnabled = enabled) }
            },
            onLookAwaySideCornerChange = { corner ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookAwaySideCorner = corner) }
            },
            onLookAwaySideSizeChange = { pct ->
                controller.updateConfig { it.copy(lookAwaySideSizePct = pct) }
            },
            onLookAwaySeparateSideModeToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookAwaySeparateLeftRightSideMode = enabled) }
            },
            onLookAwayLeftCornerChange = { corner ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookAwayLeftSideCorner = corner) }
            },
            onLookAwayLeftSizeChange = { pct ->
                controller.updateConfig { it.copy(lookAwayLeftSideSizePct = pct) }
            },
            onLookAwayRightCornerChange = { corner ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(lookAwayRightSideCorner = corner) }
            },
            onLookAwayRightSizeChange = { pct ->
                controller.updateConfig { it.copy(lookAwayRightSideSizePct = pct) }
            },
            onLookUpTriggerAngleChange = { deg ->
                controller.updateConfig { it.withLookUpTriggerAngle(deg) }
            },
            onLookUpRearmAngleChange = { deg ->
                controller.updateConfig { it.withLookUpRearmAngle(deg) }
            },
            onLookUpTriggerDwellChange = { ms ->
                controller.updateConfig { it.copy(lookUpTriggerDwellMs = ms) }
            },
            onRightTiltToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(rightTiltToggleEnabled = enabled) }
            },
            onRightTiltCornerChange = { corner ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(rightTiltSideCorner = corner) }
            },
            onRightTiltSizeChange = { pct ->
                controller.updateConfig { it.copy(rightTiltSideSizePct = pct) }
            },
            onRightTiltMuteToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(rightTiltMuteEnabled = enabled) }
            },
            onRightTiltDoubleTapToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(rightTiltDoubleTapEnabled = enabled) }
            },
            onRightTiltFourFingerTapToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(rightTiltFourFingerTapEnabled = enabled) }
            },
            onRightTiltTriggerAngleChange = { deg ->
                controller.updateConfig { it.withRightTiltTriggerAngle(deg) }
            },
            onRightTiltRearmAngleChange = { deg ->
                controller.updateConfig { it.withRightTiltRearmAngle(deg) }
            },
            onRightTiltTriggerDwellChange = { ms ->
                controller.updateConfig { it.copy(rightTiltTriggerDwellMs = ms) }
            },
            onResumeFromLookUp = {
                app.injector.buzz(longPress = false)
                controller.resumeFromLookUpPark()
            },
            onVolumeChordRecalibrateToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(volumeChordRecalibrateEnabled = enabled) }
            },
            onWearAutoRecalibrateToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(wearAutoRecalibrateEnabled = enabled) }
            },
            onSteadyAutoCenterToggle = { enabled ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(steadyAutoCenterEnabled = enabled) }
            },
            onSteadyAutoCenterIncludePitchRollToggle = { include ->
                app.injector.buzz(longPress = false)
                controller.updateConfig { it.copy(steadyAutoCenterIncludePitchRoll = include) }
            },
            onSteadyAutoCenterHoldSecChange = { sec ->
                controller.updateConfig { it.copy(steadyAutoCenterHoldSec = sec) }
            },
            onCalibrateStraightAhead = {
                app.injector.buzz(longPress = false)
                controller.calibrateStraightAhead()
            },
            onResetCalibration = {
                app.injector.buzz(longPress = false)
                controller.resetBaselineOffset()
            },
        )
    }
}

@Composable
internal fun VitureElectrochromicCardBody(
    config: VitureElectrochromicConfig,
    state: VitureRuntimeState,
    onConnectClick: () -> Unit,
    onTintChange: (Float) -> Unit,
    onAutoClearToggle: (Boolean) -> Unit,
    onLookDownAngleChange: (Float) -> Unit,
    onLookUpAngleChange: (Float) -> Unit,
    onLookDownDwellChange: (Int) -> Unit,
    onLookUpDwellChange: (Int) -> Unit,
    onLookAwayToggle: (Boolean) -> Unit,
    onLookAwayAngleChange: (Float) -> Unit,
    onLookAwayRestoreAngleChange: (Float) -> Unit,
    onLookAwayDwellChange: (Int) -> Unit,
    onLookAwayRestoreDwellChange: (Int) -> Unit,
    onLookUpToggle: (Boolean) -> Unit = {},
    onLookUpCornerChange: (SideCorner) -> Unit = {},
    onLookUpSizeChange: (Int) -> Unit = {},
    onLookUpMuteToggle: (Boolean) -> Unit = {},
    onLookUpDoubleTapToggle: (Boolean) -> Unit = {},
    onLookUpFourFingerTapToggle: (Boolean) -> Unit = {},
    onLookDownSideModeToggle: (Boolean) -> Unit = {},
    onLookDownSideCornerChange: (SideCorner) -> Unit = {},
    onLookDownSideSizeChange: (Int) -> Unit = {},
    onLookAwaySideModeToggle: (Boolean) -> Unit = {},
    onLookAwaySideCornerChange: (SideCorner) -> Unit = {},
    onLookAwaySideSizeChange: (Int) -> Unit = {},
    onLookAwaySeparateSideModeToggle: (Boolean) -> Unit = {},
    onLookAwayLeftCornerChange: (SideCorner) -> Unit = {},
    onLookAwayLeftSizeChange: (Int) -> Unit = {},
    onLookAwayRightCornerChange: (SideCorner) -> Unit = {},
    onLookAwayRightSizeChange: (Int) -> Unit = {},
    onLookUpTriggerAngleChange: (Float) -> Unit = {},
    onLookUpRearmAngleChange: (Float) -> Unit = {},
    onLookUpTriggerDwellChange: (Int) -> Unit = {},
    onRightTiltToggle: (Boolean) -> Unit = {},
    onRightTiltCornerChange: (SideCorner) -> Unit = {},
    onRightTiltSizeChange: (Int) -> Unit = {},
    onRightTiltMuteToggle: (Boolean) -> Unit = {},
    onRightTiltDoubleTapToggle: (Boolean) -> Unit = {},
    onRightTiltFourFingerTapToggle: (Boolean) -> Unit = {},
    onRightTiltTriggerAngleChange: (Float) -> Unit = {},
    onRightTiltRearmAngleChange: (Float) -> Unit = {},
    onRightTiltTriggerDwellChange: (Int) -> Unit = {},
    onResumeFromLookUp: () -> Unit = {},
    onVolumeChordRecalibrateToggle: (Boolean) -> Unit = {},
    onWearAutoRecalibrateToggle: (Boolean) -> Unit = {},
    onSteadyAutoCenterToggle: (Boolean) -> Unit = {},
    onSteadyAutoCenterIncludePitchRollToggle: (Boolean) -> Unit = {},
    onSteadyAutoCenterHoldSecChange: (Int) -> Unit = {},
    onCalibrateStraightAhead: () -> Unit,
    onResetCalibration: () -> Unit,
) {
    val cleanCfg = remember(config) { config.sanitized() }

    Text(
        text = "Control electrochromic lens tint directly and automatically clear lenses when looking down at your phone. Auto-clear only runs while tint is turned on — pressing the glasses button to disable tint pauses it.",
        color = PhoneOnSurfaceMuted,
        style = MaterialTheme.typography.bodySmall,
    )

    // ── Connection & model banner ──────────────────────────────────────────
    VitureStatusBanner(state = state, onConnectClick = onConnectClick)

    // ── Live electrochromic tint slider / binary toggle ────────────────────
    VitureTintControlBlock(
        state = state,
        onTintChange = onTintChange,
    )

    // ── Auto-Clear on Look Down toggle ─────────────────────────────────────
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.65f))
            .border(1.dp, PhonePrimaryDim.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .clickable { onAutoClearToggle(!cleanCfg.autoClearEnabled) }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("viture_auto_clear_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = if (cleanCfg.autoClearEnabled) Icons.Default.RemoveRedEye else Icons.Default.VisibilityOff,
            contentDescription = null,
            tint = if (cleanCfg.autoClearEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Auto-clear on look down",
                color = PhoneOnSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Restores your previous tint when you look back up.",
                color = PhoneOnSurfaceMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            checked = cleanCfg.autoClearEnabled,
            onCheckedChange = onAutoClearToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PhoneOnSurface,
                checkedTrackColor = PhonePrimary,
                uncheckedThumbColor = PhoneOnSurfaceMuted,
                uncheckedTrackColor = PhoneSurfaceVariant,
            ),
            modifier = Modifier.testTag("viture_auto_clear_switch"),
        )
    }

    // ── Paused (glasses button / tint off) notice ──────────────────────────
    if (state.supportsElectrochromic &&
        (state.lookDownPhase == LookDownPhase.PAUSED_TINT_OFF || state.tintManuallyOff) &&
        (cleanCfg.autoClearEnabled || cleanCfg.lookAwayEnabled || cleanCfg.lookUpToggleEnabled || cleanCfg.rightTiltToggleEnabled)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PhoneWarning.copy(alpha = 0.14f))
                .border(1.dp, PhoneWarning.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("viture_paused_tint_off_banner"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.PauseCircleOutline,
                contentDescription = null,
                tint = PhoneWarning,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Paused — tint is off. Turn tint back on using the glasses button or slider to resume auto-clear.",
                color = PhoneWarning,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    // ── Temporarily cleared notice ─────────────────────────────────────────
    if (state.isTemporarilyCleared) {
        val restorePct = ((state.savedVoltageBeforeClear ?: 0f) * 100f).roundToInt()
        val reasonText = when (state.clearTrigger) {
            ClearTrigger.LOOK_AWAY -> when (state.lookAwayDirection) {
                LookAwayDirection.LEFT -> "looking left"
                LookAwayDirection.RIGHT -> "looking right"
                LookAwayDirection.NONE -> "looking away"
            }
            ClearTrigger.BOTH -> "looking down & away"
            ClearTrigger.LOOK_DOWN, ClearTrigger.NONE -> "looking down"
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PhoneTeal.copy(alpha = 0.14f))
                .border(1.dp, PhoneTeal.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                text = "Temporarily cleared ($reasonText) — will restore to $restorePct% when looking straight again.",
                color = PhoneTeal,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    // ── Live Pitch Horizon Gauge ───────────────────────────────────────────
    ViturePitchHorizonCard(
        config = cleanCfg,
        state = state,
    )

    // ── Look-Down Angle & Dwell Tuning Sliders ─────────────────────────────
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.5f))
            .border(1.dp, PhonePrimaryDim.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Look-Down Angles & Timing",
            color = PhoneOnSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        LabeledSettingSlider(
            label = "Look-down trigger angle",
            valueLabel = "${cleanCfg.lookDownAngleDeg.roundToInt()}°",
            value = cleanCfg.lookDownAngleDeg,
            valueRange = VitureElectrochromicConfig.MIN_LOOK_DOWN_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_DOWN_ANGLE_DEG,
            onValueChange = onLookDownAngleChange,
            testTag = "viture_look_down_angle_slider",
        )

        LabeledSettingSlider(
            label = "Look-up restore angle",
            valueLabel = "${cleanCfg.lookUpAngleDeg.roundToInt()}°",
            value = cleanCfg.lookUpAngleDeg,
            valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_UP_ANGLE_DEG,
            onValueChange = onLookUpAngleChange,
            testTag = "viture_look_up_angle_slider",
        )

        Text(
            text = "Keeps at least ${VitureElectrochromicConfig.MIN_HYSTERESIS_DEG.roundToInt()}° gap between trigger and restore to prevent lens flicker.",
            color = PhoneOnSurfaceDim,
            style = MaterialTheme.typography.bodySmall,
        )

        Spacer(modifier = Modifier.height(2.dp))

        LabeledSettingSlider(
            label = "Look-down hold delay",
            valueLabel = "${cleanCfg.lookDownDwellMs} ms",
            value = cleanCfg.lookDownDwellMs.toFloat(),
            valueRange = VitureElectrochromicConfig.MIN_LOOK_DOWN_DWELL_MS.toFloat()..VitureElectrochromicConfig.MAX_LOOK_DOWN_DWELL_MS.toFloat(),
            onValueChange = { onLookDownDwellChange((it / 50f).roundToInt() * 50) },
            testTag = "viture_look_down_dwell_slider",
        )

        LabeledSettingSlider(
            label = "Look-up restore delay",
            valueLabel = "${cleanCfg.lookUpDwellMs} ms",
            value = cleanCfg.lookUpDwellMs.toFloat(),
            valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_DWELL_MS.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_DWELL_MS.toFloat(),
            onValueChange = { onLookUpDwellChange((it / 50f).roundToInt() * 50) },
            testTag = "viture_look_up_dwell_slider",
        )

        SideModeDockControlsBlock(
            title = "Dock screen in Side Mode",
            subtitle = "Shrinks and parks the screen while looking down, then restores your previous layout and Theater Mode.",
            enabled = cleanCfg.lookDownSideModeEnabled,
            corner = cleanCfg.lookDownSideCorner,
            sizePct = cleanCfg.lookDownSideSizePct,
            testTagPrefix = "viture_look_down_side_mode",
            onToggle = onLookDownSideModeToggle,
            onCornerChange = onLookDownSideCornerChange,
            onSizeChange = onLookDownSideSizeChange,
        )
    }

    // ── Look-Away (Left / Right Turn) ──────────────────────────────────────
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.55f))
            .border(
                width = 1.dp,
                color = if (cleanCfg.lookAwayEnabled) PhonePrimary.copy(alpha = 0.55f) else PhonePrimaryDim.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onLookAwayToggle(!cleanCfg.lookAwayEnabled) }
                .testTag("viture_look_away_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.SwapHoriz,
                contentDescription = null,
                tint = if (cleanCfg.lookAwayEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Look-Away Auto-Clear",
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Turns tint off when you turn left or right to talk or react to a noise, then restores when looking straight again.",
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = cleanCfg.lookAwayEnabled,
                onCheckedChange = onLookAwayToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceVariant,
                ),
                modifier = Modifier.testTag("viture_look_away_switch"),
            )
        }

        AnimatedVisibility(visible = cleanCfg.lookAwayEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VitureYawHeadingGauge(
                    config = cleanCfg,
                    state = state,
                )

                LabeledSettingSlider(
                    label = "Look-away turn angle",
                    valueLabel = "±${cleanCfg.lookAwayAngleDeg.roundToInt()}°",
                    value = cleanCfg.lookAwayAngleDeg,
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_AWAY_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_AWAY_ANGLE_DEG,
                    onValueChange = onLookAwayAngleChange,
                    testTag = "viture_look_away_angle_slider",
                )

                LabeledSettingSlider(
                    label = "Look-center restore angle",
                    valueLabel = "±${cleanCfg.lookAwayRestoreAngleDeg.roundToInt()}°",
                    value = cleanCfg.lookAwayRestoreAngleDeg,
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_AWAY_RESTORE_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_AWAY_RESTORE_ANGLE_DEG,
                    onValueChange = onLookAwayRestoreAngleChange,
                    testTag = "viture_look_away_restore_angle_slider",
                )

                LabeledSettingSlider(
                    label = "Look-away hold delay",
                    valueLabel = "${cleanCfg.lookAwayDwellMs} ms",
                    value = cleanCfg.lookAwayDwellMs.toFloat(),
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_AWAY_DWELL_MS.toFloat()..VitureElectrochromicConfig.MAX_LOOK_AWAY_DWELL_MS.toFloat(),
                    onValueChange = { onLookAwayDwellChange((it / 50f).roundToInt() * 50) },
                    testTag = "viture_look_away_dwell_slider",
                )

                LabeledSettingSlider(
                    label = "Look-center restore delay",
                    valueLabel = "${cleanCfg.lookAwayRestoreDwellMs} ms",
                    value = cleanCfg.lookAwayRestoreDwellMs.toFloat(),
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_AWAY_RESTORE_DWELL_MS.toFloat()..VitureElectrochromicConfig.MAX_LOOK_AWAY_RESTORE_DWELL_MS.toFloat(),
                    onValueChange = { onLookAwayRestoreDwellChange((it / 50f).roundToInt() * 50) },
                    testTag = "viture_look_away_restore_dwell_slider",
                )

                LookAwaySideModeDockBlock(
                    enabled = cleanCfg.lookAwaySideModeEnabled,
                    sharedCorner = cleanCfg.lookAwaySideCorner,
                    sharedSizePct = cleanCfg.lookAwaySideSizePct,
                    separateLeftRight = cleanCfg.lookAwaySeparateLeftRightSideMode,
                    leftCorner = cleanCfg.lookAwayLeftSideCorner,
                    leftSizePct = cleanCfg.lookAwayLeftSideSizePct,
                    rightCorner = cleanCfg.lookAwayRightSideCorner,
                    rightSizePct = cleanCfg.lookAwayRightSideSizePct,
                    onToggle = onLookAwaySideModeToggle,
                    onSharedCornerChange = onLookAwaySideCornerChange,
                    onSharedSizeChange = onLookAwaySideSizeChange,
                    onSeparateLeftRightToggle = onLookAwaySeparateSideModeToggle,
                    onLeftCornerChange = onLookAwayLeftCornerChange,
                    onLeftSizeChange = onLookAwayLeftSizeChange,
                    onRightCornerChange = onLookAwayRightCornerChange,
                    onRightSizeChange = onLookAwayRightSizeChange,
                )

                Text(
                    text = "Stays cleared until you look back near center. Tap Calibrate straight below if you shift your chair or seating direction.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    // ── Look-Up Pause & Dock (Latch Toggle) ────────────────────────────────
    VitureLookUpSectionBlock(
        config = cleanCfg,
        state = state,
        onToggle = onLookUpToggle,
        onCornerChange = onLookUpCornerChange,
        onSizeChange = onLookUpSizeChange,
        onMuteToggle = onLookUpMuteToggle,
        onDoubleTapToggle = onLookUpDoubleTapToggle,
        onFourFingerTapToggle = onLookUpFourFingerTapToggle,
        onTriggerAngleChange = onLookUpTriggerAngleChange,
        onRearmAngleChange = onLookUpRearmAngleChange,
        onTriggerDwellChange = onLookUpTriggerDwellChange,
        onResumeNow = onResumeFromLookUp,
    )

    // ── Right-Tilt Pause & Dock (Head Roll Latch Toggle) ──────────────────
    VitureRightTiltSectionBlock(
        config = cleanCfg,
        state = state,
        onToggle = onRightTiltToggle,
        onCornerChange = onRightTiltCornerChange,
        onSizeChange = onRightTiltSizeChange,
        onMuteToggle = onRightTiltMuteToggle,
        onDoubleTapToggle = onRightTiltDoubleTapToggle,
        onFourFingerTapToggle = onRightTiltFourFingerTapToggle,
        onTriggerAngleChange = onRightTiltTriggerAngleChange,
        onRearmAngleChange = onRightTiltRearmAngleChange,
        onTriggerDwellChange = onRightTiltTriggerDwellChange,
        onResumeNow = onResumeFromLookUp,
    )

    // ── Recalibration Triggers ─────────────────────────────────────────────
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.55f))
            .border(1.dp, PhonePrimaryDim.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Recalibration Triggers",
            color = PhoneOnSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                .clickable { onVolumeChordRecalibrateToggle(!cleanCfg.volumeChordRecalibrateEnabled) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("viture_vol_chord_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = null,
                tint = if (cleanCfg.volumeChordRecalibrateEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Volume Up + Down chord",
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Press both volume keys together while PortalPad is open on your phone.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Switch(
                checked = cleanCfg.volumeChordRecalibrateEnabled,
                onCheckedChange = onVolumeChordRecalibrateToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceElevated,
                ),
                modifier = Modifier.testTag("viture_vol_chord_switch"),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                .clickable { onWearAutoRecalibrateToggle(!cleanCfg.wearAutoRecalibrateEnabled) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("viture_wear_autocal_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Sensors,
                contentDescription = null,
                tint = if (cleanCfg.wearAutoRecalibrateEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto-recalibrate when worn",
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Resets 1 second after putting supported Gen2 glasses back on.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Switch(
                checked = cleanCfg.wearAutoRecalibrateEnabled,
                onCheckedChange = onWearAutoRecalibrateToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceElevated,
                ),
                modifier = Modifier.testTag("viture_wear_autocal_switch"),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onSteadyAutoCenterToggle(!cleanCfg.steadyAutoCenterEnabled) }
                    .testTag("viture_steady_autocenter_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = null,
                    tint = if (cleanCfg.steadyAutoCenterEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-center when steady",
                        color = PhoneOnSurface,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Silently nudges center after holding still in normal view — never resets tint or layout.",
                        color = PhoneOnSurfaceDim,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Switch(
                    checked = cleanCfg.steadyAutoCenterEnabled,
                    onCheckedChange = onSteadyAutoCenterToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PhoneOnSurface,
                        checkedTrackColor = PhonePrimary,
                        uncheckedThumbColor = PhoneOnSurfaceMuted,
                        uncheckedTrackColor = PhoneSurfaceElevated,
                    ),
                    modifier = Modifier.testTag("viture_steady_autocenter_switch"),
                )
            }

            AnimatedVisibility(visible = cleanCfg.steadyAutoCenterEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BinaryTintPill(
                            label = "Yaw only",
                            selected = !cleanCfg.steadyAutoCenterIncludePitchRoll,
                            onClick = { onSteadyAutoCenterIncludePitchRollToggle(false) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("viture_steady_axis_yaw"),
                        )
                        BinaryTintPill(
                            label = "Yaw, Pitch & Roll",
                            selected = cleanCfg.steadyAutoCenterIncludePitchRoll,
                            onClick = { onSteadyAutoCenterIncludePitchRollToggle(true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("viture_steady_axis_all"),
                        )
                    }

                    Text(
                        text = if (cleanCfg.steadyAutoCenterIncludePitchRoll) {
                            "Corrects yaw drift and adapts pitch & roll up to ±${VitureElectrochromicConfig.STEADY_MAX_PITCH_ROLL_SHIFT_DEG.roundToInt()}° for this session only (saved baseline stays untouched)."
                        } else {
                            "Recommended: fixes horizontal gyro drift without shifting your vertical or tilt angles."
                        },
                        color = PhoneOnSurfaceDim,
                        style = MaterialTheme.typography.labelSmall,
                    )

                    LabeledSettingSlider(
                        label = "Hold steady time",
                        valueLabel = "${cleanCfg.steadyAutoCenterHoldSec} s",
                        value = cleanCfg.steadyAutoCenterHoldSec.toFloat(),
                        valueRange = VitureElectrochromicConfig.MIN_STEADY_AUTO_CENTER_HOLD_SEC.toFloat()..VitureElectrochromicConfig.MAX_STEADY_AUTO_CENTER_HOLD_SEC.toFloat(),
                        onValueChange = { onSteadyAutoCenterHoldSecChange(it.roundToInt()) },
                        testTag = "viture_steady_hold_slider",
                    )

                    if (state.isConnected && state.steadyAutoCenterProgress > 0f) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Stabilizing center… ${(state.steadyAutoCenterProgress * 100f).roundToInt()}%",
                                color = PhoneTeal,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            LinearProgressIndicator(
                                progress = { state.steadyAutoCenterProgress.coerceIn(0f, 1f) },
                                color = PhoneTeal,
                                trackColor = PhoneSurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                            )
                        }
                    }
                }
            }
        }
    }

    // ── Baseline posture & heading calibration ─────────────────────────────
    val canCalibrate = state.isConnected || (
        state.imuActive &&
            (state.smoothedRawElevationDeg != null || state.smoothedRawYawDeg != null || state.smoothedRawRollDeg != null)
        )
    val offsetLabel = formatSignedDeg(cleanCfg.baselinePitchOffsetDeg)
    val rollOffsetLabel = formatSignedDeg(cleanCfg.baselineRollOffsetDeg)
    val baselineParts = buildList {
        add("Pitch baseline: $offsetLabel")
        if (cleanCfg.rightTiltToggleEnabled) {
            add("Roll: $rollOffsetLabel")
        }
        if (cleanCfg.lookAwayEnabled) {
            add("Yaw center: ${state.yawCenterOffsetDeg?.let { "set" } ?: "auto on first pose"}")
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = baselineParts.joinToString(" · "),
            color = PhoneOnSurfaceMuted,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = "Every recalibration restores your normal pre-gesture view and turns dim mode back on to your last positive tint (or 100%).",
            color = PhoneOnSurfaceDim,
            style = MaterialTheme.typography.labelSmall,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onCalibrateStraightAhead,
                enabled = canCalibrate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PhonePrimary,
                    contentColor = PhoneOnSurface,
                    disabledContainerColor = PhoneSurfaceElevated,
                    disabledContentColor = PhoneOnSurfaceDim,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("viture_calibrate_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.CenterFocusStrong,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Calibrate straight", maxLines = 1)
            }

            OutlinedButton(
                onClick = onResetCalibration,
                enabled = cleanCfg.baselinePitchOffsetDeg != 0f ||
                    cleanCfg.baselineRollOffsetDeg != 0f ||
                    state.yawCenterOffsetDeg != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("viture_reset_calibration_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Reset angle calibration",
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Reset")
            }
        }
    }
}

@Composable
private fun VitureStatusBanner(
    state: VitureRuntimeState,
    onConnectClick: () -> Unit,
) {
    val dotColor by animateColorAsState(
        targetValue = when (state.connectionStatus) {
            VitureConnectionStatus.CONNECTED -> PhoneSuccess
            VitureConnectionStatus.REQUESTING_PERMISSION,
            VitureConnectionStatus.CONNECTING,
            VitureConnectionStatus.UNSUPPORTED_FILM,
            -> PhoneWarning
            VitureConnectionStatus.ERROR -> PhonePrimaryBright
            VitureConnectionStatus.DISCONNECTED -> PhoneOnSurfaceDim
        },
        label = "vitureStatusDot",
    )

    val title = when (state.connectionStatus) {
        VitureConnectionStatus.CONNECTED -> state.marketName ?: "VITURE Glasses Connected"
        VitureConnectionStatus.UNSUPPORTED_FILM -> "${state.marketName ?: "VITURE Glasses"} · No Tint Film"
        VitureConnectionStatus.CONNECTING -> "Connecting to ${state.marketName ?: "VITURE"}…"
        VitureConnectionStatus.REQUESTING_PERMISSION -> "Waiting for USB permission…"
        VitureConnectionStatus.ERROR -> "Connection issue"
        VitureConnectionStatus.DISCONNECTED -> state.marketName?.let { "$it detected" } ?: "No VITURE glasses connected"
    }

    val subtitle = state.statusMessage ?: when (state.connectionStatus) {
        VitureConnectionStatus.CONNECTED -> {
            val modeText = if (state.isBinaryFilm) "2-step (Clear / Tinted)" else "${state.maxFilmLevel + 1}-level dimming"
            val imuText = if (state.imuActive) " · IMU active" else ""
            "$modeText$imuText"
        }
        VitureConnectionStatus.DISCONNECTED -> "Plug in supported VITURE glasses over USB to enable tint control."
        else -> null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.72f))
            .border(
                width = 1.dp,
                color = if (state.connectionStatus == VitureConnectionStatus.CONNECTED) {
                    PhoneSuccess.copy(alpha = 0.45f)
                } else {
                    PhonePrimaryDim.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("viture_status_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = PhoneOnSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (state.connectionStatus == VitureConnectionStatus.DISCONNECTED ||
            state.connectionStatus == VitureConnectionStatus.ERROR
        ) {
            OutlinedButton(
                onClick = onConnectClick,
                enabled = state.sdkAvailable,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("viture_connect_button"),
            ) {
                Text(
                    text = if (state.connectionStatus == VitureConnectionStatus.ERROR) "Retry" else "Connect",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun VitureTintControlBlock(
    state: VitureRuntimeState,
    onTintChange: (Float) -> Unit,
) {
    val enabled = state.supportsElectrochromic
    val maxLevel = state.maxFilmLevel.coerceAtLeast(1)
    val currentPct = (state.filmVoltage.coerceIn(0f, 1f) * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.6f))
            .border(1.dp, PhonePrimaryDim.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Lens Tint",
                color = PhoneOnSurface,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (!enabled) {
                    "Connect glasses"
                } else if (state.isBinaryFilm) {
                    if (state.filmVoltage > 0.5f) "Tinted (100%)" else "Clear (0%)"
                } else {
                    "Level ${state.currentFilmStep}/$maxLevel · $currentPct%"
                },
                color = if (enabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("viture_tint_readout"),
            )
        }

        if (enabled && state.isBinaryFilm) {
            val isTinted = state.filmVoltage > 0.5f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BinaryTintPill(
                    label = "Clear",
                    selected = !isTinted,
                    onClick = { onTintChange(0f) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("viture_tint_clear_button"),
                )
                BinaryTintPill(
                    label = "Tinted",
                    selected = isTinted,
                    onClick = { onTintChange(1f) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("viture_tint_on_button"),
                )
            }
        } else {
            Slider(
                value = if (enabled) state.filmVoltage.coerceIn(0f, 1f) else 0f,
                onValueChange = { onTintChange(it) },
                enabled = enabled,
                valueRange = 0f..1f,
                steps = if (enabled && maxLevel > 1) (maxLevel - 1) else 0,
                colors = vitureSliderColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Electrochromic lens tint slider" }
                    .testTag("viture_tint_slider"),
            )
        }
    }
}

@Composable
private fun BinaryTintPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) PhonePrimary.copy(alpha = 0.22f) else PhoneSurfaceVariant)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) PhonePrimary else PhonePrimaryDim.copy(alpha = 0.4f),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) PhoneOnSurface else PhoneOnSurfaceMuted,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun ViturePitchHorizonCard(
    config: VitureElectrochromicConfig,
    state: VitureRuntimeState,
) {
    val phaseLabel = when (state.lookDownPhase) {
        LookDownPhase.NORMAL_VIEWING -> "Straight Ahead"
        LookDownPhase.PAUSED_TINT_OFF -> "Paused — Tint Off"
        LookDownPhase.PENDING_CLEAR -> "Holding Clear…"
        LookDownPhase.CLEARED_LOOKING_DOWN -> {
            if (state.clearTrigger == ClearTrigger.BOTH) "Cleared — Down & Away" else "Cleared — Looking Down"
        }
        LookDownPhase.CLEARED_LOOKING_AWAY -> when (state.lookAwayDirection) {
            LookAwayDirection.LEFT -> "Cleared — Looking Left"
            LookAwayDirection.RIGHT -> "Cleared — Looking Right"
            LookAwayDirection.NONE -> "Cleared — Looking Away"
        }
        LookDownPhase.PENDING_RESTORE -> "Holding Restore…"
        LookDownPhase.PENDING_LOOK_UP -> "Holding Look-Up…"
        LookDownPhase.AWAITING_SECOND_LOOK_UP -> "Look up again…"
        LookDownPhase.PARKED_LOOK_UP -> "Parked — Look Up"
        LookDownPhase.PENDING_RIGHT_TILT -> "Holding Right-Tilt…"
        LookDownPhase.AWAITING_SECOND_RIGHT_TILT -> "Tilt right again…"
        LookDownPhase.PARKED_RIGHT_TILT -> "Parked — Right Tilt"
        LookDownPhase.IDLE -> if (config.autoClearEnabled || config.lookAwayEnabled || config.lookUpToggleEnabled || config.rightTiltToggleEnabled) {
            "Waiting for IMU"
        } else {
            "Auto-clear paused"
        }
    }
    val phaseColor = when (state.lookDownPhase) {
        LookDownPhase.NORMAL_VIEWING -> PhoneSuccess
        LookDownPhase.PAUSED_TINT_OFF,
        LookDownPhase.PENDING_CLEAR,
        LookDownPhase.PENDING_RESTORE,
        LookDownPhase.PENDING_LOOK_UP,
        LookDownPhase.AWAITING_SECOND_LOOK_UP,
        LookDownPhase.PENDING_RIGHT_TILT,
        LookDownPhase.AWAITING_SECOND_RIGHT_TILT,
        -> PhoneWarning
        LookDownPhase.CLEARED_LOOKING_DOWN,
        LookDownPhase.CLEARED_LOOKING_AWAY,
        LookDownPhase.PARKED_LOOK_UP,
        LookDownPhase.PARKED_RIGHT_TILT,
        -> PhoneTeal
        LookDownPhase.IDLE -> PhoneOnSurfaceDim
    }

    val relDeg = state.relativeElevationDeg
    val minAxis = -60f
    val maxAxis = if (config.lookUpToggleEnabled) 45f else 20f
    val span = maxAxis - minAxis

    val targetMarkerFraction = if (relDeg != null) {
        ((relDeg - minAxis) / span).coerceIn(0f, 1f)
    } else {
        ((0f - minAxis) / span).coerceIn(0f, 1f)
    }
    val animatedMarker by animateFloatAsState(
        targetValue = targetMarkerFraction,
        animationSpec = spring(stiffness = 220f),
        label = "viturePitchMarker",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.55f))
            .border(1.dp, PhonePrimaryDim.copy(alpha = 0.38f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = phaseLabel,
                color = phaseColor,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("viture_phase_badge"),
            )
            Text(
                text = relDeg?.let { formatSignedDeg(it) } ?: "—",
                color = PhoneOnSurface,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("viture_live_pitch_text"),
            )
        }

        val gaugeTrackColor = PhoneSurfaceElevated
        val gaugeClearColor = PhoneTeal
        val gaugeBandColor = PhoneWarning
        val gaugeNormalColor = PhoneSuccess
        val gaugeLookUpColor = PhonePrimaryBright
        val gaugeInactiveDot = PhoneOnSurfaceDim
        val gaugeInactiveInner = PhoneSurfaceVariant
        val gaugeActiveOuter = PhoneOnSurface
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics { contentDescription = "Live head pitch angle gauge" },
        ) {
            val w = size.width
            val h = size.height
            val trackH = 10.dp.toPx()
            val trackTop = (h - trackH) / 2f
            val r = CornerRadius(trackH / 2f, trackH / 2f)

            val downFrac = ((config.lookDownAngleDeg - minAxis) / span).coerceIn(0f, 1f)
            val upFrac = ((config.lookUpAngleDeg - minAxis) / span).coerceIn(0f, 1f)
            val lookUpTriggerFrac = ((config.lookUpAngleTriggerDeg - minAxis) / span).coerceIn(0f, 1f)

            drawRoundRect(
                color = gaugeTrackColor,
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = r,
            )
            drawRoundRect(
                color = gaugeClearColor.copy(alpha = 0.55f),
                topLeft = Offset(0f, trackTop),
                size = Size(w * downFrac, trackH),
                cornerRadius = r,
            )
            drawRect(
                color = gaugeBandColor.copy(alpha = 0.40f),
                topLeft = Offset(w * downFrac, trackTop),
                size = Size((w * (upFrac - downFrac)).coerceAtLeast(2f), trackH),
            )
            drawRoundRect(
                color = gaugeNormalColor.copy(alpha = 0.35f),
                topLeft = Offset(w * upFrac, trackTop),
                size = Size(w * (1f - upFrac), trackH),
                cornerRadius = r,
            )
            if (config.lookUpToggleEnabled) {
                drawRoundRect(
                    color = gaugeLookUpColor.copy(alpha = 0.45f),
                    topLeft = Offset(w * lookUpTriggerFrac, trackTop),
                    size = Size(w * (1f - lookUpTriggerFrac), trackH),
                    cornerRadius = r,
                )
            }
            drawLine(
                color = gaugeClearColor,
                start = Offset(w * downFrac, 1.dp.toPx()),
                end = Offset(w * downFrac, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = gaugeNormalColor,
                start = Offset(w * upFrac, 1.dp.toPx()),
                end = Offset(w * upFrac, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            if (config.lookUpToggleEnabled) {
                drawLine(
                    color = gaugeLookUpColor,
                    start = Offset(w * lookUpTriggerFrac, 1.dp.toPx()),
                    end = Offset(w * lookUpTriggerFrac, h - 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            val markerX = (w * animatedMarker).coerceIn(4.dp.toPx(), w - 4.dp.toPx())
            drawCircle(
                color = if (relDeg != null) gaugeActiveOuter else gaugeInactiveDot,
                radius = 7.dp.toPx(),
                center = Offset(markerX, h / 2f),
            )
            drawCircle(
                color = if (relDeg != null) phaseColor else gaugeInactiveInner,
                radius = 3.5.dp.toPx(),
                center = Offset(markerX, h / 2f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Down (-60°)",
                color = PhoneTeal,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = if (config.lookUpToggleEnabled) {
                    "Clear ≤ ${config.lookDownAngleDeg.roundToInt()}° · Up ≥ +${config.lookUpAngleTriggerDeg.roundToInt()}°"
                } else {
                    "Clear ≤ ${config.lookDownAngleDeg.roundToInt()}° · Restore ≥ ${config.lookUpAngleDeg.roundToInt()}°"
                },
                color = PhoneOnSurfaceDim,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = if (config.lookUpToggleEnabled) "+45°" else "+20°",
                color = if (config.lookUpToggleEnabled) PhonePrimaryBright else PhoneSuccess,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        if (state.lookDownPhase == LookDownPhase.PENDING_CLEAR ||
            state.lookDownPhase == LookDownPhase.PENDING_RESTORE ||
            state.lookDownPhase == LookDownPhase.PENDING_LOOK_UP ||
            state.lookDownPhase == LookDownPhase.AWAITING_SECOND_LOOK_UP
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

@Composable
private fun VitureLookUpSectionBlock(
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
    val isLookUpParkedHere = state.lookUpParked && state.parkSource != ParkSource.RIGHT_TILT
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.55f))
            .border(
                width = 1.dp,
                color = when {
                    isLookUpParkedHere -> PhoneTeal.copy(alpha = 0.65f)
                    config.lookUpToggleEnabled -> PhonePrimary.copy(alpha = 0.55f)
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
                .clickable { onToggle(!config.lookUpToggleEnabled) }
                .testTag("viture_look_up_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ArrowUpward,
                contentDescription = null,
                tint = when {
                    isLookUpParkedHere -> PhoneTeal
                    config.lookUpToggleEnabled -> PhonePrimaryBright
                    else -> PhoneOnSurfaceDim
                },
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Look-Up Pause & Dock",
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Pause media, clear lens tint, and dock the screen using head tilt or a 4-finger tap.",
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = config.lookUpToggleEnabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceVariant,
                ),
                modifier = Modifier.testTag("viture_look_up_switch"),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                .clickable { onFourFingerTapToggle(!config.lookUpFourFingerTapEnabled) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("viture_look_up_four_finger_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.TouchApp,
                contentDescription = null,
                tint = if (config.lookUpFourFingerTapEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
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
                    text = "Dock in normal view, or exit any active gesture mode with dim mode & recalibration.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Switch(
                checked = config.lookUpFourFingerTapEnabled,
                onCheckedChange = onFourFingerTapToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceElevated,
                ),
                modifier = Modifier.testTag("viture_look_up_four_finger_switch"),
            )
        }

        AnimatedVisibility(visible = config.lookUpToggleEnabled || config.lookUpFourFingerTapEnabled || isLookUpParkedHere) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isLookUpParkedHere) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PhoneTeal.copy(alpha = 0.14f))
                            .border(1.dp, PhoneTeal.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("viture_look_up_parked_banner"),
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
                            text = "Parked in ${lookUpCornerLabel(config.lookUpSideCorner)} at ${config.lookUpSideSizePct}% — look up again to resume.",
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
                                .testTag("viture_look_up_resume_button"),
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

                // Side Mode target position selector (2 rows x 3 chips for 48dp+ touch targets)
                Text(
                    text = "Docked position",
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                SideModeCornerGrid(
                    selectedCorner = config.lookUpSideCorner,
                    testTagPrefix = "viture_look_up_corner",
                    onCornerChange = onCornerChange,
                )

                LabeledSettingSlider(
                    label = "Docked screen size",
                    valueLabel = "${config.lookUpSideSizePct}%",
                    value = config.lookUpSideSizePct.toFloat(),
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_SIDE_SIZE_PCT.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_SIDE_SIZE_PCT.toFloat(),
                    onValueChange = { onSizeChange(it.roundToInt()) },
                    testTag = "viture_look_up_size_slider",
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                        .clickable { onMuteToggle(!config.lookUpMuteEnabled) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("viture_look_up_mute_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = null,
                        tint = if (config.lookUpMuteEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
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
                        checked = config.lookUpMuteEnabled,
                        onCheckedChange = onMuteToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PhoneOnSurface,
                            checkedTrackColor = PhonePrimary,
                            uncheckedThumbColor = PhoneOnSurfaceMuted,
                            uncheckedTrackColor = PhoneSurfaceElevated,
                        ),
                        modifier = Modifier.testTag("viture_look_up_mute_switch"),
                    )
                }

                AnimatedVisibility(visible = config.lookUpToggleEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(PhoneSurfaceVariant.copy(alpha = 0.65f))
                                .clickable { onDoubleTapToggle(!config.lookUpDoubleTapEnabled) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("viture_look_up_double_tap_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = null,
                                tint = if (config.lookUpDoubleTapEnabled) PhonePrimaryBright else PhoneOnSurfaceDim,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Require two quick look-ups",
                                    color = PhoneOnSurface,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Prevents chair reclining from triggering Look-Up. One look-up or a 4-finger tap exits.",
                                    color = PhoneOnSurfaceDim,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            Switch(
                                checked = config.lookUpDoubleTapEnabled,
                                onCheckedChange = onDoubleTapToggle,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = PhoneOnSurface,
                                    checkedTrackColor = PhonePrimary,
                                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                                    uncheckedTrackColor = PhoneSurfaceElevated,
                                ),
                                modifier = Modifier.testTag("viture_look_up_double_tap_switch"),
                            )
                        }

                        LabeledSettingSlider(
                            label = "Look-up trigger angle",
                            valueLabel = "+${config.lookUpAngleTriggerDeg.roundToInt()}°",
                            value = config.lookUpAngleTriggerDeg,
                            valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_TRIGGER_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_UP_TRIGGER_ANGLE_DEG,
                            onValueChange = onTriggerAngleChange,
                            testTag = "viture_look_up_trigger_angle_slider",
                        )

                        LabeledSettingSlider(
                            label = "Re-arm angle",
                            valueLabel = "+${config.lookUpRearmAngleDeg.roundToInt()}°",
                            value = config.lookUpRearmAngleDeg,
                            valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_REARM_ANGLE_DEG..VitureElectrochromicConfig.MAX_LOOK_UP_REARM_ANGLE_DEG,
                            onValueChange = onRearmAngleChange,
                            testTag = "viture_look_up_rearm_angle_slider",
                        )

                        LabeledSettingSlider(
                            label = "Look-up hold delay",
                            valueLabel = "${config.lookUpTriggerDwellMs} ms",
                            value = config.lookUpTriggerDwellMs.toFloat(),
                            valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_TRIGGER_DWELL_MS.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_TRIGGER_DWELL_MS.toFloat(),
                            onValueChange = { onTriggerDwellChange((it / 50f).roundToInt() * 50) },
                            testTag = "viture_look_up_trigger_dwell_slider",
                        )
                    }
                }

                Text(
                    text = "Only resumes media that Look-Up paused, and restores Theater Mode if it was active. Manually turning lens tint off pauses head-tilt Look-Up.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SideModeDockControlsBlock(
    title: String,
    subtitle: String,
    enabled: Boolean,
    corner: SideCorner,
    sizePct: Int,
    testTagPrefix: String,
    onToggle: (Boolean) -> Unit,
    onCornerChange: (SideCorner) -> Unit,
    onSizeChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PhoneSurfaceVariant.copy(alpha = 0.55f))
            .border(
                width = 1.dp,
                color = if (enabled) PhonePrimary.copy(alpha = 0.45f) else PhonePrimaryDim.copy(alpha = 0.25f),
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onToggle(!enabled) }
                .testTag("${testTagPrefix}_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceElevated,
                ),
                modifier = Modifier.testTag("${testTagPrefix}_switch"),
            )
        }

        AnimatedVisibility(visible = enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Docked position",
                    color = PhoneOnSurfaceMuted,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                SideModeCornerGrid(
                    selectedCorner = corner,
                    testTagPrefix = "${testTagPrefix}_corner",
                    onCornerChange = onCornerChange,
                )
                LabeledSettingSlider(
                    label = "Docked screen size",
                    valueLabel = "$sizePct%",
                    value = sizePct.toFloat(),
                    valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_SIDE_SIZE_PCT.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_SIDE_SIZE_PCT.toFloat(),
                    onValueChange = { onSizeChange(it.roundToInt()) },
                    testTag = "${testTagPrefix}_size_slider",
                )
            }
        }
    }
}

@Composable
private fun LookAwaySideModeDockBlock(
    enabled: Boolean,
    sharedCorner: SideCorner,
    sharedSizePct: Int,
    separateLeftRight: Boolean,
    leftCorner: SideCorner,
    leftSizePct: Int,
    rightCorner: SideCorner,
    rightSizePct: Int,
    onToggle: (Boolean) -> Unit,
    onSharedCornerChange: (SideCorner) -> Unit,
    onSharedSizeChange: (Int) -> Unit,
    onSeparateLeftRightToggle: (Boolean) -> Unit,
    onLeftCornerChange: (SideCorner) -> Unit,
    onLeftSizeChange: (Int) -> Unit,
    onRightCornerChange: (SideCorner) -> Unit,
    onRightSizeChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PhoneSurfaceVariant.copy(alpha = 0.55f))
            .border(
                width = 1.dp,
                color = if (enabled) PhonePrimary.copy(alpha = 0.45f) else PhonePrimaryDim.copy(alpha = 0.25f),
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onToggle(!enabled) }
                .testTag("viture_look_away_side_mode_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Dock screen in Side Mode",
                    color = PhoneOnSurface,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Shrinks and parks the screen while looking away, then restores your previous layout and Theater Mode.",
                    color = PhoneOnSurfaceDim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PhoneOnSurface,
                    checkedTrackColor = PhonePrimary,
                    uncheckedThumbColor = PhoneOnSurfaceMuted,
                    uncheckedTrackColor = PhoneSurfaceElevated,
                ),
                modifier = Modifier.testTag("viture_look_away_side_mode_switch"),
            )
        }

        AnimatedVisibility(visible = enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PhoneSurfaceElevated.copy(alpha = 0.55f))
                        .clickable { onSeparateLeftRightToggle(!separateLeftRight) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("viture_look_away_side_mode_split_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Separate left & right settings",
                            color = PhoneOnSurface,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Pick a different Side Mode corner and size when looking left vs right.",
                            color = PhoneOnSurfaceDim,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Switch(
                        checked = separateLeftRight,
                        onCheckedChange = onSeparateLeftRightToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PhoneOnSurface,
                            checkedTrackColor = PhonePrimary,
                            uncheckedThumbColor = PhoneOnSurfaceMuted,
                            uncheckedTrackColor = PhoneSurfaceVariant,
                        ),
                        modifier = Modifier.testTag("viture_look_away_side_mode_split_switch"),
                    )
                }

                if (!separateLeftRight) {
                    Text(
                        text = "Docked position",
                        color = PhoneOnSurfaceMuted,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    SideModeCornerGrid(
                        selectedCorner = sharedCorner,
                        testTagPrefix = "viture_look_away_side_mode_corner",
                        onCornerChange = onSharedCornerChange,
                    )
                    LabeledSettingSlider(
                        label = "Docked screen size",
                        valueLabel = "$sharedSizePct%",
                        value = sharedSizePct.toFloat(),
                        valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_SIDE_SIZE_PCT.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_SIDE_SIZE_PCT.toFloat(),
                        onValueChange = { onSharedSizeChange(it.roundToInt()) },
                        testTag = "viture_look_away_side_mode_size_slider",
                    )
                } else {
                    LookAwayDirectionDockSubCard(
                        title = "Looking left",
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        corner = leftCorner,
                        sizePct = leftSizePct,
                        testTagPrefix = "viture_look_away_left_side_mode",
                        onCornerChange = onLeftCornerChange,
                        onSizeChange = onLeftSizeChange,
                    )
                    LookAwayDirectionDockSubCard(
                        title = "Looking right",
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        corner = rightCorner,
                        sizePct = rightSizePct,
                        testTagPrefix = "viture_look_away_right_side_mode",
                        onCornerChange = onRightCornerChange,
                        onSizeChange = onRightSizeChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun LookAwayDirectionDockSubCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    corner: SideCorner,
    sizePct: Int,
    testTagPrefix: String,
    onCornerChange: (SideCorner) -> Unit,
    onSizeChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(PhoneSurfaceElevated.copy(alpha = 0.5f))
            .border(1.dp, PhonePrimaryDim.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PhonePrimaryBright,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                color = PhoneOnSurface,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${lookUpCornerLabel(corner)} · $sizePct%",
                color = PhonePrimaryBright,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
        }
        SideModeCornerGrid(
            selectedCorner = corner,
            testTagPrefix = "${testTagPrefix}_corner",
            onCornerChange = onCornerChange,
        )
        LabeledSettingSlider(
            label = "Docked screen size",
            valueLabel = "$sizePct%",
            value = sizePct.toFloat(),
            valueRange = VitureElectrochromicConfig.MIN_LOOK_UP_SIDE_SIZE_PCT.toFloat()..VitureElectrochromicConfig.MAX_LOOK_UP_SIDE_SIZE_PCT.toFloat(),
            onValueChange = { onSizeChange(it.roundToInt()) },
            testTag = "${testTagPrefix}_size_slider",
        )
    }
}

@Composable
internal fun SideModeCornerGrid(
    selectedCorner: SideCorner,
    testTagPrefix: String,
    onCornerChange: (SideCorner) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(SideCorner.TL, SideCorner.TC, SideCorner.TR).forEach { corner ->
                LookUpCornerChip(
                    corner = corner,
                    selected = selectedCorner == corner,
                    onClick = { onCornerChange(corner) },
                    testTag = "${testTagPrefix}_${corner.name.lowercase()}",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(SideCorner.CENTER, SideCorner.BL, SideCorner.BR).forEach { corner ->
                LookUpCornerChip(
                    corner = corner,
                    selected = selectedCorner == corner,
                    onClick = { onCornerChange(corner) },
                    testTag = "${testTagPrefix}_${corner.name.lowercase()}",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun LookUpCornerChip(
    corner: SideCorner,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val label = lookUpCornerLabel(corner)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) PhonePrimary.copy(alpha = 0.24f) else PhoneSurfaceVariant)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) PhonePrimary else PhonePrimaryDim.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) PhoneOnSurface else PhoneOnSurfaceMuted,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

internal fun lookUpCornerLabel(corner: SideCorner): String = when (corner) {
    SideCorner.TL -> "TL"
    SideCorner.TC -> "TC"
    SideCorner.TR -> "TR"
    SideCorner.CENTER -> "C"
    SideCorner.BL -> "BL"
    SideCorner.BR -> "BR"
}

@Composable
private fun VitureYawHeadingGauge(
    config: VitureElectrochromicConfig,
    state: VitureRuntimeState,
) {
    val relYaw = state.relativeYawDeg
    val minAxis = -90f
    val maxAxis = 90f
    val span = maxAxis - minAxis

    val targetFraction = if (relYaw != null) {
        ((relYaw - minAxis) / span).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    val animatedYaw by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(stiffness = 220f),
        label = "vitureYawMarker",
    )

    val gaugeClearColor = PhoneTeal
    val gaugeBandColor = PhoneWarning
    val gaugeCenterColor = PhoneSuccess
    val gaugeInactiveDot = PhoneOnSurfaceDim
    val gaugeInactiveInner = PhoneSurfaceVariant
    val gaugeActiveOuter = PhoneOnSurface

    val dotColor = when {
        relYaw == null -> gaugeInactiveDot
        state.lookDownPhase == LookDownPhase.PAUSED_TINT_OFF -> PhoneWarning
        kotlin.math.abs(relYaw) >= config.lookAwayAngleDeg -> PhoneTeal
        kotlin.math.abs(relYaw) <= config.lookAwayRestoreAngleDeg -> PhoneSuccess
        else -> PhoneWarning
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
                text = "Live Yaw Heading",
                color = PhoneOnSurfaceMuted,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = relYaw?.let {
                    when {
                        it.roundToInt() < 0 -> "Left ${kotlin.math.abs(it.roundToInt())}°"
                        it.roundToInt() > 0 -> "Right ${it.roundToInt()}°"
                        else -> "Center 0°"
                    }
                } ?: "—",
                color = PhoneOnSurface,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("viture_live_yaw_text"),
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics { contentDescription = "Live head yaw heading gauge" },
        ) {
            val w = size.width
            val h = size.height
            val trackH = 10.dp.toPx()
            val trackTop = (h - trackH) / 2f
            val r = CornerRadius(trackH / 2f, trackH / 2f)

            val leftClearEnd = ((-config.lookAwayAngleDeg - minAxis) / span).coerceIn(0f, 1f)
            val leftCenterStart = ((-config.lookAwayRestoreAngleDeg - minAxis) / span).coerceIn(0f, 1f)
            val rightCenterEnd = ((config.lookAwayRestoreAngleDeg - minAxis) / span).coerceIn(0f, 1f)
            val rightClearStart = ((config.lookAwayAngleDeg - minAxis) / span).coerceIn(0f, 1f)

            // Full base clear background (left & right clear zones)
            drawRoundRect(
                color = gaugeClearColor.copy(alpha = 0.55f),
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = r,
            )
            // Left hysteresis band
            drawRect(
                color = gaugeBandColor.copy(alpha = 0.45f),
                topLeft = Offset(w * leftClearEnd, trackTop),
                size = Size((w * (leftCenterStart - leftClearEnd)).coerceAtLeast(2f), trackH),
            )
            // Center safe zone
            drawRect(
                color = gaugeCenterColor.copy(alpha = 0.42f),
                topLeft = Offset(w * leftCenterStart, trackTop),
                size = Size((w * (rightCenterEnd - leftCenterStart)).coerceAtLeast(2f), trackH),
            )
            // Right hysteresis band
            drawRect(
                color = gaugeBandColor.copy(alpha = 0.45f),
                topLeft = Offset(w * rightCenterEnd, trackTop),
                size = Size((w * (rightClearStart - rightCenterEnd)).coerceAtLeast(2f), trackH),
            )

            // Turn threshold divider ticks
            drawLine(
                color = gaugeClearColor,
                start = Offset(w * leftClearEnd, 1.dp.toPx()),
                end = Offset(w * leftClearEnd, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = gaugeClearColor,
                start = Offset(w * rightClearStart, 1.dp.toPx()),
                end = Offset(w * rightClearStart, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // Center 0° tick
            drawLine(
                color = gaugeCenterColor,
                start = Offset(w * 0.5f, 3.dp.toPx()),
                end = Offset(w * 0.5f, h - 3.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )

            // Live yaw needle
            val markerX = (w * animatedYaw).coerceIn(4.dp.toPx(), w - 4.dp.toPx())
            drawCircle(
                color = if (relYaw != null) gaugeActiveOuter else gaugeInactiveDot,
                radius = 7.dp.toPx(),
                center = Offset(markerX, h / 2f),
            )
            drawCircle(
                color = if (relYaw != null) dotColor else gaugeInactiveInner,
                radius = 3.5.dp.toPx(),
                center = Offset(markerX, h / 2f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Left (-90°)",
                color = PhoneTeal,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = "Center ±${config.lookAwayRestoreAngleDeg.roundToInt()}° · Clear ±${config.lookAwayAngleDeg.roundToInt()}°",
                color = PhoneOnSurfaceDim,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = "Right (+90°)",
                color = PhoneTeal,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
internal fun LabeledSettingSlider(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = PhoneOnSurfaceMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = valueLabel,
                color = PhoneOnSurface,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = vitureSliderColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
        )
    }
}

@Composable
private fun vitureSliderColors() = SliderDefaults.colors(
    thumbColor = PhonePrimaryBright,
    activeTrackColor = PhonePrimary,
    inactiveTrackColor = PhoneSurfaceElevated,
)

internal fun formatSignedDeg(value: Float): String {
    val rounded = value.roundToInt()
    return if (rounded > 0) "+${rounded}°" else "${rounded}°"
}
