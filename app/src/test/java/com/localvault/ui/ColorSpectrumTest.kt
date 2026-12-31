package com.localvault.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorSpectrumTest {
    @Test fun swatchesRgbAndHexEnterThePlaneWithoutChangingTheSavedColor() {
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            val rgb = Color(r,g,b)
            assertEquals(rgb, PickerHsv.from(rgb).color)
        }
        val previous = PickerHsv.from(Color.Blue)
        for (hex in listOf("010002","FF0001","00FEFF","808081","FFFFFF","000000","3962BD")) {
            assertEquals(hex,previous.matching(requireNotNull(hex.rgbColor())).color.rgb())
        }
    }

    @Test fun railFollowsTheReferenceOrderAndClampsBothEnds() {
        val initial = PickerHsv.from(Color.Red)
        val stops = listOf(Color.Red,Color.Magenta,Color.Blue,Color.Cyan,Color.Green,Color.Yellow,Color.Red)
        stops.forEachIndexed { index, color -> assertEquals(color,initial.onRail(index / 6f).color) }
        assertEquals(360f,initial.onRail(-1f).hue,0f)
        assertEquals(0f,initial.onRail(2f).hue,0f)
    }

    @Test fun cornersAreReachableAndDraggingOutsideThePlaneClampsToTheEdge() {
        val initial = PickerHsv.from(Color.Blue)
        assertEquals(Color.White,initial.onPlane(-1f,-1f).color)
        assertEquals(Color.Blue,initial.onPlane(2f,0f).color)
        assertEquals(Color.Black,initial.onPlane(0f,1f).color)
        assertEquals(Color.Black,initial.onPlane(1f,2f).color)
    }

    @Test fun cursorRetainsHueAndSaturationEvenWhenRgbIsAmbiguous() {
        val dark = PickerHsv.from(Color.Blue).onPlane(.85f,1f)
        assertEquals(dark,dark.matching(Color.Black))
        val white = dark.matching(Color.White)
        assertEquals(Color.Blue,white.onPlane(1f,0f).color)
        val redAtTop = white.onRail(0f)
        assertEquals(redAtTop,redAtTop.matching(Color.White))
        val nearBlack = redAtTop.onPlane(.3f,.9998f)
        assertEquals(Color.Black,nearBlack.color)
        assertEquals(nearBlack,nearBlack.matching(nearBlack.color))
    }
}
