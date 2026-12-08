package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.fabric.client.OriginLotsLayout.Rect;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 签筒版出身界面的摆法：常见窗口下签筒、签、纸、底栏互不压着，窗口窄了不画签筒，签多了叠着摆、纸不被挤没。 */
public final class OriginLotsLayoutTest {
    private static final int CARDS = 3;
    /** 1920×1080 界面缩放 4、1280×720 界面缩放 3、游戏允许的最小界面。 */
    private static final int[][] WINDOWS = {{480, 270}, {427, 240}, {320, 240}};
    private static final int MIN_PAPER_WIDTH = 190;

    @Test
    public void everythingStaysOnScreenAndNothingCoversAnythingElse() {
        // 三种窗口下：签都在屏幕里、提起来也不出上边；纸在签右边、底栏上面；按钮在底栏里。
        for (int[] window : WINDOWS) {
            var layout = OriginLotsLayout.of(window[0], window[1], CARDS);
            Rect screen = new Rect(0, 0, window[0], window[1]);
            for (int index = 0; index < CARDS; index++) {
                Rect slip = layout.slip(index);
                assertTrue(inside(slip, screen));
                assertTrue(slip.y() - OriginLotsLayout.SLIP_LIFT >= 0);
                assertFalse(slip.overlaps(layout.paper()));
                assertFalse(slip.overlaps(layout.footer()));
            }
            assertEquals(OriginLotsLayout.SLIP_WIDTH + OriginLotsLayout.SLIP_GAP, layout.slipPitch());
            assertTrue(inside(layout.paper(), screen));
            assertFalse(layout.paper().overlaps(layout.footer()));
            assertTrue(layout.paper().width() >= MIN_PAPER_WIDTH);
            assertTrue(inside(layout.inner(), layout.paper()));
            assertTrue(inside(layout.rerollButton(), layout.footer()));
            assertTrue(inside(layout.closeButton(), layout.footer()));
            assertFalse(layout.rerollButton().overlaps(layout.closeButton()));
        }
    }

    @Test
    public void theTubeIsDrawnOnlyWhenTheWindowIsWideEnough() {
        // 宽窗口：签筒在左下、签在筒右边、「重新抽」在筒正下方。窄窗口：没有签筒，签靠左。
        var wide = OriginLotsLayout.of(480, 270, CARDS);
        assertTrue(wide.hasTube());
        assertTrue(wide.tube().right() < wide.slip(0).x());
        assertFalse(wide.tube().overlaps(wide.footer()));
        assertTrue(wide.rerollButton().x() >= wide.tube().x() && wide.rerollButton().right() <= wide.tube().right());
        var narrow = OriginLotsLayout.of(320, 240, CARDS);
        assertFalse(narrow.hasTube());
        assertTrue(narrow.slip(0).x() < wide.slip(0).x());
    }

    @Test
    public void manySlipsOverlapSoThePaperKeepsItsWidth() {
        // 一次抽八支：签叠着摆，仍然从左到右排开，纸还是够宽。只剩一支（选过以后）时纸更宽。
        var crowded = OriginLotsLayout.of(427, 240, 8);
        assertTrue(crowded.slipPitch() < OriginLotsLayout.SLIP_WIDTH);
        assertTrue(crowded.slip(7).x() > crowded.slip(6).x());
        assertTrue(crowded.paper().width() >= MIN_PAPER_WIDTH);
        assertFalse(crowded.slip(7).overlaps(crowded.paper()));
        var single = OriginLotsLayout.of(427, 240, 1);
        assertTrue(single.paper().width() > OriginLotsLayout.of(427, 240, CARDS).paper().width());
    }

    @Test
    public void rectanglesKnowWhatTheyContain() {
        // 左上角算在里面，右下角那条边不算；挨着不算压着。
        Rect box = new Rect(10, 20, 30, 40);
        assertTrue(box.contains(10, 20));
        assertFalse(box.contains(40, 20));
        assertFalse(box.contains(10, 60));
        assertFalse(box.overlaps(new Rect(40, 20, 5, 5)));
        assertTrue(box.overlaps(new Rect(39, 59, 5, 5)));
    }

    private static boolean inside(Rect inner, Rect outer) {
        return inner.x() >= outer.x() && inner.y() >= outer.y() && inner.right() <= outer.right()
                && inner.bottom() <= outer.bottom();
    }
}
