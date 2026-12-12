package com.localvault.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Shapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal val vaultShapes = Shapes(
    extraSmall = ContinuousCorners(12.dp),
    small = ContinuousCorners(15.dp),
    medium = ContinuousCorners(21.dp),
    large = ContinuousCorners(24.dp),
    extraLarge = ContinuousCorners(28.dp),
)

internal class ContinuousCorners private constructor(
    topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {
    constructor(radius: Dp, topOnly: Boolean = false) : this(
        CornerSize(radius), CornerSize(radius),
        CornerSize(if (topOnly) 0.dp else radius), CornerSize(if (topOnly) 0.dp else radius),
    )

    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) =
        ContinuousCorners(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(
        size: Size, topStart: Float, topEnd: Float, bottomEnd: Float, bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val w = size.width
        val h = size.height
        val ltr = layoutDirection == LayoutDirection.Ltr
        fun extent(radius: Float) = (radius * 1.36f).coerceAtMost(size.minDimension / 2f)
        val tl = extent(if (ltr) topStart else topEnd)
        val tr = extent(if (ltr) topEnd else topStart)
        val br = extent(if (ltr) bottomEnd else bottomStart)
        val bl = extent(if (ltr) bottomStart else bottomEnd)
        return Outline.Generic(Path().apply {
            moveTo(tl, 0f)
            lineTo(w - tr, 0f)
            corner(w, 0f, tr, 0f, 0f, tr)
            lineTo(w, h - br)
            corner(w, h, 0f, br, -br, 0f)
            lineTo(bl, h)
            corner(0f, h, -bl, 0f, 0f, -bl)
            lineTo(0f, tl)
            corner(0f, 0f, 0f, -tl, tl, 0f)
            close()
        })
    }
}

// The first two controls lie on the incoming edge, so curvature starts at zero.
// The reflected half has the same tangent and curvature at the diagonal join.
private fun Path.corner(x: Float, y: Float, inX: Float, inY: Float, outX: Float, outY: Float) {
    if (inX == 0f && inY == 0f) return
    cubicTo(
        x - .65f * inX, y - .65f * inY,
        x - .46f * inX, y - .46f * inY,
        x + .23f * (outX - inX), y + .23f * (outY - inY),
    )
    cubicTo(
        x + .46f * outX, y + .46f * outY,
        x + .65f * outX, y + .65f * outY,
        x + outX, y + outY,
    )
}
