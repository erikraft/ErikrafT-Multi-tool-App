package com.erikraft.tool

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicThemeTrackTest {
    @Test
    fun mainTrackUsesTheMainThemeAsset() {
        assertEquals(
            "music_theme_main_erikraft_multi-tool.mp3",
            MusicThemeTrack.assetName(MusicThemeTrack.MAIN),
        )
    }

    @Test
    fun classicTrackUsesTheClassicThemeAsset() {
        assertEquals(
            "music_theme_erikraft_multi-tool.mp3",
            MusicThemeTrack.assetName(MusicThemeTrack.CLASSIC),
        )
    }

    @Test
    fun unknownTrackFallsBackToTheMainTheme() {
        assertEquals(
            "music_theme_main_erikraft_multi-tool.mp3",
            MusicThemeTrack.assetName("unknown"),
        )
    }
}
