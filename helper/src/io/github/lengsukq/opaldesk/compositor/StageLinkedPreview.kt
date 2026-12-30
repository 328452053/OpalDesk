package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.compositionLocalOf
import io.github.lengsukq.opaldesk.protocol.WindowRect

/** Rail-local target of a live Stage card. Angles use the same convention as StagePerspective. */
internal data class StageRailWindowPose(
    val bounds: Rect,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
)

internal val LocalStageRailWindowPose = compositionLocalOf<StageRailWindowPose?> { null }

internal fun stageWindowPreviewModifier(
    frame: WindowRect, linked: WindowRect?, rail: StageRailWindowPose?, stage: Boolean,
): Modifier = when {
    !stage -> Modifier
    linked != null -> Modifier.stageLinkedPreview(frame, linked)
    rail != null -> Modifier.stageRailWindowPreview(frame, rail)
    else -> Modifier
}

/** A real parked window drawn into the rail card's preview slot instead of a sampled bitmap. */
internal fun Modifier.stageRailWindowPreview(frame: WindowRect, pose: StageRailWindowPose): Modifier {
    if (pose.bounds.width <= 0f || pose.bounds.height <= 0f || frame.width <= 0 || frame.height <= 0) return this
    return graphicsLayer {
        transformOrigin = TransformOrigin(.5f, .5f)
        scaleX = pose.bounds.width / frame.width
        scaleY = pose.bounds.height / frame.height
        translationX = pose.bounds.center.x - (frame.left + frame.width * .5f)
        translationY = pose.bounds.center.y - (frame.top + frame.height * .5f)
        rotationX = pose.rotationX
        rotationY = pose.rotationY
        cameraDistance = when {
            pose.rotationX != 0f -> StagePerspective.cameraDistance(
                pose.bounds.height, pose.rotationX, StagePerspective.HORIZONTAL_PITCH_DEGREES,
                StagePerspective.HORIZONTAL_EDGE_RATIO,
            )
            pose.rotationY != 0f -> StagePerspective.cameraDistance(
                pose.bounds.width, pose.rotationY, StagePerspective.SIDE_YAW_DEGREES,
                StagePerspective.SIDE_EDGE_RATIO,
            )
            else -> pose.bounds.width * 6f
        }
    }
}

/** The chrome tracks both target edges, but the mounted content must remain isotropic.
 * Compensate only the inner content layer, letting the surrounding background fill any bars. */
internal fun stageLinkedContentFit(sourceW: Float, sourceH: Float, targetW: Float, targetH: Float): Pair<Float, Float> {
    if (sourceW <= 0f || sourceH <= 0f || targetW <= 0f || targetH <= 0f ||
        !sourceW.isFinite() || !sourceH.isFinite() || !targetW.isFinite() || !targetH.isFinite()) return 1f to 1f
    val sx = targetW / sourceW
    val sy = targetH / sourceH
    val uniform = minOf(sx, sy)
    return uniform / sx to uniform / sy
}

internal fun Modifier.stagePreviewContentFit(frame: WindowRect, linked: WindowRect?, rail: StageRailWindowPose?, stage: Boolean): Modifier {
    if (!stage || linked == null && rail == null) return this
    val targetW = linked?.width?.toFloat() ?: rail?.bounds?.width ?: return this
    val targetH = linked?.height?.toFloat() ?: rail?.bounds?.height ?: return this
    val (sx, sy) = stageLinkedContentFit(frame.width.toFloat(), frame.height.toFloat(), targetW, targetH)
    return graphicsLayer {
        transformOrigin = TransformOrigin(.5f, .5f)
        scaleX = sx
        scaleY = sy
    }
}

/**
 * During a divider drag the real window's draw matrix follows the preview frame. No layout,
 * daemon size, input owner, or TextureView is replaced until the single release commit.
 */
internal fun Modifier.stageLinkedPreview(frame: WindowRect, preview: WindowRect?): Modifier {
    if (preview == null || preview == frame || frame.width <= 0 || frame.height <= 0) return this
    return graphicsLayer {
        transformOrigin = TransformOrigin(.5f, .5f)
        scaleX = preview.width.coerceAtLeast(1).toFloat() / frame.width
        scaleY = preview.height.coerceAtLeast(1).toFloat() / frame.height
        translationX = (preview.left + preview.width * .5f) - (frame.left + frame.width * .5f)
        translationY = (preview.top + preview.height * .5f) - (frame.top + frame.height * .5f)
    }
}
