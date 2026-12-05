package ir.ghadirpartner.nativeapp

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Match catalog model tokens while keeping unrelated models on the generic thumbnail. */
internal object CatalogPhotos {
    private val photos = mapOf(
        "H9PRO" to R.drawable.catalog_h9pro,
        "AF70+" to R.drawable.catalog_af70plus,
        "AF75+" to R.drawable.catalog_af75plus,
        "T3" to R.drawable.catalog_t3,
        "I90" to R.drawable.catalog_i90,
        "I80" to R.drawable.catalog_i80,
        "V77" to R.drawable.catalog_v77,
        "S680" to R.drawable.catalog_s680,
        "Z990" to R.drawable.catalog_z990,
    )
    private val modelPattern = Regex("(?<![A-Z0-9])(" + photos.keys.joinToString("|") { Regex.escape(it) } + ")(?![A-Z0-9+])")

    /** Resolve vendor formatting without conflating the base and Plus models. */
    fun resolve(name: String): Int? {
        val normalized = asciiDigits(name).uppercase().replace("پلاس", "+").replace("PLUS", "+")
            .replace(Regex("(AF|H|I|S|Z|T|V)[ -]+(?=[0-9])"), "$1")
            .replace(Regex("H9[ -]+PRO"), "H9PRO").replace(Regex("""\s+(?=\+)"""), "")
        if ("رول" in normalized && listOf("12", "14", "16").any { it in normalized }) return R.drawable.catalog_roll
        return modelPattern.find(normalized)?.groupValues?.get(1)?.let(photos::get)
    }
}

/** Show the supplied watermarked photo in the existing product slot. */
@Composable
internal fun CatalogPhoto(name: String, modifier: Modifier = Modifier.size(56.dp)) {
    val photo = CatalogPhotos.resolve(name)
    if (photo == null) PosTerminalIcon(modifier)
    else Image(painterResource(photo), name, modifier)
}
