package ir.ghadirpartner.nativeapp

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color

/** Figma 100:573, day/night tokens. Stored independently of the logged-in account. */
object AppAppearance {
    var dark by mutableStateOf(false)
        private set
    fun restore(context: Context) { dark = context.getSharedPreferences("appearance", 0).getBoolean("dark", false) }
    fun toggle(context: Context) { dark = !dark; context.getSharedPreferences("appearance", 0).edit().putBoolean("dark", dark).apply() }
}
val AppBackground get() = Color(android.graphics.Color.parseColor(if(AppAppearance.dark) BuildConfig.BACKGROUND_DARK else BuildConfig.BACKGROUND_LIGHT))
internal val CartSurface
    get() = Color(android.graphics.Color.parseColor(if (AppAppearance.dark) BuildConfig.CART_SURFACE_DARK else BuildConfig.CART_SURFACE_LIGHT))
/** Keep text opaque while portal section fills reveal the existing artwork. */
private val sectionOpacity get() = if(BuildConfig.APP_MODE != "portal") 1f else if(AppAppearance.dark) BuildConfig.SECTION_OPACITY_DARK else BuildConfig.SECTION_OPACITY_LIGHT
val AppSurface get() = (if(AppAppearance.dark) Color(0xFF1B2430) else Color.White).copy(alpha=sectionOpacity)
val AppSecondary get() = (if(AppAppearance.dark) Color(0xFF253140) else ApprovedPalette.secondary).copy(alpha=sectionOpacity)
val AppInk get() = if(AppAppearance.dark) Color(0xFFF4F6FA) else ApprovedPalette.ink

