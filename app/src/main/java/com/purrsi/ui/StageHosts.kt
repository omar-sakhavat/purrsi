package com.purrsi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.live.LiveState
import com.purrsi.physics.SoftBodySnapshot
import com.purrsi.ui.skin.skinSurface

/** v13.3: isolated recomposition scope — only this tiny host restarts when amplitude / physics change. */
@Composable
internal fun StageSpriteHost(
    pose: PurrsiPose,
    liveState: LiveState,
    amplitudeState: androidx.compose.runtime.FloatState,
    softBodyState: androidx.compose.runtime.State<SoftBodySnapshot>,
    accessory: PurrsiAccessory,
    beatSyncActive: Boolean
) {
    RealPurrsiSprite(
        freezeWhenCalm = true,
        pose = pose,
        liveState = liveState,
        amplitude = if (liveState == LiveState.SPEAKING || liveState == LiveState.LISTENING) amplitudeState.floatValue else 0f,
        isLoadingChat = false,
        sizeDp = 142.dp,
        softBody = softBodyState.value,
        showPointerStick = pose == PurrsiPose.POINTER,
        accessory = accessory,
        beatSyncActive = beatSyncActive
    )
}

@Composable
internal fun StageVisualizerHost(
    liveState: LiveState,
    amplitudeState: androidx.compose.runtime.FloatState,
    matrixSize: androidx.compose.ui.unit.Dp = 144.dp
) {
    PurrsiDotMatrixVisualizer(
        liveState = liveState,
        amplitude = amplitudeState.floatValue,
        matrixSize = matrixSize
    )
}

internal fun Modifier.skinSurfaceCompat(skin: com.purrsi.ui.skin.DexSkin): Modifier =
    this.skinSurface(skin, com.purrsi.ui.skin.SkinRole.CHIP)
