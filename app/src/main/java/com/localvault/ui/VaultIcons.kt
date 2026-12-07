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
    VAULT("M4,6H20V20H4ZM4,10H20M9,15H15"),
    SPARK("M12,2L14.5,9.5L22,12L14.5,14.5L12,22L9.5,14.5L2,12L9.5,9.5ZM19,3V7M17,5H21"),
    SETTINGS("M4,6H20M4,12H20M4,18H20M8,4V8M15,10V14M10,16V20"),
    LOCK("M5,10H19V21H5ZM8,10V7A4,4 0 0 1 16,7V10M12,14V17"),
    BIOMETRIC("M4,9C5,1 19,1 20,10M6,18C8,14 6,10 9,8C13,4.5 18,8 17.5,12C17,16 18,18.5 20,20M9,21C12,17 10,13 11,11C12,9 15,10 14.5,13C14,17 15,20 16.5,22"),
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
    Icon(glyph.vector, description, modifier)
}

