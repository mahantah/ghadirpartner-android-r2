// From Uiverse.io by fanishah - https://uiverse.io/fanishah/fat-dodo-89
// MIT License, Copyright (c) fanishah (fattah)
package ir.ghadirpartner.nativeapp

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

private val eyeFinish = CubicBezierEasing(.17f, 0f, .58f, 1f)
private val blinkFinish = CubicBezierEasing(0f, 0f, .28f, 1f)

/** Draw the orbiting eyes and alternating semicircles over the transparent partner mark. */
@Composable
internal fun PartnerLoginLoader() {
    val cycle = rememberInfiniteTransition(label = "partner-loader")
    val phase by cycle.animateFloat(0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "orbit")
    val gradient = remember { Brush.verticalGradient(listOf(Color(0xFF0DBDF2), Color(0xFF0D4DF2))) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.partner_mark), null, Modifier.size(104.dp), alpha = .18f)
        Canvas(Modifier.size(128.dp).semantics { contentDescription = "در حال بارگذاری" }) {
            val unit = size.minDimension / 128f
            val radius = 56f * unit
            fun progress(start: Float, end: Float, easing: Easing = FastOutSlowInEasing): Float =
                easing.transform(((phase - start) / (end - start)).coerceIn(0f, 1f))
            val ease = CubicBezierEasing(.42f, 0f, .58f, 1f)
            fun eye(angle: Float, scale: Float, blink: Float = 1f) {
                val radians = Math.toRadians(angle.toDouble())
                val point = center + Offset(sin(radians).toFloat() * radius, -cos(radians).toFloat() * radius)
                val rx = 8f * unit * scale
                val ry = rx * blink
                clipRect(bottom = center.y) { drawOval(gradient, Offset(point.x - rx, point.y - ry), Size(2f * rx, 2f * ry)) }
            }
            val first = progress(.60f, 1f, eyeFinish)
            val second = progress(.70f, 1f, blinkFinish)
            eye(-260f + 220f * progress(0f, .5f, ease) + 265f * first, 1f - .65f * first)
            eye(-260f + 300f * progress(0f, .5f, ease) + 110f * second, 1f - .60f * second,
                1f - progress(.5f, .525f, ease) + progress(.525f, .55f, ease))
            val rotation = if (phase < .5f) 180f + 180f * progress(.25f, .5f, CubicBezierEasing(0f,0f,.58f,1f))
                else 360f * progress(.5f, 1f, ease)
            val sweep = 180f * progress(0f, .25f, CubicBezierEasing(.42f,0f,1f,1f))
            drawArc(gradient, rotation, sweep, false, Offset(8f*unit,8f*unit), Size(radius*2,radius*2),
                style = Stroke(width = 12f*unit, cap = StrokeCap.Round))
        }
    }
}
