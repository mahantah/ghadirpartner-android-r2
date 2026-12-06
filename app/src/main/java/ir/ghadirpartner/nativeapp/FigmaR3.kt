package ir.ghadirpartner.nativeapp

import androidx.compose.material.icons.filled.Menu
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val SECURITY_PREFS = "ghadir_security"
private const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK

internal fun biometricEnabled(context: Context, account: String): Boolean =
    context.getSharedPreferences(SECURITY_PREFS, Context.MODE_PRIVATE)
        .getBoolean("biometric:$account", false)

@Composable
internal fun rememberBiometricEnabled(context:Context,account:String):Boolean {
    val prefs=remember(context){context.getSharedPreferences(SECURITY_PREFS,Context.MODE_PRIVATE)}
    var enabled by remember(account){mutableStateOf(biometricEnabled(context,account))}
    DisposableEffect(prefs,account) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if(key=="biometric:$account")enabled=biometricEnabled(context,account)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        enabled=biometricEnabled(context,account)
        onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return enabled
}

@Composable
internal fun PortalGlassHeader(title: String?, onMenu: () -> Unit) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        if (title == null) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.drawable.partner_mark), "قدیر پرداخت",
                Modifier.size(56.dp)
            )
            IconButton(onClick = onMenu, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(androidx.compose.material.icons.Icons.Default.Menu, "باز کردن منو", tint = Ink)
            }
        } else {
            Text(title, color = Ink, fontWeight = FontWeight.Bold)
            TextButton(onClick = onMenu, modifier = Modifier.align(Alignment.CenterStart)) { Text("☰", color = Ink) }
        }
    }
}

@Composable
internal fun BiometricPreference(account: String) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(SECURITY_PREFS, Context.MODE_PRIVATE) }
    val enabled=rememberBiometricEnabled(context,account)
    var pending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val prompt = remember { mutableStateOf<BiometricPrompt?>(null) }
    DisposableEffect(Unit) { onDispose { prompt.value?.cancelAuthentication() } }
    GlassSurface(shape = RoundedCornerShape(18.dp), color = AppSurface, shadowElevation = 6.dp) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("قفل بیومتریک · ${if (enabled) "روشن" else "خاموش"}", color = Ink, fontWeight = FontWeight.Bold)
                Text(message.ifBlank { if (enabled) "ورود با اثر انگشت یا تشخیص چهره" else "درخواست بیومتریک هنگام ورود خاموش است" },
                    color = Muted, fontSize = 12.sp)
            }
            Switch(checked = enabled, enabled = !pending, onCheckedChange = { requested ->
                if (!requested) {
                    prefs.edit().putBoolean("biometric:$account", false).apply()
                    message = ""
                } else {
                    val availability = BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)
                    val activity = context.fragmentActivity()
                    if (availability != BiometricManager.BIOMETRIC_SUCCESS || activity == null) {
                        message = if (availability == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED)
                            "ابتدا اثر انگشت یا چهره را در تنظیمات گوشی ثبت کنید."
                        else "بیومتریک اکنون روی این گوشی در دسترس نیست."
                    } else {
                        pending = true
                        val authentication = BiometricPrompt(activity, ContextCompat.getMainExecutor(context),
                            object : BiometricPrompt.AuthenticationCallback() {
                                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                    prefs.edit().putBoolean("biometric:$account", true).apply()
                                    pending = false; message = ""
                                }
                                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                    pending = false; message = "فعال‌سازی انجام نشد؛ دوباره تلاش کنید."
                                }
                            })
                        prompt.value = authentication
                        authentication.authenticate(BiometricPrompt.PromptInfo.Builder()
                            .setTitle("فعال‌سازی قفل بیومتریک")
                            .setAllowedAuthenticators(AUTHENTICATORS)
                            .setNegativeButtonText("انصراف").build())
                    }
                }
            }, colors = SwitchDefaults.colors(checkedTrackColor = Orange, checkedThumbColor = Color.White))
        }
    }
}
