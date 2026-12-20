package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
import dev.kizuna.meridian.origin.fabric.client.OriginStage.Phase;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 照玩家的真实流程走「定下」：签筒跟真实时间走（不按格推），四个正式出身挨个点一次——先点会授功法卷的「重生归来」，
 * 再点出身附属以外的三个；每个都是点开、就是它、定下，之后每刻截一帧、记下眼下开着哪块界面，
 * 盖印后接着开的界面像玩家一样按 Esc 合上，然后用调试指令清掉选定、重抽，点下一个。
 * 目录名以 lots-real-flow 开头的那一趟才跑（只留正式出身，四个出身三次重新抽一定抽得到）。
 *
 * <p>每个出身都验：盖印演完（签筒自己走到盖好，或卡到满了时限）才轮到别的界面，最后回到游戏画面、抬头显示恢复、没有剩下的界面。
 * 「重生归来」另验盖印以后功法卷轴屏确实开了（不能被吞）。
 * 四个点完再来一轮：盖印时排进一块界面，不等它开就退出世界，验队列清空、那块界面没有开出来。
 * 帧和逐刻记录存在 origin-screens/&lt;目录名&gt;/flow/&lt;出身&gt;/ 下，
 * 事后按每秒 20 帧拼成视频。</p>
 */
public final class OriginSealFlowClientTest implements ClientModInitializer {
    private static final String SHOTS_NAME = System.getProperty("meridian.origin.shots", "wide");
    /** 挨个点的出身；头一个授功法卷，定下以后要接着开卷轴屏。 */
    private static final List<String> TARGETS = List.of("meridian_humanoid:reborn", "meridian_story:grave_keeper",
            "meridian_story:lone_star", "meridian_story:ordinary");
    private static final String GRANTS_VOLUME = TARGETS.get(0);
    private static final String SCROLL_SCREEN = "TechniqueScrollScreen";
    private static final int READY_TICKS = 60;
    private static final int TIMEOUT_TICKS = 24000;
    /** 点了「就是它」以后停多久再定下，让视频里看得清问的那一句。 */
    private static final int ASK_TICKS = 20;
    /** 定下以后录多少刻再按 Esc；按过以后再看多少刻（期间再冒出来的界面也逐个按 Esc）。 */
    private static final int AFTER_SETTLE_TICKS = 80;
    private static final int AFTER_CLOSE_TICKS = 40;
    /** 退出世界以后看多少刻，确认排着的界面不再冒出来。 */
    private static final int AFTER_LEAVE_TICKS = 40;
    private static final Path ROOT = Path.of("../origin-screens", SHOTS_NAME, "flow");
    private static final Path REPORT = Path.of("../clienttest-results.txt");

    private enum State { WAIT, FIND, REROLL, LOOK, ASK, AFTER_SETTLE, AFTER_CLOSE, LEFT, DONE }

    private State state = State.WAIT;
    private int target;
    private int ticks;
    private int mark;
    private int frame;
    private int batch;
    private OriginLotsScreen lots;
    private boolean recording;
    private int sealTicks;
    /** 签筒让出前台时盖印过了多少毫秒；还没让出是 -1。 */
    private long heldMillis = -1;
    private boolean queuedOpened;
    private final List<String> after = new ArrayList<>();
    private StringBuilder log = new StringBuilder();
    private final StringBuilder notes = new StringBuilder();

    static boolean runs(String shots) {
        return shots.startsWith("lots-real-flow");
    }

    @Override
    public void onInitializeClient() {
        if (runs(SHOTS_NAME)) {
            ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        }
    }

    private Path dir() {
        return ROOT.resolve(TARGETS.get(target).replace(':', '_'));
    }

    private void tick(Minecraft client) {
        ticks++;
        if (state == State.DONE) {
            return;
        }
        if (ticks > TIMEOUT_TICKS) {
            finish("超时，停在 " + round() + " 的 " + state);
            return;
        }
        if (state == State.LEFT) {
            // 已经不在世界里，下面等玩家和服务器的条件不再成立，单独看。
            left(client);
            return;
        }
        if (ticks < READY_TICKS || client.player == null || client.gui.overlay() != null
                || client.getSingleplayerServer() == null) {
            return;
        }
        try {
            step(client);
            if (recording && state != State.DONE) {
                record(client);
            }
        } catch (Exception failure) {
            finish(round() + " 的 " + state + "：" + failure);
        }
    }

