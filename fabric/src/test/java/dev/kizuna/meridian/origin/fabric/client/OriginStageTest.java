package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.fabric.client.OriginStage.Phase;
import dev.kizuna.meridian.origin.fabric.client.OriginStage.Timing;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** 出身界面的过场：发牌错开、过场中点不动、重新抽只发得出一次、新候选早到晚到都接得上、定下以后不回头。 */
public final class OriginStageTest {
    private static final Timing TIMING = new Timing(200 /* deal */, 100 /* stagger */, 150 /* focus */,
            120 /* clear */, 300 /* seal */);
    private static final int CARDS = 3;
    private static final float EXACT = 0.0001f;

    @Test
    public void cardsAreDealtOneAfterAnotherAndNothingIsClickableUntilTheyLand() {
        // 三张牌各动 200 毫秒、前后错开 100：第 150 毫秒时头一张过了大半、第二张刚动、第三张还没上来。
        var stage = new OriginStage(TIMING, CARDS);
        assertEquals(Phase.DEALING, stage.phase());
        stage.advance(150);
        assertEquals(0.75f, stage.card(0), EXACT);
        assertEquals(0.25f, stage.card(1), EXACT);
        assertEquals(0f, stage.card(2), EXACT);
        assertFalse(stage.interactive());
        assertFalse(stage.focus(0));
        assertFalse(stage.reroll());
        // 发完总共 200 + 2×100 毫秒；之后三张都摆好，可以点了。
        stage.advance(249);
        assertEquals(Phase.DEALING, stage.phase());
        stage.advance(1);
        assertEquals(Phase.IDLE, stage.phase());
        assertTrue(stage.interactive());
        assertEquals(1f, stage.card(2), EXACT);
        assertEquals(1f, stage.progress(), EXACT);
    }

    @Test
    public void clickingDuringTheDealSkipsStraightToTheTable() {
        // 发牌中途点一下直接摆好；摆好以后再点不算跳过。
        var stage = new OriginStage(TIMING, CARDS);
        stage.advance(50);
        assertTrue(stage.skip());
        assertEquals(Phase.IDLE, stage.phase());
        assertEquals(1f, stage.card(2), EXACT);
        assertFalse(stage.skip());
    }

    @Test
    public void lookingCloserThenThinkingAgainReturnsToTheTable() {
        // 点一张：移到跟前的过程中点不动，到了才能定下或再想想；再想想放回去以后又能挑别的。
        var stage = dealt();
        assertFalse(stage.focus(CARDS));
        assertFalse(stage.focus(-1));
        assertTrue(stage.focus(1));
        assertEquals(1, stage.focused());
        assertFalse(stage.interactive());
        assertFalse(stage.confirm());
        assertFalse(stage.unfocus());
        stage.advance(75);
        assertEquals(0.5f, stage.progress(), EXACT);
        stage.advance(75);
        assertEquals(Phase.CONFIRMING, stage.phase());
        assertTrue(stage.interactive());
        assertFalse(stage.focus(1));
        assertTrue(stage.unfocus());
        assertEquals(1, stage.focused());
        stage.advance(150);
        assertEquals(Phase.IDLE, stage.phase());
        assertEquals(-1, stage.focused());
        assertTrue(stage.focus(2));
    }

    @Test
    public void anotherCardCanBeBroughtCloserWithoutPuttingTheFirstBack() {
        // 一张在跟前时点另一张：直接换成那一张，移过来的途中照样点不动；点跟前这一张自己不算。
        var stage = dealt();
        stage.focus(0);
        stage.advance(150);
        assertTrue(stage.focus(2));
        assertEquals(Phase.FOCUSING, stage.phase());
        assertEquals(2, stage.focused());
        assertFalse(stage.focus(1));
        stage.advance(150);
        assertEquals(Phase.CONFIRMING, stage.phase());
        assertFalse(stage.focus(2));
    }

    @Test
    public void rerollWithACardUpCloseTakesThatCardAwayToo() {
        // 一张在跟前时也能重新抽：跟前那张作废，一起收走。
        var stage = dealt();
        stage.focus(1);
        stage.advance(150);
        assertTrue(stage.reroll());
        assertEquals(Phase.CLEARING, stage.phase());
        assertEquals(-1, stage.focused());
        assertFalse(stage.reroll());
    }

