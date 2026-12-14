package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
import dev.kizuna.meridian.origin.fabric.Origin;
import dev.kizuna.meridian.origin.fabric.Origins;
import dev.kizuna.meridian.origin.fabric.client.OriginStage.Phase;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.Identifier;

/**
 * 真客户端里走一遍新版（签筒抽签）选出身，截图目录名以 lots 开头的那几趟才跑：
 * 发签、点一支看签文、换看另一支、放回去、重新抽（连点两下只算一次）、再点一支、「就是它」问一遍、定下盖印，
 * 然后用 /meridian body origin 再打开，只剩选定那一支、只能看。
 *
 * <p>过场不跟真实时间走：每推 1/30 秒截一帧，存到 frames/&lt;段名&gt;/，事后拼成视频看；几个停下来的画面另存一张。
 * 目录名以 lots-real 开头的那一趟只留正式的出身（样例出身在配置里停用），用来看画像和一句来历，
 * 并且核对池子里正好比一批多一个时，重新抽一定把没露面的那个换上来。</p>
 */
public final class OriginLotsClientTest implements ClientModInitializer {
    private static final int READY_TICKS = 60;
    /** 整趟的时限。要截一百八十多帧，机器同时跑着别的整仓测试时一趟能拖到六分钟，6000 刻不够（12-07 实测超时过一次）。 */
    private static final int TIMEOUT_TICKS = 18000;
    private static final int OFFERED = 3;
    private static final int REROLLS = 3;
    /** 一帧推多少毫秒：事后按每秒 30 帧拼。 */
    private static final int FRAME_MILLIS = 33;
    private static final int MAX_CLIP_FRAMES = 400;
    /** 盖印至少要录到的帧数：整段 900 毫秒按 33 毫秒一帧约 27 帧，留两帧余量。只录到一两帧就是被别的界面顶掉了。 */
    private static final int SEAL_FRAMES = OriginLotsScreen.TIMING.seal() / FRAME_MILLIS - 2;
    /** 盖完印以后等排着的界面打开、合上回到游戏，最多等这么多刻。 */
    private static final int SETTLE_TICKS = 100;
    private static final String SHOTS_NAME = System.getProperty("meridian.origin.shots", "wide");
    private static final boolean REAL_ONLY = SHOTS_NAME.startsWith("lots-real");
    /** 最后定下的出身：两种池子里都有它，而且它授功法卷，定下以后要接着开卷轴屏（盖印不能被顶掉，卷轴也不能被吞）。 */
    private static final String SETTLED = "meridian_humanoid:reborn";
    private static final String SCROLL_SCREEN = "TechniqueScrollScreen";
    private static final Path SHOTS = Path.of("../origin-screens", SHOTS_NAME);
    private static final Path REPORT = Path.of("../clienttest-results.txt");
    private final List<Step> script = new ArrayList<>();
    private Mode mode = Mode.SCRIPT;
    private int ticks;
    private int position;
    private OriginLotsScreen screen;
    private boolean reasked;
    /** 正在录的一段：名字、录到什么时候、之后再停几帧、已经录了几帧、推完一格时界面画到第几帧。 */
    private String clip;
    private BooleanSupplier clipDone;
    private int clipHold;
    private int clipFrames;
    private int frameMark;
    private Set<String> before = Set.of();
    private String picked;
    private int sealedAt;
    private String opened = "";
    private final StringBuilder notes = new StringBuilder();

    /** 剧本里的一步：返回真表示这一步做完了，下一刻做下一步；返回假表示下一刻再来。 */
    private interface Step {
        boolean run(Minecraft client) throws Exception;
    }

    private enum Mode { SCRIPT, STEPPED, CAPTURING, CAPTURED, DONE }