    private void step(Minecraft client) throws Exception {
        switch (state) {
            case WAIT -> {
                client.options.pauseOnLostFocus = false;
                client.options.cloudStatus().set(CloudStatus.OFF);
                if (InventoryUiClient.runtime().uiVersion() != UiVersion.MODERN) {
                    InventoryUiClient.runtime().uiVersion(UiVersion.MODERN);
                }
                if (client.gui.screen() instanceof OriginScreen) {
                    client.gui.setScreen(null);
                    client.player.connection.sendCommand("meridian body origin");
                }
                if (client.gui.screen() instanceof OriginLotsScreen open
                        && open.wording() == OriginWording.INSTANCE && !open.offer().getChosen()
                        && open.stage().phase() == Phase.IDLE) {
                    lots = open;
                    if (!leaving()) {
                        Files.createDirectories(dir());
                        recording = true;
                    }
                    state = State.FIND;
                }
            }
            case FIND -> {
                OriginOffer offer = lots.offer();
                for (int index = 0; index < offer.getCardsCount(); index++) {
                    // 最后一轮只看退出世界，抽到哪一支都行。
                    if (leaving() || offer.getCards(index).getId().equals(TARGETS.get(target))) {
                        require(lots.focus(index), "点那支签没提起来");
                        state = State.LOOK;
                        return;
                    }
                }
                require(lots.canReroll(), "重新抽完也没抽到：" + offer);
                batch = offer.getBatch();
                lots.reroll();
                state = State.REROLL;
            }
            case REROLL -> {
                if (lots.stage().phase() == Phase.IDLE && lots.offer().getBatch() != batch) {
                    state = State.FIND;
                }
            }
            case LOOK -> {
                if (lots.paperOpen() && lots.stage().phase() == Phase.CONFIRMING) {
                    lots.ask();
                    require(lots.asked(), "点了「就是它」没有问一遍");
                    mark = ticks;
                    state = State.ASK;
                }
            }
            case ASK -> {
                if (ticks - mark >= ASK_TICKS) {
                    lots.settle();
                    require(lots.stage().phase() == Phase.SEALING, "定下以后没有开始盖印");
                    mark = ticks;
                    if (leaving()) {
                        leave(client);
                        return;
                    }
                    sealTicks = 0;
                    heldMillis = -1;
                    after.clear();
                    state = State.AFTER_SETTLE;
                }
            }
            case AFTER_SETTLE -> {
                Screen open = client.gui.screen();
                if (open == lots) {
                    sealTicks++;
                } else {
                    if (heldMillis < 0) {
                        heldMillis = lots.sealElapsed();
                    }
                    seen(open);
                }
                if (ticks - mark >= AFTER_SETTLE_TICKS) {
                    escape(open);
                    mark = ticks;
                    state = State.AFTER_CLOSE;
                }
            }
            case AFTER_CLOSE -> {
                Screen open = client.gui.screen();
                seen(open);
                escape(open);
                if (ticks - mark >= AFTER_CLOSE_TICKS) {
                    verdict(client);
                }
            }
            default -> throw new IllegalStateException(state.name());
        }
    }

    private String round() {
        return leaving() ? "退出世界那一轮" : TARGETS.get(target);
    }

    private boolean leaving() {
        return target == TARGETS.size();
    }

    private void leave(Minecraft client) {
        client.gui.setScreen(new Screen(Component.literal("排着的界面")) {
            @Override
            protected void init() {
                queuedOpened = true;
            }
        });
        require(client.gui.screen() == lots && SealQueue.size() == 1,
                "盖印时开的界面没有排下：排着 " + SealQueue.size() + " 块");
        // 先换状态再退出：退出途中原版会自己跑几刻。
        state = State.LEFT;
        client.disconnectFromWorld(Component.literal("出身界面客户端测试"));
        mark = ticks;
    }

