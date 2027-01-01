package com.localvault.ui

import androidx.compose.ui.unit.dp
import com.localvault.data.local.WalletRow
import com.localvault.data.repository.latestPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class Build24ControlsTest {
    @Test fun consecutiveTogglesReadTheLastCommittedRow() = runTest {
        var row: WalletRow? = null
        // Simulate two serialized transactions before Compose receives either change.
        for (key in listOf("hidden","reduced")) {
            row = latestPreferences({ id -> assertEquals("prefs",id); row }) { current ->
                val body = current.content.removeSuffix("}")
                current.copy(content = body + (if (body == "{") "" else ",") + "\"$key\":true}")
            }
        }
        assertEquals("{\"hidden\":true,\"reduced\":true}",row?.content)
    }

    @Test fun defaultBackgroundKeepsExplicitInk() {
        for (ink in CardInk.entries) {
            val reset = CardColorDraft("112233",ink).resetBackground()
            assertNull(reset.background)
            assertEquals(ink,reset.ink)
        }
    }

    @Test fun invalidHexCannotSilentlyBecomeAValidColor() {
        assertEquals("12ABCF",hexEdit("#12abCf"))
        assertNull(hexIssue(hexEdit("#12abCf")))
        for (raw in listOf("1#23456","##123456","12G456","1234567","123456789","1")) {
            val edit = hexEdit(raw)
            assertNotNull(raw,hexIssue(edit))
            assertNull(edit.rgbColor())
        }
    }

    @Test fun segmentTouchTargetIsAtLeast48Dp() {
        assertTrue(segmentMinHeight >= 48.dp)
    }

    @Test fun segmentTicksOnlyInAttachedResumedWindow() {
        for (sdk in listOf(28,35)) {
            assertEquals(Cue.TAB.effect(sdk),segmentTick(true,true,true,sdk))
            assertNull(segmentTick(false,true,true,sdk))
            assertNull(segmentTick(true,false,true,sdk))
            assertNull(segmentTick(true,true,false,sdk))
        }
    }
}