    @Override
    public void onInitializeClient() {
        // 截图在客户端刻末尾发起主帧缓冲拷贝，此时其中是上一帧完整画面；所以推完一格要等界面重画过再截。
        if (!SHOTS_NAME.startsWith("lots") || OriginSealFlowClientTest.runs(SHOTS_NAME)) {
            return;
        }
        script.add(this::awaitOffer);
        script.add(clip("1-deal", () -> screen.stage().phase() == Phase.IDLE, 8));
        script.add(this::checkDealt);
        script.add(still("1-dealt.png"));
        script.add(act(() -> require(screen.focus(1), "点第二支签没提起来")));
        script.add(clip("2-look", () -> screen.paperOpen() && screen.stage().phase() == Phase.CONFIRMING, 12));
        script.add(this::checkOpen);
        script.add(still("2-open.png"));
        script.add(act(() -> require(screen.focus(2), "提着一支时点另一支没换过去")));
        script.add(clip("3-switch", () -> screen.paperOpen() && screen.stage().phase() == Phase.CONFIRMING, 10));
        script.add(still("2-open-third.png"));
        script.add(act(() -> require(screen.focus(0), "提着第三支时点第一支没换过去")));
        script.add(clip("3b-switch-first", () -> screen.paperOpen() && screen.stage().phase() == Phase.CONFIRMING,
                10));
        script.add(still("2-open-first.png"));
        script.add(act(() -> require(screen.unfocus(), "再点提着的那支没放回去")));
        script.add(clip("4-put-back", () -> screen.stage().phase() == Phase.IDLE, 8));
        script.add(this::drawAgain);
        script.add(clip("5-draw-again", () -> screen.stage().phase() == Phase.IDLE && screen.offer().getBatch() == 1,
                10));
        script.add(this::checkDrawnAgain);
        script.add(still("3-drawn-again.png"));
        script.add(act(() -> require(screen.focus(newcomer()), "重新抽以后点新换来的那支签没提起来")));
        script.add(clip("6-look-again", () -> screen.paperOpen() && screen.stage().phase() == Phase.CONFIRMING, 4));
        script.add(this::toSettled);
        script.add(clip("6b-look-settled", () -> screen.paperOpen() && screen.stage().phase() == Phase.CONFIRMING,
                4));
        script.add(this::ask);
        script.add(clip("7-ask", () -> true, 10));
        script.add(still("4-asked.png"));
        script.add(this::settle);
        script.add(clip("8-seal", () -> screen.stage().phase() == Phase.DONE, 0));
        script.add(this::checkSealed);
        script.add(this::dismissQueued);
        script.add(this::reopen);
        script.add(this::awaitReopened);
        script.add(clip("9-chosen", () -> screen.paperOpen(), 10));
        script.add(this::checkChosen);
        script.add(still("5-chosen.png"));
        script.add(this::leave);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft client) {
        ticks++;
        if (mode == Mode.DONE || mode == Mode.CAPTURING) {
            return;
        }
        if (ticks > TIMEOUT_TICKS) {
            finish("超时，停在第 " + position + " 步" + (clip == null ? "" : "（" + clip + "）"));
            return;
        }
        // 26.2 的加载遮罩挂在 client.gui 上。
        if (ticks < READY_TICKS || client.player == null || client.gui.overlay() != null
                || client.getSingleplayerServer() == null) {
            return;
        }
        client.gui.toastManager().clear();
        try {
            switch (mode) {
                case SCRIPT -> script(client);
                case STEPPED -> afterStep(client);
                case CAPTURED -> afterCapture();
                default -> throw new IllegalStateException(mode.name());
            }
        } catch (Exception failure) {
            finish("第 " + position + " 步" + (clip == null ? "" : "（" + clip + "）") + "：" + failure);
        }
    }

    private void script(Minecraft client) throws Exception {
        // 一刻做一步；做完最后一步就收场。
        if (position == script.size()) {
            finish(null);
        } else if (script.get(position).run(client)) {
            position++;
        }
    }

    private Step act(Runnable action) {
        return client -> {
            action.run();
            return true;
        };
    }

