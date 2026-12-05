// From Uiverse.io by SchawnnahJ - https://uiverse.io/SchawnnahJ/tough-baboon-87
// MIT License, Copyright (c) SchawnnahJ
package ir.ghadirpartner.nativeapp

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Animate the paired bars over the original mark while account data loads. */
@Composable
internal fun PartnerLoginLoader() {
    val transition = rememberInfiniteTransition(label = "partner-loader")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing=LinearEasing)), label="cycle")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.brand_logo), null, Modifier.size(136.dp), alpha=.12f)
        Canvas(Modifier.size(52.dp)) {
            val unit = size.minDimension / 2.5f
            val start = if (phase < .35f) 0f else if (phase < .7f) .35f else .7f
            val end = if (start == 0f) .35f else if (start == .35f) .7f else 1f
            val t = CubicBezierEasing(.25f,.1f,.25f,1f).transform((phase-start)/(end-start))
            val stretch = if (start == 0f) t else if (start == .35f) 1f-t else 0f
            val shift = if (start == 0f) 1f-t else if (start == .35f) -t else 2*t-1f
            rotate(165f) {
                for (horizontal in listOf(true,false)) for (sign in listOf(-1,1)) {
                    val longSide = (.5f+2f*stretch)*unit
                    val w = if(horizontal) longSide else .5f*unit
                    val h = if(horizontal) .5f*unit else longSide
                    val x = center.x + sign*unit*(if(horizontal) shift else .5f)
                    val y = center.y + sign*unit*(if(horizontal) -.5f else shift)
                    drawRoundRect(if(sign==1) Color(0xBF183153) else Color(0xBFF58220),
                        Offset(x-w/2,y-h/2),Size(w,h),CornerRadius(unit/4))
                }
            }
        }
    }
}