    @Test
    public void rerollIsSentOnceAndWaitsForTheNewBatch() {
        // 重新抽只有头一下算数；牌一张张收走，收完新候选还没到就空着等，到了马上发新的。
        var stage = dealt();
        assertTrue(stage.reroll());
        assertFalse(stage.reroll());
        stage.advance(60);
        assertEquals(0.5f, stage.card(0), EXACT);
        assertEquals(1f, stage.card(1), EXACT);
        assertFalse(stage.interactive());
        stage.advance(260);
        assertEquals(Phase.AWAITING, stage.phase());
        assertEquals(0f, stage.card(0), EXACT);
        assertFalse(stage.reroll());
        assertFalse(stage.focus(0));
        stage.advance(5000);
        assertEquals(Phase.AWAITING, stage.phase());
        stage.offered(CARDS);
        assertEquals(Phase.DEALING, stage.phase());
        assertEquals(0f, stage.card(0), EXACT);
        stage.advance(400);
        assertEquals(Phase.IDLE, stage.phase());
        assertTrue(stage.reroll());
    }

    @Test
    public void aBatchThatArrivesWhileCardsAreLeavingIsDealtAfterTheyAreGone() {
        // 新候选在收牌途中就到了：先把旧的收完，再发新的，张数照新的来。
        var stage = dealt();
        assertTrue(stage.reroll());
        stage.advance(60);
        stage.offered(2);
        assertEquals(Phase.CLEARING, stage.phase());
        stage.advance(260);
        assertEquals(Phase.DEALING, stage.phase());
        stage.advance(300);
        assertEquals(Phase.IDLE, stage.phase());
        assertFalse(stage.focus(2));
        assertTrue(stage.focus(1));
    }

    @Test
    public void aBatchThatArrivesUnaskedIsDealtFromScratch() {
        // 没点重新抽、候选自己来了（玩家用指令重开）：从头发，跟前那张作废。
        var stage = dealt();
        stage.focus(0);
        stage.advance(150);
        stage.offered(CARDS);
        assertEquals(Phase.DEALING, stage.phase());
        assertEquals(-1, stage.focused());
    }

    @Test
    public void settlingSealsOnceAndNothingElseHappensAfterwards() {
        // 定下只有头一下算数；盖印期间和盖完以后，再想想、重新抽、迟到的候选都不理。
        var stage = dealt();
        stage.focus(2);
        stage.advance(150);
        assertTrue(stage.confirm());
        assertFalse(stage.confirm());
        assertFalse(stage.unfocus());
        assertFalse(stage.reroll());
        stage.offered(CARDS);
        assertEquals(Phase.SEALING, stage.phase());
        assertEquals(2, stage.focused());
        stage.advance(299);
        assertEquals(Phase.SEALING, stage.phase());
        stage.advance(1);
        assertEquals(Phase.DONE, stage.phase());
        stage.offered(CARDS);
        stage.advance(1000);
        assertEquals(Phase.DONE, stage.phase());
        assertEquals(2, stage.focused());
        assertFalse(stage.interactive());
    }

    @Test
    public void easingStaysWithinBoundsAndBadTimingsAreRejected() {
        // 两条缓动曲线首尾是 0 和 1、中途单调；时长写成零或负数直接拒绝。
        for (int step = 0; step < 100; step++) {
            float now = step / 100f;
            float next = (step + 1) / 100f;
            assertTrue(OriginStage.easeOut(now) <= OriginStage.easeOut(next));
            assertTrue(OriginStage.easeInOut(now) <= OriginStage.easeInOut(next));
        }
        assertEquals(0f, OriginStage.easeOut(-1), EXACT);
        assertEquals(1f, OriginStage.easeOut(2), EXACT);
        assertEquals(0.5f, OriginStage.easeInOut(0.5f), EXACT);
        assertThrows(IllegalArgumentException.class, () -> new Timing(0, 0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new Timing(1, -1, 1, 1, 1));
    }

    private static OriginStage dealt() {
        // 牌已经发完、等玩家挑的台面。
        var stage = new OriginStage(TIMING, CARDS);
        stage.advance(400);
        assertEquals(Phase.IDLE, stage.phase());
        return stage;
    }
}