    private Step clip(String name, BooleanSupplier done, int hold) {
        // 录一段：每推一格截一帧，录到 done 为真，再多录 hold 帧。
        return client -> {
            if (clip == null) {
                clip = name;
                clipDone = done;
                clipHold = hold;
                clipFrames = 0;
                Files.createDirectories(SHOTS.resolve("frames").resolve(name));
                advance();
                return false;
            }
            // 录完以后回到剧本，这一步算做完。
            clip = null;
            return true;
        };
    }

    private Step still(String name) {
        // 停着的画面另存一张；界面没动，直接截。
        return client -> {
            capture(client, SHOTS.resolve(name), Mode.SCRIPT);
            position++;
            return false;
        };
    }

    private void advance() {
        // 推一格，记下这时界面画到第几帧。
        screen.step(FRAME_MILLIS);
        frameMark = screen.frames();
        mode = Mode.STEPPED;
    }

    private void afterStep(Minecraft client) {
        // 界面在这一格之后完整画过一帧才截。盖完印界面自己合上了，那一段就到此为止。
        if (client.gui.screen() != screen) {
            mode = Mode.SCRIPT;
        } else if (screen.frames() >= frameMark + 2) {
            capture(client, SHOTS.resolve("frames").resolve(clip).resolve(String.format("%04d.png", clipFrames)),
                    Mode.CAPTURED);
            clipFrames++;
        }
    }

    private void afterCapture() {
        // 截完一帧：到头了就回剧本，没到头再推一格。
        if (clipFrames > MAX_CLIP_FRAMES) {
            throw new IllegalStateException("录了 " + clipFrames + " 帧还没等到这一段演完，停在 "
                    + screen.stage().phase());
        }
        if (clipDone.getAsBoolean()) {
            if (clipHold == 0) {
                mode = Mode.SCRIPT;
                return;
            }
            clipHold--;
        }
        advance();
    }

    private boolean awaitOffer(Minecraft client) {
        // 进服后服务端等身体建好就发候选，界面自己弹出来。眼下不是新版界面的话切到新版、让服务端再发一遍。
        client.options.pauseOnLostFocus = false;
        client.options.cloudStatus().set(CloudStatus.OFF);
        if (InventoryUiClient.runtime().uiVersion() != UiVersion.MODERN) {
            InventoryUiClient.runtime().uiVersion(UiVersion.MODERN);
        }
        if (!(client.gui.screen() instanceof OriginLotsScreen open)) {
            if (client.gui.screen() instanceof OriginScreen && !reasked) {
                reasked = true;
                client.gui.setScreen(null);
                client.player.connection.sendCommand("meridian body origin");
            }
            return false;
        }
        OriginOffer offer = open.offer();
        if (offer.getCardsCount() != OFFERED || offer.getChosen() || offer.getBatch() != 0
                || offer.getRerollsLeft() != REROLLS) {
            throw new IllegalStateException("弹出的不是三支可选、还能重新抽三次的头一批：" + offer);
        }
        if (!client.gui.hud.isHidden()) {
            throw new IllegalStateException("界面开着时抬头显示没有收起来，聊天提示会透出来");
        }
        screen = open;
        screen.manual();
        return true;
    }

    private boolean checkDealt(Minecraft client) {
        // 签发完：三支都立着，纸还没摊开，「重新抽」按得动。
        require(!screen.paperOpen() && screen.canReroll(), "签发完以后纸不该摊着，「重新抽」应当按得动");
        var layout = screen.layout();
        for (int index = 0; index < OFFERED; index++) {
            require(screen.stage().card(index) >= 1 && !layout.slip(index).overlaps(layout.paper()),
                    "第 " + (index + 1) + " 支签没立好或压着纸");
        }
        return true;
    }

    private boolean checkOpen(Minecraft client) {
        // 签文摊开：没在问、能重新抽；记下签文有没有比纸长（长了滚轮能滚，不算错）。
        require(!screen.asked() && screen.canReroll(), "刚摊开签文时不该已经在问定不定");
        notes.append("第二支签文超出纸 ").append(screen.overflow()).append(" 像素；");
        return true;
    }

