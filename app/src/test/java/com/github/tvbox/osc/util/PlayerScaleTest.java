package com.github.tvbox.osc.util;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static xyz.doikki.videoplayer.player.VideoView.SCREEN_SCALE_CENTER_CROP;
import static xyz.doikki.videoplayer.player.VideoView.SCREEN_SCALE_DEFAULT;

public class PlayerScaleTest {
    @Test public void legacySettingsOnlySelectFitOrCrop() {
        for (int stored : new int[]{Integer.MIN_VALUE, -1, 0, 1, 2, 3, 4, 5, 6, Integer.MAX_VALUE}) {
            int expected = stored == 5 ? SCREEN_SCALE_CENTER_CROP : SCREEN_SCALE_DEFAULT;
            assertEquals(expected, PlayerHelper.normalizeScaleType(stored));
            assertEquals(expected, PlayerHelper.toggleScaleType(PlayerHelper.toggleScaleType(stored)));
        }
        assertEquals(SCREEN_SCALE_CENTER_CROP, PlayerHelper.toggleScaleType(SCREEN_SCALE_DEFAULT));
        assertEquals(SCREEN_SCALE_DEFAULT, PlayerHelper.toggleScaleType(SCREEN_SCALE_CENTER_CROP));
    }
}
