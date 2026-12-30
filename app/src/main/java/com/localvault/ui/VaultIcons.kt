package com.localvault.ui

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal enum class Glyph(val paths: String) {
    DESKTOP("M2,4H22V17H2ZM8,21H16M12,17V21"),
    CALENDAR("M3,5H21V21H3ZM3,10H21M8,3V7M16,3V7M8,14H9M14,14H15M8,17H9M14,17H15"),
    CHART("M10,3A9,9 0 1 0 21,14H10ZM14,3V10H21A9,9 0 0 0 14,3"),
    STACK("M2,8L12,3L22,8L12,13ZM2,12L12,17L22,12M2,16L12,21L22,16"),
    EYE("M2,12Q12,-3 22,12Q12,27 2,12ZM15,12A3,3 0 1 1 9,12A3,3 0 1 1 15,12"),
    HIDE("M3,3L21,21M9,5Q17,3 22,12L19,16M15,19Q7,21 2,12L5,8"),
    VAULT("M4,6H20V20H4ZM4,10H20M9,15H15"),
    SPARK("M12,2L14.5,9.5L22,12L14.5,14.5L12,22L9.5,14.5L2,12L9.5,9.5ZM19,3V7M17,5H21"),
    SETTINGS("M4,6H20M4,12H20M4,18H20M8,4V8M15,10V14M10,16V20"),
    LOCK("M5,10H19V21H5ZM8,10V7A4,4 0 0 1 16,7V10M12,14V17"),
    BIOMETRIC("M8,3H6Q3,3 3,6V8M16,3H18Q21,3 21,6V8M3,16V18Q3,21 6,21H8M21,16V18Q21,21 18,21H16M8,8.5V10M16,8.5V10M12,8.5V13H11M8.5,15.5Q12,18.5 15.5,15.5"),
    FINGERPRINT("M3,10C4,0 20,0 21,10M4,16C6,12 4,10 7,7.5C11,4 18,6 18,12Q18,16 20,18M7,20Q9,16 9,12C9,8 15,8 15,12Q15,18 17,21M12,12Q12,18 10.5,21"),
    IDENTITY("M4,4H20Q22,4 22,6V18Q22,20 20,20H4Q2,20 2,18V6Q2,4 4,4ZM10.5,10A2.5,2.5 0 1 1 5.5,10A2.5,2.5 0 1 1 10.5,10M4.5,16Q8,11 11.5,16M15,9H19M15,13H18"),
    PASSPORT("M5,2H17Q20,2 20,5V19Q20,22 17,22H5ZM17,10A4.5,4.5 0 1 1 8,10A4.5,4.5 0 1 1 17,10M8,10H17M12.5,5.5Q9,10 12.5,14.5Q16,10 12.5,5.5M9,18H16"),
    TRANSIT("M2,12L9,10L14,3L16,3L14,10L21,11Q23,12 21,13L14,14L16,21H14L9,14L2,13Z"),
    CAR("M3,17V12L6,5H18L21,12V17H3ZM4,11H20M6,14H8M16,14H18M5,17V20M19,17V20"),
    WHEEL("M21,12A9,9 0 1 1 3,12A9,9 0 1 1 21,12M3,11Q12,7 21,11M4,13Q10,13 10,20M20,13Q14,13 14,20M11,13H13"),
    BANK("M2,9L12,3L22,9ZM6,12V17M12,12V17M18,12V17M3,20H21"),
    STUDENT("M9,3H15V7H9ZM9,5H5V21H19V5H15M14.3,12A2.3,2.3 0 1 1 9.7,12A2.3,2.3 0 1 1 14.3,12M8,18Q12,13 16,18"),
    DEGREE("M2,9L12,4L22,9L12,14ZM6,11V17Q12,21 18,17V11M22,9V16"),
    AWARD("M18,9A6,6 0 1 1 6,9A6,6 0 1 1 18,9M8,14L7,22L12,19L17,22L16,14M10,9L11.5,10.5L14,7.5"),
    HOUSE("M2,11L12,3L22,11M5,9V21H19V9M10,21V14H14V21"),
    BRIEFCASE("M3,7H21V20H3ZM8,7V4H16V7M3,11Q12,15 21,11M12,12V15"),
    POLICY("M12,2Q16,5 21,5V10Q21,18 12,22Q3,18 3,10V5Q8,5 12,2ZM8,12L11,15L16,9"),
    PAPER("M5,2H14L20,8V22H5ZM14,2V8H20M9,12H16M9,16H14"),
    ARROW("M4,12H20M14,6L20,12L14,18"),
    SEARCH("M16,10A6,6 0 1 1 4,10A6,6 0 1 1 16,10M15,15L20,20"),
    PLUS("M12,5V19M5,12H19"),
    COPY("M8,8H20V20H8ZM16,8V4H4V16H8"),
    WEB("M20,12A8,8 0 1 1 4,12A8,8 0 1 1 20,12M4,12H20M12,4C7,8 7,16 12,20C17,16 17,8 12,4"),
    PHONE("M7,3H17V21H7ZM11,17H13"),
    CARD("M3,6H21V18H3ZM3,10H21M7,14H10"),
    BOX("M12,3L21,8V17L12,22L3,17V8ZM3,8L12,13L21,8M12,13V22"),
    STAR("M12,3L14.8,8.9L21.3,9.8L16.6,14.4L17.7,21L12,17.9L6.3,21L7.4,14.4L2.7,9.8L9.2,8.9Z"),
    TRASH("M3,6H21M8,6V4H16V6M6,6L7,21H17L18,6M10,10V17M14,10V17"),
    MORE("M5,12h0.2M12,12h0.2M19,12h0.2"),
    BACK("M20,12H4M11,5L4,12L11,19"),
    EDIT("M4,16L16,4L20,8L8,20H4ZM13,7L17,11"),
    CHECK("M5,12L10,17L19,7"),
    REFRESH("M20,10A8,8 0 1 0 20,16M20,4V10H14"),
    CLOSE("M6,6L18,18M18,6L6,18");

    val vector: ImageVector by lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = PathParser().parsePathString(paths).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
}

@Composable
internal fun VaultIcon(glyph: Glyph, description: String? = null, modifier: Modifier = Modifier) {
    val face = if (glyph == Glyph.BIOMETRIC) {
        val pm = androidx.compose.ui.platform.LocalContext.current.packageManager
        remember(pm) { pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_FACE) ||
            !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_FINGERPRINT) }
    } else false
    Icon(if (glyph == Glyph.BIOMETRIC && !face) Glyph.FINGERPRINT.vector else glyph.vector, description, modifier)
}