    private boolean drawAgain(Minecraft client) {
        // 连点两下「重新抽」：只发一次，过场里按钮按不动。
        before = ids(screen.offer());
        screen.reroll();
        screen.reroll();
        require(!screen.canReroll(), "点了「重新抽」以后按钮还按得动");
        return true;
    }

    private boolean checkDrawnAgain(Minecraft client) {
        // 换来的是下一批：仍是三支、不是原样那三支、剩余次数少一（连点没有多扣）。
        OriginOffer offer = screen.offer();
        Set<String> fresh = ids(offer);
        require(offer.getCardsCount() == OFFERED && fresh.size() == OFFERED && !fresh.equals(before)
                && offer.getRerollsLeft() == REROLLS - 1, "重新抽换来的一批不对：" + fresh + "，上一批 " + before
                + "，还能抽 " + offer.getRerollsLeft());
        {
            // 两种池子都正好四个：上一批没露面的那一个一定在新一批里，新一批只留下上一批的两个。
            long kept = fresh.stream().filter(before::contains).count();
            require(kept == OFFERED - 1, "四个出身时重新抽没把没露面的那个换上来：" + before + " -> " + fresh);
        }
        return true;
    }

    private int newcomer() {
        // 新一批里头一支上一批没有的签：头一批三支都摊开看过，再看它，四个出身时每幅画像就都截到了。
        OriginOffer offer = screen.offer();
        for (int index = 0; index < offer.getCardsCount(); index++) {
            if (!before.contains(offer.getCards(index).getId())) {
                return index;
            }
        }
        throw new IllegalStateException("重新抽换来的一批里没有新的签：" + ids(offer));
    }

    private boolean toSettled(Minecraft client) {
        // 换到要定下的那支：这批里有就直接点它；没有就放回去、再抽一次（四个出身时一定换上来），再点它。
        int index = index(screen.offer(), SETTLED);
        Phase phase = screen.stage().phase();
        if (index >= 0 && phase != Phase.IDLE && phase != Phase.CONFIRMING) {
            // 新一批还在发：等签立好再点。
            screen.step(FRAME_MILLIS);
            return false;
        }
        if (index >= 0) {
            if (screen.stage().focused() != index) {
                require(screen.focus(index), "点「重生归来」那支签没提起来");
            }
            return true;
        }
        if (screen.stage().phase() == Phase.CONFIRMING) {
            require(screen.unfocus(), "放回提着的签没成");
        } else if (screen.stage().phase() == Phase.IDLE && screen.canReroll()) {
            screen.reroll();
        }
        screen.step(FRAME_MILLIS);
        return false;
    }

    private static int index(OriginOffer offer, String id) {
        for (int index = 0; index < offer.getCardsCount(); index++) {
            if (offer.getCards(index).getId().equals(id)) {
                return index;
            }
        }
        return -1;
    }

    private boolean ask(Minecraft client) {
        // 就是它：先问一遍，问着的时候不能重新抽、不能换签。
        screen.ask();
        require(screen.asked() && !screen.canReroll() && !screen.focus(1), "点了「就是它」以后应当先问一遍");
        return true;
    }

    private boolean settle(Minecraft client) {
        // 定下：选定包发给服务端，开始盖印。
        picked = screen.offer().getCards(screen.stage().focused()).getId();
        screen.settle();
        require(screen.stage().phase() == Phase.SEALING, "定下以后没有开始盖印");
        return true;
    }

    private boolean checkSealed(Minecraft client) {
        // 盖印要演完：录满一整段、签筒走到盖好那一步（之后它自己合上，所以不看眼下开着什么）。
        require(clipFrames >= SEAL_FRAMES && screen.stage().phase() == Phase.DONE,
                "盖印只录到 " + clipFrames + " 帧（至少 " + SEAL_FRAMES + "），录完时开着的是 "
                        + name(client.gui.screen()));
        sealedAt = ticks;
        return true;
    }

