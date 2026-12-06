package ir.ghadirpartner.nativeapp

import android.net.Uri
import android.graphics.BitmapFactory
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BrandHeader(title: String, subtitle: String = "", avatarUri: String = "", actions: @Composable (() -> Unit)? = null) {
    val context = LocalContext.current
    val avatarBitmap = remember(avatarUri) {
        if (avatarUri.isBlank()) null else try {
            context.contentResolver.openInputStream(Uri.parse(avatarUri))?.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) { null }
    }
    GlassSurface(color = Navy, modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(title, color=Color.White, fontSize=20.sp, fontWeight=FontWeight.Bold)
                Text(subtitle.ifBlank { "قدیر پارتنر" }, color=Color.White, fontSize=12.sp)
            }
            if (avatarBitmap != null) {
                Image(avatarBitmap.asImageBitmap(), "عکس پروفایل", contentScale=ContentScale.Crop,
                    modifier=Modifier.size(32.dp).clip(CircleShape))
            } else {
                Image(painterResource(R.drawable.brand_logo), null, modifier=Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
            }
            actions?.invoke()
        }
    }
}

@Composable
fun HeroCard(title: String, value: String, caption: String, icon: ImageVector, emphasis: Boolean = false) {
    GlassCard(
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        colors = CardDefaults.cardColors(containerColor = if (emphasis) Navy else CardWhite),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (emphasis) Orange else Color(0xFFFFE6D2)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = if (emphasis) Color.White else Orange)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(title, color = Muted, fontSize = 12.sp)
                Text(value, color = NavyDeep, fontSize = 23.sp, fontWeight = FontWeight.Black)
                Text(caption, color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (action != null && onAction != null) {
            GlassTextButton(onClick = onAction) { Text(action, color = Ink, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.weight(1f))
        Text(title, color = NavyDeep, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
fun EmptyState(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Inbox, null, tint = Border, modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, color = NavyDeep, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, textAlign = TextAlign.Center, fontSize = 12.sp)
    }
}

@Composable
fun StatusPill(text: String) {
    val bg = when {
        text.contains("تحویل") || text.contains("تسویه کامل") || text.contains("تأیید شده") -> Color(0xFFE6F7EE)
        text.contains("لغو") || text.contains("پرداخت نشده") -> Color(0xFFFFE9EC)
        text.contains("ارسال") -> Color(0xFFEAF2FF)
        else -> Color(0xFFFFF1E4)
    }
    val fg = when {
        text.contains("تحویل") || text.contains("تسویه کامل") || text.contains("تأیید شده") -> Success
        text.contains("لغو") || text.contains("پرداخت نشده") -> Danger
        text.contains("ارسال") -> Ink
        else -> Ink
    }
    Surface(color = if(AppAppearance.dark)AppSecondary else bg, shape = RoundedCornerShape(12.dp)) {
        Text(text.ifBlank { "-" }, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@Composable
fun SearchBox(value: String, onValueChange: (String) -> Unit, placeholder: String = "جستجو") {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        placeholder = { Text(placeholder) },
        leadingIcon = { FigmaSvg("search",null,Modifier.size(28.dp),tint=androidx.compose.ui.graphics.ColorFilter.tint(Muted)) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Orange,
            unfocusedBorderColor = Border,
            focusedContainerColor = AppSurface,
            unfocusedContainerColor = AppSurface
        )
    )
}

@Composable
fun GhadirButton(text: String, onClick: () -> Unit, enabled: Boolean = true, secondary: Boolean = false, modifier: Modifier = Modifier) {
    Button(onClick=onClick,enabled=enabled,modifier=modifier.fillMaxWidth().heightIn(min=48.dp),
        shape=RoundedCornerShape(16.dp),border=if(secondary) BorderStroke(1.dp,Border) else null,
        colors=ButtonDefaults.buttonColors(containerColor=if(secondary) AppSecondary else Orange,
            contentColor=if(secondary) Ink else MaterialTheme.colorScheme.onPrimary,disabledContainerColor=Border,disabledContentColor=Muted)) {
        Text(text,fontWeight=FontWeight.Bold,fontSize=14.sp,lineHeight=23.sp)
    }
}

@Composable
fun OrderCard(number: String, customer: String, status: String, payment: String, amount: Long, date: String, onClick: () -> Unit) {
    GlassCard(modifier=Modifier.fillMaxWidth().clickable(onClick=onClick),shape=RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(faDigits(number),color=Ink,fontSize=14.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                StatusPill(status)
            }
            if(customer.isNotBlank()) Text(customer,color=Muted,fontSize=12.sp)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(formatDateFa(date),color=Muted,fontSize=11.sp,modifier=Modifier.weight(1f))
                Text(if(amount>0) "${formatMoney(amount)} تومان" else payment,color=Ink,fontSize=13.sp)
            }
        }
    }
}

@Composable
fun BottomBar(items: List<NavItem>, selected: String, onSelected: (String) -> Unit) {
    GlassSurface(
        color = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        shadowElevation = 18.dp,
        tonalElevation = 0.dp
    ) {
        NavigationBar(containerColor = Color.White, tonalElevation = 0.dp, modifier = Modifier.height(76.dp)) {
            items.forEach { item ->
                val active = item.key == selected
                NavigationBarItem(
                    selected = active,
                    onClick = { onSelected(item.key) },
                    icon = {
                        Box(
                            Modifier
                                .offset(y = if (active) (-5).dp else 0.dp)
                                .size(if (active) 45.dp else 34.dp)
                                .clip(CircleShape)
                                .background(if (active) Color(0xFFFFE2CB) else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(item.icon, null, tint = if (active) Orange else Muted, modifier = Modifier.size(if (active) 24.dp else 21.dp))
                        }
                    },
                    label = { Text(item.label, fontSize = 9.sp, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Orange,
                        selectedTextColor = NavyDeep,
                        indicatorColor = Color.Transparent,
                        unselectedIconColor = Muted,
                        unselectedTextColor = Muted
                    )
                )
            }
        }
    }
}
data class NavItem(val key: String, val label: String, val icon: ImageVector)

@Composable
fun LoadingPane(text: String = "در حال دریافت اطلاعات...") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Orange)
            Spacer(Modifier.height(12.dp))
            Text(text, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    if (message.isNotBlank()) {
        GlassSurface(color = Color(0xFFFFE9EC), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, null, tint = Danger) }
                Spacer(Modifier.weight(1f))
                Text(message, color = Danger, fontSize = 12.sp, textAlign = TextAlign.Start, modifier = Modifier.weight(6f))
            }
        }
    }
}