    private void left(Minecraft client) {
        if (client.level != null || ticks - mark < AFTER_LEAVE_TICKS) {
            return;
        }
        int size = SealQueue.size();
        notes.append("退出世界以后还排着 ").append(size).append(" 块；");
        finish(size != 0 ? "退出世界以后还排着 " + size + " 块界面"
                : queuedOpened ? "退出世界以后，排着的界面还是开了" : null);
    }

    private void seen(Screen open) {
        // 记下盖印以后先后开过哪些界面（同一块只记一次）。
        if (open != null && open != lots) {
            String name = open.getClass().getSimpleName();
            if (after.isEmpty() || !after.get(after.size() - 1).equals(name)) {
                after.add(name);
            }
        }
    }

    private void escape(Screen open) {
        // 像玩家按 Esc：眼下这块出身签筒以外开着的界面都合上，接着摆出来的抽签也一样。
        if (open != null && open != lots) {
            open.onClose();
        }
    }

    private void record(Minecraft client) throws Exception {
        // 每刻一帧，同时记下这一帧开着的界面和签筒走到哪一步。
        Screen open = client.gui.screen();
        log.append(String.format("%04d tick=%d state=%s screen=%s phase=%s%n", frame, ticks, state,
                open == null ? "-" : open.getClass().getSimpleName(), lots == null ? "-" : lots.stage().phase()));
        OriginFrames.capture(client, dir().resolve(String.format("%04d.png", frame)));
        frame++;
    }

    private void verdict(Minecraft client) throws Exception {
        // 被顶掉的签筒停在盖印中途（不再画就不再走）；演完的会走到盖好。
        Files.writeString(dir().resolve("flow.txt"), log.toString());
        String id = TARGETS.get(target);
        Phase sealed = lots.stage().phase();
        String summary = id + "：盖印时签筒在前台 " + sealTicks + " 刻，停在 " + sealed + "，之后开过 "
                + (after.isEmpty() ? "（没有）" : String.join("、", after)) + "；";
        notes.append(summary);
        // 机器太卡、满了时限还没演完的，照规矩放行；没到时限就不在前台的才是被顶掉。
        require(sealed == Phase.DONE || heldMillis >= SealQueueRules.HOLD_MILLIS,
                "盖印没演完就被顶掉（过了 " + heldMillis + " 毫秒）：" + summary);
        require(!id.equals(GRANTS_VOLUME) || !after.isEmpty() && after.get(0).equals(SCROLL_SCREEN),
                "授卷的出身盖印以后没开卷轴屏：" + summary);
        require(client.gui.screen() == null, "按 Esc 以后还开着 " + (client.gui.screen() == null ? ""
                : client.gui.screen().getClass().getSimpleName()) + "：" + summary);
        require(!client.gui.hud.isHidden(), "回到游戏以后抬头显示没有恢复：" + summary);
        target++;
        // 清掉选定、换一轮重抽，签筒重新弹出来，点下一个；四个都点过以后那一轮用来退出世界。
        recording = false;
        frame = 0;
        log = new StringBuilder();
        lots = null;
        var server = client.getSingleplayerServer();
        String name = client.player.getGameProfile().name();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                "meridian debug origin offer " + name));
        state = State.WAIT;
    }

    private static void require(boolean condition, String failure) {
        if (!condition) {
            throw new IllegalStateException(failure);
        }
    }

    private void finish(String failure) {
        state = State.DONE;
        try {
            if (!log.isEmpty() && target < TARGETS.size()) {
                Files.createDirectories(dir());
                Files.writeString(dir().resolve("flow.txt"), log.toString());
            }
            Files.writeString(REPORT, "success=" + (failure == null) + "\nerror=" + failure + "\nnotes=" + notes
                    + "\n");
        } catch (Exception reportFailure) {
            throw new IllegalStateException(reportFailure);
        }
        Minecraft.getInstance().stop();
    }
}