    private boolean dismissQueued(Minecraft client) {
        // 印盖完签筒自己合上；盖印时别的附属排着的界面（出身授卷的卷轴等）这时才开，像玩家一样按 Esc 合上它，
        // 最后必须回到游戏画面、没有剩下的界面。
        var open = client.gui.screen();
        if (open == null) {
            // 定下的出身授卷：卷轴屏必须开过（排在盖印后面放出来，没有被吞）。
            require(SCROLL_SCREEN.equals(opened), "定下「重生归来」以后卷轴屏没开，开过的是 " + opened);
            return true;
        }
        if (ticks - sealedAt > SETTLE_TICKS) {
            throw new IllegalStateException("盖完印 " + SETTLE_TICKS + " 刻还开着 " + name(open));
        }
        if (open != screen && !(open instanceof OriginLotsScreen)) {
            notes.append("盖印后接着开了 ").append(name(open)).append("；");
            if (opened.isEmpty()) {
                opened = name(open);
            }
            open.onClose();
        }
        return false;
    }

    private static String name(Object screen) {
        return screen == null ? "（没有界面）" : screen.getClass().getSimpleName();
    }

    private boolean reopen(Minecraft client) {
        // 印盖完界面自己合上；服务端记下出身以后，玩家用指令再打开。
        if (client.gui.screen() != null) {
            return false;
        }
        var server = client.getSingleplayerServer();
        var player = server.getPlayerList().getPlayer(client.player.getUUID());
        Optional<Identifier> chosen = server.submit(() -> Origins.chosen(player).map(Origin::id)).join();
        if (chosen.isEmpty()) {
            return false;
        }
        require(chosen.get().toString().equals(picked), "服务端记下的出身不是选的那个：" + chosen.get() + " 选的是 "
                + picked);
        client.player.connection.sendCommand("meridian body origin");
        return true;
    }

    private boolean awaitReopened(Minecraft client) {
        // 再打开的是只读的那一支。
        if (!(client.gui.screen() instanceof OriginLotsScreen open)) {
            return false;
        }
        OriginOffer offer = open.offer();
        require(offer.getChosen() && offer.getCardsCount() == 1 && offer.getCards(0).getId().equals(picked),
                "选过以后打开的不是选定那一支：" + offer);
        screen = open;
        screen.manual();
        return true;
    }

    private boolean checkChosen(Minecraft client) {
        // 只读：没有「重新抽」，点签、问定不定都没反应。
        screen.ask();
        require(!screen.canReroll() && !screen.asked() && !screen.unfocus(), "选过以后的界面应当只能看");
        return true;
    }

    private boolean leave(Minecraft client) {
        // 合上界面，抬头显示要恢复；再过一刻才收场。
        if (client.gui.screen() != null) {
            client.gui.setScreen(null);
            return false;
        }
        require(!client.gui.hud.isHidden(), "界面合上以后抬头显示没有恢复");
        return true;
    }

    private static Set<String> ids(OriginOffer offer) {
        return offer.getCardsList().stream().map(OriginCard::getId).collect(Collectors.toSet());
    }

    private static void require(boolean condition, String failure) {
        if (!condition) {
            throw new IllegalStateException(failure);
        }
    }

    private void capture(Minecraft client, Path file, Mode next) {
        // 拷贝完成后存盘再进下一步。结束不在这个回调里做：回调在显存回读的途中，这时停客户端会在退出时崩。
        mode = Mode.CAPTURING;
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                Files.createDirectories(file.getParent());
                image.writeToFile(file);
                mode = next;
            } catch (Exception failure) {
                finish(failure.toString());
            }
        });
    }

    private void finish(String failure) {
        // 独立报告让断言与截图失败传递给 Gradle。
        mode = Mode.DONE;
        try {
            Files.writeString(REPORT, "success=" + (failure == null) + "\nerror=" + failure + "\nnotes=" + notes + "\n");
        } catch (Exception reportFailure) {
            throw new IllegalStateException(reportFailure);
        }
        Minecraft.getInstance().stop();
    }
}
