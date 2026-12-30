package com.localvault.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class CardColorsTest {
    @Test fun choosingInkDoesNotChangeTheBackground() {
        for (paper in listOf(Color.White,Color.Black,documentColor("银行卡"))) {
            val automatic = cardPalette(paper)
            assertEquals(automatic.copy(ink = Color.Black),cardPalette(paper,CardInk.BLACK))
            assertEquals(automatic.copy(ink = Color.White),cardPalette(paper,CardInk.WHITE))
            assertFalse(automatic.lowContrast())
        }
        assertTrue(cardPalette(Color.White,CardInk.WHITE).lowContrast())
        assertTrue(cardPalette(Color.Black,CardInk.BLACK).lowContrast())
    }

    @Test fun installedWechatAndBundledWechatUseTheSameGreenWithWhiteText() {
        val green = Color(0xFF008847)
        val catalog = Catalog(listOf(Service("wechat","WeChat","微信|weixin",green)))
        assertEquals(green,catalog.cardBackground("微信","",null))
        assertEquals(green,catalog.cardBackground("工作","pkg:com.tencent.mm",Color.Green))
        assertEquals(Color.Green,catalog.cardBackground("微信","pkg:other",Color.Green))
        assertEquals(Color.White,cardPalette(green).ink)
        assertFalse(cardPalette(green).lowContrast())
    }

    @Test fun malformedAndMissingOverridesFallBackToAutomatic() {
        listOf("", "F00", "GGGGGG", "#012345", "-00001", "00FF00FF", " 001122").forEach {
            assertNull(it.rgbColor())
        }
        assertEquals("00F8AC","00f8Ac".rgbColor()?.rgb())
        assertEquals(Color.Black,"000000".rgbColor())
        assertEquals(Color.White,"FFFFFF".rgbColor())
    }

    @Test fun everyDocumentTypeHasADistinctDefault() {
        assertEquals(documentTypes.size,documentTypes.map(::documentColor).distinct().size)
        assertEquals(documentColor("其他文件"),documentColor("自行添加的类型"))
    }

    @Test fun textHasContrastAtAllGradientStops() {
        fun check(base: Color) {
            val palette = cardPalette(base)
            val ink = palette.ink.luminance() + .05f
            for (stop in listOf(palette.start,palette.middle,palette.end)) {
                val paper = stop.luminance() + .05f
                assertTrue(maxOf(ink,paper) / minOf(ink,paper) >= 4.5f)
            }
        }
        documentTypes.forEach { check(documentColor(it)) }
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            check(Color(r,g,b))
        }
    }
}
