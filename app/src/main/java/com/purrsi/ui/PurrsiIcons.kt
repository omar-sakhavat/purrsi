package com.purrsi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
fun DexIconMic(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val sw = this.size.width * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = this.size.width
        val h = this.size.height

        // Capsule
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.34f, h * 0.12f),
            size = Size(w * 0.32f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = stroke
        )
        // U-cradle arc
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.24f),
            size = Size(w * 0.60f, h * 0.48f),
            style = stroke
        )
        // Stem + Base
        drawLine(tint, Offset(w * 0.50f, h * 0.72f), Offset(w * 0.50f, h * 0.88f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconStop(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = DexPurpleGlow
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.09f
        drawCircle(
            color = tint.copy(alpha = 0.35f),
            radius = w * 0.42f,
            style = Stroke(width = sw)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.32f, w * 0.32f),
            size = Size(w * 0.36f, w * 0.36f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
        )
    }
}

@Composable
fun DexIconChat(
    modifier: Modifier = Modifier,
    size: Dp = 17.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.20f, h * 0.18f)
            lineTo(w * 0.80f, h * 0.18f)
            quadraticTo(w * 0.88f, h * 0.18f, w * 0.88f, h * 0.28f)
            lineTo(w * 0.88f, h * 0.64f)
            quadraticTo(w * 0.88f, h * 0.74f, w * 0.78f, h * 0.74f)
            lineTo(w * 0.42f, h * 0.74f)
            lineTo(w * 0.22f, h * 0.88f)
            lineTo(w * 0.24f, h * 0.74f)
            lineTo(w * 0.20f, h * 0.74f)
            quadraticTo(w * 0.12f, h * 0.74f, w * 0.12f, h * 0.64f)
            lineTo(w * 0.12f, h * 0.28f)
            quadraticTo(w * 0.12f, h * 0.18f, w * 0.20f, h * 0.18f)
            close()
        }
        drawPath(path, color = tint, style = stroke)
        drawLine(tint, Offset(w * 0.30f, h * 0.40f), Offset(w * 0.70f, h * 0.40f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.30f, h * 0.54f), Offset(w * 0.56f, h * 0.54f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconSettings(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.095f
        // Sleek 3-row studio sliders icon
        val rows = listOf(0.25f to 0.36f, 0.50f to 0.66f, 0.75f to 0.42f)
        rows.forEach { (ry, knobX) ->
            val y = h * ry
            val kx = w * knobX
            drawLine(tint.copy(alpha = 0.75f), Offset(w * 0.14f, y), Offset(kx - w * 0.10f, y), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(tint.copy(alpha = 0.75f), Offset(kx + w * 0.10f, y), Offset(w * 0.86f, y), strokeWidth = sw, cap = StrokeCap.Round)
            drawCircle(tint, radius = w * 0.095f, center = Offset(kx, y), style = Stroke(width = sw))
        }
    }
}

@Composable
fun DexIconClose(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = DexTextMuted
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.12f
        drawLine(tint, Offset(w * 0.22f, w * 0.22f), Offset(w * 0.78f, w * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.78f, w * 0.22f), Offset(w * 0.22f, w * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconSend(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = Color.White
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer { scaleX = if (isRtl) -1f else 1f }
    ) {
        val w = this.size.width
        val sw = w * 0.11f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path().apply {
            moveTo(w * 0.14f, w * 0.46f)
            lineTo(w * 0.86f, w * 0.16f)
            lineTo(w * 0.56f, w * 0.86f)
            lineTo(w * 0.44f, w * 0.56f)
            close()
        }
        drawPath(p, color = tint, style = stroke)
    }
}

@Composable
fun DexIconSparkle(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = DexPurpleGlow
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.09f
        val p = Path().apply {
            moveTo(w * 0.50f, w * 0.10f)
            quadraticTo(w * 0.52f, w * 0.48f, w * 0.90f, w * 0.50f)
            quadraticTo(w * 0.52f, w * 0.52f, w * 0.50f, w * 0.90f)
            quadraticTo(w * 0.48f, w * 0.52f, w * 0.10f, w * 0.50f)
            quadraticTo(w * 0.48f, w * 0.48f, w * 0.50f, w * 0.10f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconPortal(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = DexPurpleGlow
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round)
        drawArc(tint, startAngle = 20f, sweepAngle = 265f, useCenter = false, topLeft = Offset(w * 0.12f, w * 0.12f), size = Size(w * 0.76f, w * 0.76f), style = stroke)
        drawArc(tint.copy(alpha = 0.8f), startAngle = 160f, sweepAngle = 240f, useCenter = false, topLeft = Offset(w * 0.28f, w * 0.28f), size = Size(w * 0.44f, w * 0.44f), style = stroke)
        drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.50f, w * 0.50f))
    }
}

@Composable
fun DexIconShieldBolt(
    modifier: Modifier = Modifier,
    size: Dp = 17.dp,
    tint: Color = DexTealDot
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            lineTo(w * 0.84f, h * 0.24f)
            lineTo(w * 0.84f, h * 0.52f)
            quadraticTo(w * 0.84f, h * 0.78f, w * 0.50f, h * 0.92f)
            quadraticTo(w * 0.16f, h * 0.78f, w * 0.16f, h * 0.52f)
            lineTo(w * 0.16f, h * 0.24f)
            close()
        }
        drawPath(shield, color = tint, style = stroke)
        val bolt = Path().apply {
            moveTo(w * 0.54f, h * 0.30f)
            lineTo(w * 0.39f, h * 0.52f)
            lineTo(w * 0.53f, h * 0.52f)
            lineTo(w * 0.45f, h * 0.72f)
        }
        drawPath(bolt, color = tint, style = stroke)
    }
}

@Composable
fun DexIconKey(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = DexPurpleGlow
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, radius = w * 0.20f, center = Offset(w * 0.32f, w * 0.50f), style = stroke)
        drawLine(tint, Offset(w * 0.52f, w * 0.50f), Offset(w * 0.88f, w * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.72f, w * 0.50f), Offset(w * 0.72f, w * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.86f, w * 0.50f), Offset(w * 0.86f, w * 0.65f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconTorch(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(w * 0.30f, w * 0.30f)
            lineTo(w * 0.70f, w * 0.30f)
            lineTo(w * 0.60f, w * 0.50f)
            lineTo(w * 0.60f, w * 0.88f)
            lineTo(w * 0.40f, w * 0.88f)
            lineTo(w * 0.40f, w * 0.50f)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        drawLine(tint, Offset(w * 0.50f, w * 0.10f), Offset(w * 0.50f, w * 0.19f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.28f, w * 0.14f), Offset(w * 0.34f, w * 0.21f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.72f, w * 0.14f), Offset(w * 0.66f, w * 0.21f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconPlay(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val p = Path().apply {
            moveTo(w * 0.26f, w * 0.18f)
            lineTo(w * 0.82f, w * 0.50f)
            lineTo(w * 0.26f, w * 0.82f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = w * 0.10f, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconSkipNext(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        val p = Path().apply {
            moveTo(w * 0.18f, w * 0.22f)
            lineTo(w * 0.66f, w * 0.50f)
            lineTo(w * 0.18f, w * 0.78f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.80f, w * 0.22f), Offset(w * 0.80f, w * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconClock(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        drawCircle(tint, radius = w * 0.38f, style = Stroke(width = sw))
        drawLine(tint, Offset(w * 0.50f, w * 0.50f), Offset(w * 0.50f, w * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.50f, w * 0.50f), Offset(w * 0.67f, w * 0.58f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconEye(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    off: Boolean = false,
    tint: Color = DexTextMuted
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path().apply {
            moveTo(w * 0.10f, w * 0.50f)
            quadraticTo(w * 0.50f, w * 0.14f, w * 0.90f, w * 0.50f)
            quadraticTo(w * 0.50f, w * 0.86f, w * 0.10f, w * 0.50f)
            close()
        }
        drawPath(p, color = tint, style = stroke)
        drawCircle(tint, radius = w * 0.13f, style = stroke)
        if (off) {
            drawLine(tint, Offset(w * 0.18f, w * 0.82f), Offset(w * 0.82f, w * 0.18f), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun DexIconCopy(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.32f, w * 0.32f),
            size = Size(w * 0.54f, w * 0.54f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke
        )
        val back = Path().apply {
            moveTo(w * 0.24f, w * 0.66f)
            lineTo(w * 0.16f, w * 0.66f)
            lineTo(w * 0.16f, w * 0.16f)
            lineTo(w * 0.66f, w * 0.16f)
            lineTo(w * 0.66f, w * 0.24f)
        }
        drawPath(back, color = tint.copy(alpha = 0.75f), style = stroke)
    }
}

@Composable
fun DexIconTrash(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = DexTextMuted
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.18f, w * 0.26f), Offset(w * 0.82f, w * 0.26f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.38f, w * 0.15f), Offset(w * 0.62f, w * 0.15f), strokeWidth = sw, cap = StrokeCap.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.26f, w * 0.26f),
            size = Size(w * 0.48f, w * 0.60f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke
        )
    }
}

@Composable
fun DexIconBattery(
    modifier: Modifier = Modifier,
    levelPercent: Int,
    size: Dp = 15.dp,
    tint: Color = DexTealDot
) {
    Canvas(modifier = modifier.size(width = size * 1.45f, height = size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = h * 0.10f
        drawRoundRect(
            color = tint.copy(alpha = 0.8f),
            topLeft = Offset(w * 0.06f, h * 0.22f),
            size = Size(w * 0.78f, h * 0.56f),
            cornerRadius = CornerRadius(h * 0.12f, h * 0.12f),
            style = Stroke(width = sw)
        )
        drawRoundRect(
            color = tint.copy(alpha = 0.8f),
            topLeft = Offset(w * 0.88f, h * 0.38f),
            size = Size(w * 0.07f, h * 0.24f),
            cornerRadius = CornerRadius(h * 0.05f, h * 0.05f)
        )
        val fillFrac = (levelPercent.coerceIn(5, 100) / 100f)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.32f),
            size = Size(w * 0.62f * fillFrac, h * 0.36f),
            cornerRadius = CornerRadius(h * 0.06f, h * 0.06f)
        )
    }
}


@Composable
fun DexWeatherIcon(
    code: Int,
    isDay: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = DexTealDot
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.075f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val snow = code in 71..77 || code == 85 || code == 86
        val wet = code in 51..67 || code in 80..82 || code in 95..99
        if (code == 0 && isDay) {
            drawCircle(tint, radius = w * 0.19f, center = Offset(w * 0.5f, h * 0.46f), style = stroke)
            for (i in 0 until 8) {
                val a = i * Math.PI / 4.0
                val x1 = w * 0.5f + kotlin.math.cos(a).toFloat() * w * 0.29f
                val y1 = h * 0.46f + kotlin.math.sin(a).toFloat() * h * 0.29f
                val x2 = w * 0.5f + kotlin.math.cos(a).toFloat() * w * 0.41f
                val y2 = h * 0.46f + kotlin.math.sin(a).toFloat() * h * 0.41f
                drawLine(tint, Offset(x1, y1), Offset(x2, y2), sw, cap = StrokeCap.Round)
            }
        } else {
            val cloud = Path().apply {
                moveTo(w * 0.19f, h * 0.65f)
                quadraticTo(w * 0.08f, h * 0.63f, w * 0.10f, h * 0.51f)
                quadraticTo(w * 0.12f, h * 0.40f, w * 0.27f, h * 0.40f)
                quadraticTo(w * 0.33f, h * 0.19f, w * 0.51f, h * 0.28f)
                quadraticTo(w * 0.65f, h * 0.13f, w * 0.76f, h * 0.34f)
                quadraticTo(w * 0.94f, h * 0.35f, w * 0.91f, h * 0.52f)
                quadraticTo(w * 0.90f, h * 0.65f, w * 0.78f, h * 0.65f)
                close()
            }
            drawPath(cloud, tint, style = stroke)
            if (snow) {
                for (x in listOf(0.34f, 0.50f, 0.66f)) {
                    drawLine(tint, Offset(w * x, h * 0.77f), Offset(w * x, h * 0.94f), sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(w * (x - 0.06f), h * 0.81f), Offset(w * (x + 0.06f), h * 0.90f), sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(w * (x + 0.06f), h * 0.81f), Offset(w * (x - 0.06f), h * 0.90f), sw, cap = StrokeCap.Round)
                }
            } else if (wet) {
                for (x in listOf(0.32f, 0.53f, 0.74f)) {
                    drawLine(tint, Offset(w * x, h * 0.76f), Offset(w * (x - 0.05f), h * 0.91f), sw, cap = StrokeCap.Round)
                }
            } else if (code == 0 && !isDay) {
                drawArc(tint, 35f, 285f, false, Offset(w * 0.68f, h * 0.04f), androidx.compose.ui.geometry.Size(w * 0.24f, h * 0.24f), style = stroke)
            }
        }
    }
}

@Composable
fun DexIconPaw(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = DexPurpleGlow
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        // Main cat paw pad
        drawOval(
            color = tint,
            topLeft = Offset(w * 0.26f, w * 0.48f),
            size = Size(w * 0.48f, w * 0.36f)
        )
        // 4 cute toe beans
        drawCircle(tint, radius = w * 0.095f, center = Offset(w * 0.22f, w * 0.36f))
        drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.40f, w * 0.24f))
        drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.60f, w * 0.24f))
        drawCircle(tint, radius = w * 0.095f, center = Offset(w * 0.78f, w * 0.36f))
    }
}

@Composable
fun DexIconArrowUp(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Color(0xFF34D399)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.12f
        drawLine(tint, Offset(w * 0.50f, w * 0.82f), Offset(w * 0.50f, w * 0.20f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.24f, w * 0.46f), Offset(w * 0.50f, w * 0.18f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.76f, w * 0.46f), Offset(w * 0.50f, w * 0.18f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconMusicNote(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Color(0xFFEC4899)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.105f
        drawLine(tint, Offset(w * 0.36f, w * 0.72f), Offset(w * 0.36f, w * 0.24f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.80f, w * 0.64f), Offset(w * 0.80f, w * 0.16f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.36f, w * 0.24f), Offset(w * 0.80f, w * 0.16f), strokeWidth = sw * 1.25f, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.26f, w * 0.74f))
        drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.70f, w * 0.66f))
    }
}

@Composable
fun DexIconCrown(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Color(0xFFFBBF24)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        val p = Path().apply {
            moveTo(w * 0.16f, w * 0.76f)
            lineTo(w * 0.14f, w * 0.30f)
            lineTo(w * 0.36f, w * 0.52f)
            lineTo(w * 0.50f, w * 0.22f)
            lineTo(w * 0.64f, w * 0.52f)
            lineTo(w * 0.86f, w * 0.30f)
            lineTo(w * 0.84f, w * 0.76f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconBell(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Color(0xFF38BDF8)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.24f, w * 0.16f),
            size = Size(w * 0.52f, w * 0.52f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.24f, w * 0.42f), Offset(w * 0.20f, w * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.76f, w * 0.42f), Offset(w * 0.80f, w * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.16f, w * 0.70f), Offset(w * 0.84f, w * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.50f, w * 0.84f))
    }
}

@Composable
fun DexIconCoffee(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = Color(0xFFF59E0B)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, w * 0.36f),
            size = Size(w * 0.52f, w * 0.44f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.56f, w * 0.42f),
            size = Size(w * 0.26f, w * 0.28f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.30f, w * 0.16f), Offset(w * 0.30f, w * 0.26f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.46f, w * 0.14f), Offset(w * 0.46f, w * 0.26f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.12f, w * 0.88f), Offset(w * 0.74f, w * 0.88f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconHeart(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Color(0xFFF43F5E)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        val p = Path().apply {
            moveTo(w * 0.50f, w * 0.84f)
            cubicTo(w * 0.14f, w * 0.58f, w * 0.10f, w * 0.26f, w * 0.32f, w * 0.20f)
            cubicTo(w * 0.43f, w * 0.17f, w * 0.50f, w * 0.27f, w * 0.50f, w * 0.32f)
            cubicTo(w * 0.50f, w * 0.27f, w * 0.57f, w * 0.17f, w * 0.68f, w * 0.20f)
            cubicTo(w * 0.90f, w * 0.26f, w * 0.86f, w * 0.58f, w * 0.50f, w * 0.84f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconGrid(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val r = CornerRadius(w * 0.07f, w * 0.07f)
        val boxSz = Size(w * 0.32f, w * 0.32f)
        drawRoundRect(tint, Offset(w * 0.14f, w * 0.14f), boxSz, r, stroke)
        drawRoundRect(tint, Offset(w * 0.54f, w * 0.14f), boxSz, r, stroke)
        drawRoundRect(tint, Offset(w * 0.14f, w * 0.54f), boxSz, r, stroke)
        drawRoundRect(tint, Offset(w * 0.54f, w * 0.54f), boxSz, r, stroke)
    }
}

@Composable
fun DexIconNote(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.18f, w * 0.14f),
            size = Size(w * 0.64f, w * 0.72f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.32f, w * 0.36f), Offset(w * 0.68f, w * 0.36f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.32f, w * 0.52f), Offset(w * 0.68f, w * 0.52f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.32f, w * 0.68f), Offset(w * 0.52f, w * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconCheck(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = DexTealDot
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.12f
        val p = Path().apply {
            moveTo(w * 0.18f, w * 0.52f)
            lineTo(w * 0.42f, w * 0.76f)
            lineTo(w * 0.82f, w * 0.26f)
        }
        drawPath(p, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconBolt(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = Color(0xFFFBBF24)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val p = Path().apply {
            moveTo(w * 0.56f, w * 0.12f)
            lineTo(w * 0.24f, w * 0.54f)
            lineTo(w * 0.50f, w * 0.54f)
            lineTo(w * 0.42f, w * 0.88f)
            lineTo(w * 0.76f, w * 0.46f)
            lineTo(w * 0.50f, w * 0.46f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconSkipPrev(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.10f
        drawLine(tint, Offset(w * 0.20f, w * 0.22f), Offset(w * 0.20f, w * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
        val p = Path().apply {
            moveTo(w * 0.82f, w * 0.22f)
            lineTo(w * 0.34f, w * 0.50f)
            lineTo(w * 0.82f, w * 0.78f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
    }
}

@Composable
fun DexIconPause(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = DexTextPrimary
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.14f
        drawLine(tint, Offset(w * 0.34f, w * 0.22f), Offset(w * 0.34f, w * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.66f, w * 0.22f), Offset(w * 0.66f, w * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun DexIconSearch(
    modifier: Modifier = Modifier,
    size: Dp = 12.dp,
    tint: Color = Color(0xFFA78BFA)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.11f
        drawCircle(
            tint,
            radius = w * 0.32f,
            center = Offset(w * 0.44f, w * 0.44f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        drawLine(
            tint,
            Offset(w * 0.66f, w * 0.66f),
            Offset(w * 0.86f, w * 0.86f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun DexIconGlobe(
    modifier: Modifier = Modifier,
    size: Dp = 12.dp,
    tint: Color = Color(0xFF38BDF8)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.50f, w * 0.50f), style = stroke)
        drawLine(tint, Offset(w * 0.14f, w * 0.50f), Offset(w * 0.86f, w * 0.50f), strokeWidth = sw * 0.85f)
        drawOval(
            color = tint,
            topLeft = Offset(w * 0.33f, w * 0.12f),
            size = androidx.compose.ui.geometry.Size(w * 0.34f, w * 0.76f),
            style = stroke
        )
    }
}



