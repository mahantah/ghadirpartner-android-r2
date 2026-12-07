package ir.ghadirpartner.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Paint the reference's curved light surfaces without intercepting form gestures. */
internal fun Modifier.neoBackdrop(): Modifier {
    val base = AppBackground
    val blue = ApprovedPalette.highlight
    val accent = ApprovedPalette.complement
    return background(base).drawBehind {
        drawCircle(Brush.radialGradient(listOf(blue, base), center=Offset.Zero, radius=size.width*.7f),
            radius=size.width*.42f, center=Offset.Zero)
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha=.24f), base),
            center=Offset(size.width,size.height), radius=size.width*.7f),
            radius=size.width*.48f, center=Offset(size.width,size.height))
        drawCircle(blue.copy(alpha=.2f), radius=size.width*.13f,
            center=Offset(size.width,size.height*.23f))
    }
}

/** Keep the existing password and SMS actions in one raised segmented control. */
@Composable
internal fun NeoLoginTabs(choices: List<Pair<String,String>>, selected: String, onSelect: (String)->Unit) {
    val shape=RoundedCornerShape(50)
    Row(Modifier.fillMaxWidth().shadow(5.dp,shape).clip(shape).background(AppSurface)
        .border(1.dp,ApprovedPalette.border,shape).padding(3.dp).selectableGroup()) {
        choices.forEach { (key,label) ->
            val active=key==selected
            Box(Modifier.weight(1f).heightIn(min=46.dp).clip(shape)
                .background(if(active) Brush.verticalGradient(listOf(ApprovedPalette.complement,ApprovedPalette.accent))
                    else Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent)))
                .selectable(active,role=Role.Tab,onClick={onSelect(key)}).padding(6.dp),
                contentAlignment=Alignment.Center) {
                Text(label,color=if(active)Color.White else Ink,fontWeight=FontWeight.Bold,fontSize=14.sp)
            }
        }
    }
}

/** Show the signed-in identity above the same independent account destinations. */
@Composable
internal fun NeoDrawerIdentity(name:String, role:String) {
    Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=12.dp),
        horizontalAlignment=Alignment.Start,verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Image(painterResource(R.drawable.partner_mark),"قدیر پرداخت",Modifier.size(76.dp))
        Text(name,color=Ink,fontSize=24.sp,fontWeight=FontWeight.Bold)
        Text(role,color=Muted,fontSize=16.sp)
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val path=androidx.compose.ui.graphics.Path().apply {
                moveTo(0f,size.height*.4f)
                cubicTo(size.width*.3f,0f,size.width*.6f,size.height,size.width,size.height*.3f)
                lineTo(size.width,size.height)
                cubicTo(size.width*.6f,size.height,size.width*.3f,size.height*.3f,0f,size.height)
                close()
            }
            drawPath(path,Brush.horizontalGradient(listOf(ApprovedPalette.highlight.copy(alpha=.3f),ApprovedPalette.complement.copy(alpha=.45f))))
        }
    }
}

/** Keep both appearance choices visible in the drawer header. */
@Composable
internal fun NeoThemeSwitch(onToggle:()->Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(AppSecondary).padding(2.dp)) {
        listOf(false to "☀", true to "☾").forEach { (dark,symbol) ->
            androidx.compose.material3.IconButton(onClick={if(AppAppearance.dark!=dark)onToggle()},
                modifier=Modifier.size(34.dp).clip(RoundedCornerShape(50))
                    .background(if(AppAppearance.dark==dark)AppSurface else Color.Transparent)) {
                Text(symbol,color=Ink,fontSize=24.sp)
            }
        }
    }
}

/** Keep dashboard titles and balances visible within equal-height cards. */
@Composable
internal fun NeoDashboardTile(
    title:String,
    icon:androidx.compose.ui.graphics.vector.ImageVector,
    accent:Color,
    modifier:Modifier=Modifier,
    subtitle:String?=null,
    onClick:()->Unit,
) {
    androidx.compose.material3.Surface(onClick=onClick,modifier=modifier,
        shape=RoundedCornerShape(28.dp),color=androidx.compose.ui.graphics.lerp(AppSurface,ApprovedPalette.complement,.07f),
        border=androidx.compose.foundation.BorderStroke(1.dp,ApprovedPalette.border),shadowElevation=5.dp) {
        Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.Center,
            horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                SharpPortalIcon(icon,accent,Modifier.size(28.dp))
                Text(title,color=Ink,fontSize=12.sp,fontWeight=FontWeight.Bold,maxLines=1,
                    modifier=Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowForward,null,
                    tint=accent,modifier=Modifier.size(16.dp))
            }
            if(subtitle!=null)Text(subtitle,color=Muted,fontSize=10.sp,maxLines=1,
                modifier=Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
