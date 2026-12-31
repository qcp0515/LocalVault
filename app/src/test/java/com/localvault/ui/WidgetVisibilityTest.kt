package com.localvault.ui

import androidx.compose.ui.graphics.Color
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WidgetVisibilityTest {
    private val catalog = Catalog(listOf(
        Service("music","音乐","",Color.Blue,asset="brands/music.webp"),
        Service("custom","私人图片","",Color.Blue,file="attachment")
    ))
    private fun event(icon:String="music") = SubEvent("1",
        Sub(title="音乐会员包🎧特别长的名字",icon=icon),LocalDate.of(2027,1,1),
        EventType.EXPECTED,"预计续费","CNY",BigDecimal.TEN)

    @Test fun defaultsAndPreviousCombinedSetting() {
        assertEquals(WidgetVisibility(false,false,false),WidgetVisibility())
        assertEquals(WidgetVisibility(true,true,false),WidgetVisibility(names=true))
    }

    @Test fun eachDetailIsIndependent() {
        val flags=listOf(false,true)
        for (names in flags) for (icons in flags) for (amounts in flags) {
            val item=WidgetVisibility(names,icons,amounts).item(event(),catalog)
            assertEquals(if(names) "音乐会员包🎧…" else "",item.name)
            assertEquals(if(icons) "brands/music.webp" else null,item.asset)
            assertEquals(if(amounts) "¥10.00" else "",item.price)
            assertEquals("预计续费",item.kind)
        }
    }

    @Test fun personalImagesAndOptedOutIconsAreNotExported() {
        for (icon in listOf("custom","-","pkg:example.local")) {
            val item=WidgetVisibility(icons=true).item(event(icon),catalog)
            assertNull(item.asset)
            assertTrue(item.name.isEmpty())
        }
    }
}
