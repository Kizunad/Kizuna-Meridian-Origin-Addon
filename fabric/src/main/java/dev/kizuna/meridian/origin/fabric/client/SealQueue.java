package dev.kizuna.meridian.origin.fabric.client;

import java.util.ArrayDeque;
import java.util.Deque;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Util;

/**
 * 签筒盖印时别的附属要弹的界面（出身授卷的功法卷轴等）先排在这里，印盖完再开，不把过场顶掉。规矩见 {@link SealQueueRules}。
 *
 * <p>放的路子：签筒印盖完（或玩家按 Esc）合上时换到队头；签筒卡住、被原版界面顶掉时由每刻的检查兜底——
 * 眼下没有界面就放，过了时限连别的界面也顶（死亡界面除外，等复活）。队里几个都放，前一个合上再开下一个。
 * 退出世界时还排着的作废，不带进下一个世界。</p>
 */
public final class SealQueue {
    private static final Deque<Screen> QUEUE = new ArrayDeque<>();
    /** 盖印开始的真实时刻（毫秒）；签筒已经不在时兜底用。没在盖印是 -1。 */
    private static long sealedAt = -1;
    /** 刚由这里放出去的那块：它开着时不拿下一块顶它。 */
    private static Screen released;

    private SealQueue() { }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(SealQueue::tick);
    }

    static void sealStarted() {
        sealedAt = Util.getMillis();
    }

    /** mixin 入口：current 换成 incoming 之前问一句，返回真表示排下了、这次不换。 */
    public static boolean intercept(Screen current, Screen incoming) {
        boolean sealing = current instanceof OriginLotsScreen lots && lots.sealing();
        long elapsed = sealing ? ((OriginLotsScreen) current).sealElapsed() : elapsed();
        if (!SealQueueRules.holds(sealing, elapsed, incoming == null,
                incoming != null && SealQueueRules.vanilla(incoming.getClass().getName()),
                incoming instanceof OriginLotsScreen other && sealing
                        && other.wording() == ((OriginLotsScreen) current).wording())) {
            return false;
        }
        QUEUE.addLast(incoming);
        return true;
    }

    /** 签筒合上时取队头；没有排着的是 null。 */
    static Screen next() {
        released = QUEUE.pollFirst();
        return released;
    }

    static int size() {
        return QUEUE.size();
    }

    private static long elapsed() {
        return sealedAt < 0 ? -1 : Util.getMillis() - sealedAt;
    }

    private static void clear() {
        QUEUE.clear();
        sealedAt = -1;
        released = null;
    }

    private static void tick(Minecraft client) {
        if (client.level == null) {
            // 在每刻里看有没有世界，不挂断线回调：回调可能在网络线程上来，转回客户端线程的活会被原版断线时一并丢掉。
            clear();
            return;
        }
        if (QUEUE.isEmpty() || client.player == null) {
            return;
        }
        Screen open = client.gui.screen();
        if (open instanceof OriginLotsScreen lots && lots.sealing()) {
            // 签筒还开着时按它自己的时钟算时限（跟真实时间走时就是真实时间；测试按格推时按推过的算）。
            if (SealQueueRules.late(lots.sealElapsed())) {
                // 签筒没在时限里走完：替它合上，合上时换到队头。
                lots.onClose();
            }
            return;
        }
        boolean late = SealQueueRules.late(elapsed());
        if (open == null || late && open != released && !(open instanceof DeathScreen)
                && !(open instanceof OriginLotsScreen)) {
            client.gui.setScreen(next());
        }
    }
}
