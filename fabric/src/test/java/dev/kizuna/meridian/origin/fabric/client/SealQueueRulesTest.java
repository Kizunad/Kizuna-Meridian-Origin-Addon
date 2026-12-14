package dev.kizuna.meridian.origin.fabric.client;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 盖印排队：只在盖印那两秒里拦别的附属的界面；平时、原版界面、合上、另一块签筒一概不拦；过了时限就放。 */
public final class SealQueueRulesTest {
    private static final long[] TIMES = {-1, 0, 500, 1999, 2000, 60_000};

    @Test
    public void nothingIsHeldWhenTheLotsAreNotSealing() {
        // 签筒不在盖印时，任何换界面（开别的、开原版、合上、开签筒）都原样走。
        for (long elapsed : TIMES) {
            for (boolean closing : new boolean[] {false, true}) {
                for (boolean vanilla : new boolean[] {false, true}) {
                    for (boolean lots : new boolean[] {false, true}) {
                        assertFalse(SealQueueRules.holds(false, elapsed, closing, vanilla, lots));
                    }
                }
            }
        }
    }

    @Test
    public void onlyAnotherAddonsScreenIsHeldWhileSealing() {
        assertTrue(SealQueueRules.holds(true, 0, false, false, false));
        assertTrue(SealQueueRules.holds(true, 1999, false, false, false));
        assertFalse("合上不拦", SealQueueRules.holds(true, 500, true, false, false));
        assertFalse("原版界面不拦", SealQueueRules.holds(true, 500, false, true, false));
        assertFalse("另一块签筒不拦", SealQueueRules.holds(true, 500, false, false, true));
    }

    @Test
    public void afterTwoSecondsNothingMoreIsHeldAndTheQueueIsReleased() {
        assertFalse(SealQueueRules.holds(true, SealQueueRules.HOLD_MILLIS, false, false, false));
        assertFalse(SealQueueRules.holds(true, -1, false, false, false));
        assertFalse(SealQueueRules.late(0));
        assertFalse(SealQueueRules.late(SealQueueRules.HOLD_MILLIS - 1));
        assertTrue(SealQueueRules.late(SealQueueRules.HOLD_MILLIS));
        assertTrue("没记到盖印开始也当过了时限", SealQueueRules.late(-1));
    }

    @Test
    public void vanillaScreensAreRecognisedByPackage() {
        assertTrue(SealQueueRules.vanilla("net.minecraft.client.gui.screens.DeathScreen"));
        assertTrue(SealQueueRules.vanilla("com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen"));
        assertFalse(SealQueueRules.vanilla("dev.kizuna.meridian.technique.fabric.client.TechniqueScrollScreen"));
    }
}
