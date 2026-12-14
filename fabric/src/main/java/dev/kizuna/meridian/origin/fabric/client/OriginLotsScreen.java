package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.fabric.client.OriginLotsButton.Look;
import dev.kizuna.meridian.origin.fabric.client.OriginLotsLayout.Rect;
import dev.kizuna.meridian.origin.fabric.client.OriginStage.Phase;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;

/**
 * 新版出身界面「签筒抽签」：供桌上一只签筒，抽出来的几支签立在旁边，签上竖写出身的名字；点哪一支，右边摊开它的签文纸
 * （画像、名字、一句来历、来历、天赋、天生的麻烦）。纸上的「就是它」点了以后再问一遍，定下就在画像角上盖印、合上界面。
 * 底栏左边是「重新抽」和还能抽几次，右边是「先不选」；选过以后再打开只有那一支签和它的签文，只能看。
 *
 * <p>发签、提签、摊纸、收签、盖印的先后都听 {@link OriginStage} 的，过场演着的时候点不动；
 * 抽到什么、能不能重新抽、选定算不算数全由服务端定，这里只把玩家点的发出去、把发回来的候选摆出来。</p>
 *
 * <p>画像取 {@code <出身命名空间>:textures/gui/origin/<出身路径>.png}（160×160），没有这张图的出身用它的物品图标。
 * 一句来历取语言键 {@code origin.<命名空间>.<路径>.hook}，没有就不写这一行。签文比纸长时滚轮滚着看。</p>
 */
public final class OriginLotsScreen extends Screen {
    /** 各段过场的时长（毫秒）：发一支签、相邻两支错开、提签摊纸、收一支签、盖印连同停留。 */
    static final OriginStage.Timing TIMING = new OriginStage.Timing(320 /* deal */, 110 /* stagger */,
            180 /* focus */, 220 /* clear */, 900 /* seal */);
    private static final int PITCH = 10;
    private static final int ART = 80;
    private static final int ART_TEXTURE = 160;
    private static final int ART_GAP = 8;
    private static final int ICON_SCALE = 4;
    private static final int ICON_SIZE = 16;
    private static final int NAME_SCALE = 2;
    private static final int NAME_HEIGHT = 20;
    private static final int UNDERLINE_WIDTH = 90;
    private static final int UNDERLINE_GAP = 5;
    private static final int HOOK_GAP = 4;
    private static final int SECTION_GAP = 7;
    private static final int COLUMN_GAP = 10;
    private static final int SCROLLBAR_ROOM = 4;
    private static final int SCROLL_STEP = 2 * PITCH;
    private static final int PAPER_BUTTON_WIDTH = 50;
    private static final int PAPER_BUTTON_HEIGHT = 14;
    private static final int PAPER_BUTTON_GAP = 4;
    private static final int SLIP_NAME_TOP = 24;
    private static final int SLIP_NAME_ROOM = OriginLotsLayout.SLIP_HEIGHT - SLIP_NAME_TOP - 6;
    private static final int SLIP_GLYPH_PITCH = 9;
    private static final int WIDE_GLYPH = 8;
    private static final int HOVER_LIFT = 2;
    private static final int DEAL_ARC = 14;
    private static final int TUBE_MOUTH = 8;
    private static final int SEAL_OVERHANG = 6;
    /** 盖印那一段里，印落下来占开头多大一截；剩下的是停着给玩家看。 */
    private static final float SEAL_DROP = 0.22f;
    private static final float SEAL_START_SCALE = 1.9f;
    private static final int MAX_FRAME_MILLIS = 100;
    private static final int TITLE_Y = 6;
    private static final int TITLE_RULE = 20;
    private static final int INK = 0xFF34281E;
    private static final int NAME = 0xFF1E1610;
    private static final int HOOK = 0xFF7C4E28;
    private static final int CINNABAR = 0xFFA42C22;
    private static final int GOLD = 0xFFE8CC8C;
    private static final int PALE = 0xFFD6C8AA;
    private static final int RULE = 0xFF967846;
    private static final int FOOTER = 0xAA140406;
    private static final int ART_FRAME = 0xFFBE965A;
    private static final int DIVIDER = 0xFFC8AA78;
    private static final int LIT = 0xFFF6D682;
    private static final int LIT_OUTER = 0x6EF6D682;
    private static final int SCROLL_TRACK = 0x40A42C22;
    /** 签文纸的底色：滚动处上下两头用它把字淡出去，不留切掉一半的字。 */
    private static final int PAPER_TONE = 0xFFF7DAA9;
    private static final int PAPER_CLEAR = 0x00F7DAA9;
    private static final int FADE = 8;
    private static final String TALENTS = "screen.meridian_origin.talents";
    private static final String THREATS = "screen.meridian_origin.threats";
    private final OriginActions actions;
    private final Map<Identifier, Boolean> portraits = new HashMap<>();
    private OriginOffer offer;
    /** 收签途中就到了的新候选，等旧签收完再摆。 */
    private OriginOffer next;
    private OriginStage stage;
    private OriginLotsLayout layout;
    /** 每支签提起来几成；点中的往 1 走，别的往 0 走。 */
    private float[] lift;
    /** 上一次看时每支签在台面上几成，用来听出哪支刚动。 */
    private float[] seen;
    /** 签文纸摊开几成。 */
    private float unfold;
    /** 纸上摆着的是第几支签的签文；还没点过是 -1。 */
    private int shown = -1;
    private Sheet sheet;
    private List<SlipName> names = List.of();
    /** 点了「就是它」、还没回答定不定。 */
    private boolean asked;
    private List<String> question = List.of();
    private int scroll;
    /** 测试用：不跟真实时间走，由 {@link #step(int)} 一格一格推。 */
    private boolean manual;
    private long lastMillis = -1;
    private int frames;
    private boolean finished;
    /** 界面自己的时钟（毫秒）：跟真实时间走时就是真实时间，测试按格推时是推过的总和；盖印排队的时限按它算。 */
    private long clockMillis;
    /** 盖印开始时界面时钟的读数；没盖印是 -1。 */
    private long sealedAt = -1;
    /** 已经在合上或换到排着的界面，不再拦。 */
    private boolean leaving;
    /** 打开界面以前抬头显示是不是本来就收着；null 表示还没记。 */
    private Boolean hudWasHidden;
    private OriginLotsButton reroll;
    private OriginLotsButton later;
    private OriginLotsButton close;
    private OriginLotsButton choose;
    private OriginLotsButton yes;
    private OriginLotsButton no;

    /** 纸上的一行字：位置相对签文的左上角。 */
    private record Line(int x, int y, String text, int color, int scale) { }

    /** 排好版的一张签文。 */
    private record Sheet(List<Line> lines, int height, int textX, int underlineY, int underlineWidth, int dividerX,
                         int dividerTop, Optional<Identifier> portrait, ItemStack icon) { }

    /** 签上的名字：汉字一个个往下摞，别的文字整行转过来写；写不下就缩小，再写不下截掉。 */
    private record SlipName(List<String> glyphs, boolean stacked, int scale) { }

    public OriginLotsScreen(OriginOffer offer, OriginActions actions) {
        super(Component.translatable(offer.getChosen() ? "screen.meridian_origin.title.chosen"
                : "screen.meridian_origin.title"));
        this.actions = actions;
        adopt(offer);
        stage = new OriginStage(TIMING, offer.getCardsCount());
    }

    @Override
    protected void init() {
        // 原版聊天栏画在界面上层，别的模组的提示会透出来：界面开着时把抬头显示整个收起来。窗口改大小会再进来，只记第一次。
        if (hudWasHidden == null) {
            hudWasHidden = minecraft.gui.hud.isHidden();
            if (!hudWasHidden) {
                minecraft.gui.hud.toggle();
            }
        }
        arrange();
        reroll = add(Look.WOOD, "screen.meridian_origin.reroll", OriginLotsLayout.BUTTON_WIDTH,
                OriginLotsLayout.BUTTON_HEIGHT, this::reroll);
        later = add(Look.PLAIN, "screen.meridian_origin.later", OriginLotsLayout.BUTTON_WIDTH,
                OriginLotsLayout.BUTTON_HEIGHT, this::onClose);
        close = add(Look.PLAIN, "screen.meridian_origin.close", OriginLotsLayout.BUTTON_WIDTH,
                OriginLotsLayout.BUTTON_HEIGHT, this::onClose);
        choose = add(Look.SEAL, "screen.meridian_origin.choose", PAPER_BUTTON_WIDTH, PAPER_BUTTON_HEIGHT, this::ask);
        yes = add(Look.SEAL, "screen.meridian_origin.confirm.yes", PAPER_BUTTON_WIDTH, PAPER_BUTTON_HEIGHT,
                this::settle);
        no = add(Look.PLAIN, "screen.meridian_origin.confirm.no", PAPER_BUTTON_WIDTH, PAPER_BUTTON_HEIGHT,
                this::reconsider);
        sync();
    }

    @Override
    public void removed() {
        // 合上时恢复：只动自己收起来的那一次，玩家本来就按了 F1 的不替他打开。
        if (Boolean.FALSE.equals(hudWasHidden) && minecraft.gui.hud.isHidden()) {
            minecraft.gui.hud.toggle();
        }
        hudWasHidden = null;
        super.removed();
    }

    @Override
    public void onClose() {
        // 合上时盖印期间有排着的界面就换到队头，没有就回到游戏。
        leaving = true;
        Screen next = SealQueue.next();
        if (next != null) {
            minecraft.gui.setScreen(next);
        } else {
            super.onClose();
        }
    }

    /** 正在盖印、还没合上：这时别的附属要开的界面由 {@link SealQueue} 排着。 */
    boolean sealing() {
        return !leaving && (stage.phase() == Phase.SEALING || stage.phase() == Phase.DONE);
    }

    /** 盖印开始以后过了多少毫秒（按界面时钟）；没盖印是 -1。 */
    long sealElapsed() {
        return sealedAt < 0 ? -1 : now() - sealedAt;
    }

    private long now() {
        return manual ? clockMillis : Util.getMillis();
    }

    @Override
    public boolean isPauseScreen() {
        // 选出身不暂停世界，多人和单人一致。
        return false;
    }

    @Override
    public void tick() {
        // 印盖完了才合上；不在画面那一路里关界面。
        super.tick();
        if (finished) {
            onClose();
        }
    }

    OriginOffer offer() {
        // 界面上现在摆着的候选。
        return offer;
    }

    OriginStage stage() {
        return stage;
    }

    OriginLotsLayout layout() {
        return layout;
    }

    int frames() {
        // 画过多少帧；测试靠它知道推了一格以后画面确实重画过。
        return frames;
    }

    boolean asked() {
        return asked;
    }

    boolean paperOpen() {
        // 签文纸完全摊开了。
        return shown >= 0 && unfold >= 1;
    }

    int overflow() {
        // 眼下这张签文比纸上能露的地方高出多少；不超出是零。
        return shown < 0 ? 0 : Math.max(0, sheet().height() - (viewBottom() - layout.inner().y()));
    }

    boolean canReroll() {
        // 底栏的「重新抽」眼下露着而且按得动。
        return reroll.visible && reroll.active;
    }

    boolean accepts(OriginOffer incoming) {
        // 开着的这块界面能不能直接接下新来的候选（重新抽换来的）；只读的、已经在盖印的要另开一块。
        return !offer.getChosen() && !incoming.getChosen() && stage.phase() != Phase.SEALING
                && stage.phase() != Phase.DONE;
    }

    void offered(OriginOffer incoming) {
        // 服务端的新候选到了：签还在收就先记着，收完再摆；否则马上换上、从头发签。
        Phase before = stage.phase();
        stage.offered(incoming.getCardsCount());
        if (before == Phase.SEALING || before == Phase.DONE) {
            return;
        }
        if (before == Phase.CLEARING) {
            next = incoming;
        } else {
            adopt(incoming);
            arrange();
            sync();
        }
    }

    void manual() {
        // 测试用：停掉真实时间，从头发一遍签，之后由 step 推。
        manual = true;
        adopt(offer);
        arrange();
        stage = new OriginStage(TIMING, offer.getCardsCount());
        sync();
    }

    void step(int millis) {
        // 过了 millis 毫秒：推过场，接上等着的新候选，让提签和摊纸跟上，听出该响的声音。
        clockMillis += millis;
        stage.advance(millis);
        if (next != null && stage.phase() != Phase.CLEARING) {
            adopt(next);
            arrange();
        }
        if (offer.getChosen() && stage.phase() == Phase.IDLE) {
            // 只读：签立好就自己提起来摊开，没有别的可点。
            look(0);
        }
        boolean raised = stage.phase() == Phase.FOCUSING || stage.phase() == Phase.CONFIRMING
                || stage.phase() == Phase.SEALING || stage.phase() == Phase.DONE;
        float change = (float) millis / TIMING.focus();
        for (int index = 0; index < lift.length; index++) {
            lift[index] = approach(lift[index], raised && index == stage.focused() ? 1 : 0, change);
        }
        unfold = approach(unfold, raised ? 1 : 0, change);
        listen();
        finished = finished || stage.phase() == Phase.DONE;
        sync();
    }

    boolean focus(int index) {
        // 点一支签：提起来，右边摊开它的签文。正问着定不定的时候不换。
        return !asked && !offer.getChosen() && look(index);
    }

    boolean unfocus() {
        // 再点一下提着的那支：放回去，纸收起来。
        return !asked && !offer.getChosen() && stage.unfocus();
    }

    void ask() {
        // 就是它：先不发，纸的下边换成再问一遍。
        if (offer.getChosen() || stage.phase() != Phase.CONFIRMING || unfold < 1) {
            return;
        }
        asked = true;
        question = question(offer.getCards(stage.focused()));
        clampScroll();
        sync();
    }

    void reconsider() {
        // 再想想：回到只看签文的样子。
        asked = false;
        clampScroll();
        sync();
    }

    void settle() {
        // 定下：把出身 ID 交出去，签文回到开头，画像角上盖印；印盖完界面自己合上。
        if (!asked || !stage.confirm()) {
            return;
        }
        asked = false;
        scroll = 0;
        sealedAt = now();
        SealQueue.sealStarted();
        actions.choose().accept(offer.getCards(stage.focused()).getId());
        play(SoundEvents.BOOK_PUT, 0.9f);
        sync();
    }

    void reroll() {
        // 重新抽：只把眼下是第几批发出去；签收回筒里，等服务端的新候选。过场里再点不算。
        if (asked || offer.getChosen() || offer.getRerollsLeft() == 0 || !stage.reroll()) {
            return;
        }
        actions.reroll().accept(offer.getBatch());
        sync();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // 先让按钮接；发签途中点一下直接摆好；点签是提起来看，再点提着的那支是放回去。
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() != 0) {
            return false;
        }
        if (stage.skip()) {
            sync();
            return true;
        }
        int index = slipAt(event.x(), event.y());
        if (index < 0) {
            return false;
        }
        return index == stage.focused() ? unfocus() : focus(index);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        // 签文比纸长时，鼠标在纸上滚轮就滚签文。
        if (shown >= 0 && layout.paper().contains(mouseX, mouseY) && overflow() > 0) {
            scroll -= (int) Math.round(vertical * SCROLL_STEP);
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // 整屏是供桌的底图，不透出世界。
        OriginLotsPaint.backdrop(graphics, width, height);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // 从下往上：标题、底栏、还在路上的签（从签筒后面出来）、签筒、立好的签、提示或签文纸，最后是按钮。
        frames++;
        clock();
        title(graphics);
        footer(graphics);
        Rect tube = layout.tube();
        graphics.enableScissor(0, 0, width, layout.hasTube() ? tube.bottom() - 3 : layout.footer().y());
        slips(graphics, mouseX, mouseY, true /* moving */);
        graphics.disableScissor();
        if (layout.hasTube()) {
            OriginLotsPaint.sprite(graphics, OriginLotsPaint.TUBE, tube.x(), tube.y(),
                    OriginLotsPaint.TUBE_TEXTURE_WIDTH, OriginLotsPaint.TUBE_TEXTURE_HEIGHT);
        }
        slips(graphics, mouseX, mouseY, false /* moving */);
        if (shown >= 0 && unfold > 0) {
            paper(graphics);
        } else if (stage.phase() == Phase.IDLE && !offer.getChosen()) {
            Rect area = layout.paper();
            graphics.centeredText(font, Component.translatable("screen.meridian_origin.lots.hint"),
                    area.x() + area.width() / 2, area.y() + area.height() / 2 - font.lineHeight, PALE);
        }
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void clock() {
        // 跟真实时间走：两帧之间隔多久就推多久，卡顿时一帧最多推一小段，过场不会一下跳完。
        if (manual) {
            return;
        }
        long now = Util.getMillis();
        if (lastMillis >= 0 && now > lastMillis) {
            step((int) Math.min(MAX_FRAME_MILLIS, now - lastMillis));
        }
        lastMillis = now;
    }

    private void adopt(OriginOffer incoming) {
        // 换上一批候选：点选、签文、滚动都从头来。
        offer = incoming;
        next = null;
        asked = false;
        shown = -1;
        sheet = null;
        unfold = 0;
        scroll = 0;
        lift = new float[incoming.getCardsCount()];
        seen = new float[incoming.getCardsCount()];
        names = List.of();
    }

    private void arrange() {
        // 按眼下的窗口和支数重算位置；签文和签上的名字跟着重排。
        layout = OriginLotsLayout.of(width, height, offer.getCardsCount());
        sheet = null;
        names = offer.getCardsList().stream().map(card -> slipName(name(card).getString())).toList();
        if (asked) {
            question = question(offer.getCards(stage.focused()));
        }
        clampScroll();
    }

    private OriginLotsButton add(Look look, String key, int buttonWidth, int buttonHeight, Runnable action) {
        return addRenderableWidget(new OriginLotsButton(look, Component.translatable(key), buttonWidth, buttonHeight,
                action));
    }

    private void sync() {
        // 按眼下演到哪一步，定每个按钮露不露、按不按得动、摆在哪。窗口还没排过版时不用管。
        if (reroll == null || layout == null) {
            return;
        }
        boolean chosen = offer.getChosen();
        boolean open = stage.phase() == Phase.CONFIRMING && unfold >= 1 && !chosen;
        Rect inner = layout.inner();
        int row = inner.bottom() - PAPER_BUTTON_HEIGHT;
        show(reroll, !chosen && offer.getRerollsLeft() > 0, stage.interactive() && !asked, layout.rerollButton().x(),
                layout.rerollButton().y());
        show(later, !chosen, true /* active */, layout.closeButton().x(), layout.closeButton().y());
        show(close, chosen, true /* active */, layout.closeButton().x(), layout.closeButton().y());
        show(choose, open && !asked, true /* active */, inner.right() - PAPER_BUTTON_WIDTH, row);
        show(no, open && asked, true /* active */, inner.right() - PAPER_BUTTON_WIDTH, row);
        show(yes, open && asked, true /* active */,
                inner.right() - 2 * PAPER_BUTTON_WIDTH - PAPER_BUTTON_GAP, row);
    }

    private static void show(OriginLotsButton button, boolean visible, boolean active, int x, int y) {
        button.visible = visible;
        button.active = active;
        button.place(x, y);
    }

    private boolean look(int index) {
        // 把第 index 支签提到跟前：纸从合着重新摊开，上面换成它的签文。
        if (!stage.focus(index)) {
            return false;
        }
        shown = index;
        sheet = null;
        unfold = 0;
        scroll = 0;
        play(SoundEvents.BOOK_PAGE_TURN, 1f);
        sync();
        return true;
    }

    private void listen() {
        // 签刚从筒里出来、刚往回收的那一下各响一声；每支音高略有不同，听得出是一支一支来的。
        for (int index = 0; index < seen.length; index++) {
            float now = stage.card(index);
            if (stage.phase() == Phase.DEALING && seen[index] <= 0 && now > 0) {
                play(SoundEvents.BAMBOO_HIT, 1f + 0.08f * index);
            } else if (stage.phase() == Phase.CLEARING && seen[index] >= 1 && now < 1) {
                play(SoundEvents.BAMBOO_WOOD_HIT, 0.9f - 0.06f * index);
            }
            seen[index] = now;
        }
    }

    private void play(SoundEvent sound, float pitch) {
        // 测试按格推的时候不出声。
        if (!manual && minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch));
        }
    }

    private static float approach(float value, float target, float change) {
        return value < target ? Math.min(target, value + change) : Math.max(target, value - change);
    }

    private void title(GuiGraphicsExtractor graphics) {
        // 标题居中，两边各一道短线。
        Component title = Component.translatable(offer.getChosen() ? "screen.meridian_origin.title.chosen"
                : "screen.meridian_origin.title");
        int half = font.width(title) / 2;
        int center = width / 2;
        graphics.centeredText(font, title, center, TITLE_Y, GOLD);
        int ruleY = TITLE_Y + font.lineHeight / 2;
        graphics.fill(center - half - 6 - TITLE_RULE, ruleY, center - half - 6, ruleY + 1, RULE);
        graphics.fill(center + half + 6, ruleY, center + half + 6 + TITLE_RULE, ruleY + 1, RULE);
    }

    private void footer(GuiGraphicsExtractor graphics) {
        // 底栏压一条暗色；「重新抽」右边写还能抽几次，「先不选」左边提醒定了不能改
        // （挤不下时不写这句；纸上正问着定不定时也不写，那一句里已经说了）。
        Rect bar = layout.footer();
        graphics.fill(bar.x(), bar.y(), bar.right(), bar.bottom(), FOOTER);
        if (offer.getChosen()) {
            return;
        }
        int textY = layout.closeButton().y() + (OriginLotsLayout.BUTTON_HEIGHT - font.lineHeight) / 2 + 1;
        int leftEnd = OriginLotsLayout.MARGIN;
        if (offer.getRerollsLeft() > 0) {
            Component left = Component.translatable("screen.meridian_origin.reroll.left", offer.getRerollsLeft());
            int x = layout.rerollButton().right() + 6;
            graphics.text(font, left, x, textY, PALE, true /* shadow */);
            leftEnd = x + font.width(left);
        }
        Component reminder = Component.translatable("screen.meridian_origin.final");
        int x = layout.closeButton().x() - 6 - font.width(reminder);
        if (!asked && x >= leftEnd + 8) {
            graphics.text(font, reminder, x, textY, PALE, true /* shadow */);
        }
    }

    private void slips(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean movingPass) {
        // 一趟只画在路上的签，另一趟只画立好的：在路上的要先画，好让签筒盖在它们前面。
        Phase phase = stage.phase();
        int hovered = stage.interactive() && !asked && !offer.getChosen() ? slipAt(mouseX, mouseY) : -1;
        for (int index = 0; index < offer.getCardsCount(); index++) {
            float placed = stage.card(index);
            if (placed < 1 != movingPass || placed <= 0) {
                continue;
            }
            Rect rest = layout.slip(index);
            float x = rest.x();
            float y = rest.y() - OriginStage.easeInOut(lift[index]) * OriginLotsLayout.SLIP_LIFT;
            if (placed < 1) {
                // 发签：从筒口出来，先快后慢落到位置，中途略往上抛。收签照原路回去。没有签筒时从底栏下面升上来。
                float along = phase == Phase.CLEARING ? OriginStage.easeInOut(placed) : OriginStage.easeOut(placed);
                Rect tube = layout.tube();
                float fromX = layout.hasTube() ? tube.x() + (tube.width() - rest.width()) / 2f : rest.x();
                float fromY = layout.hasTube() ? tube.y() + TUBE_MOUTH : height;
                float arc = layout.hasTube() ? (float) Math.sin(Math.PI * along) * DEAL_ARC : 0;
                x = Mth.lerp(OriginStage.easeInOut(along), fromX, x);
                y = Mth.lerp(along, fromY, y) - arc;
            } else if (index == hovered && index != stage.focused()) {
                y -= HOVER_LIFT;
            }
            slip(graphics, index, x, y, placed >= 1 && (index == stage.focused() || index == hovered));
        }
    }

    private void slip(GuiGraphicsExtractor graphics, int index, float x, float y, boolean lit) {
        // 一支签：竹签、亮边（提着的或鼠标指着的）、签上的名字。
        OriginLotsPaint.sprite(graphics, OriginLotsPaint.SLIP, x, y, OriginLotsPaint.SLIP_TEXTURE_WIDTH,
                OriginLotsPaint.SLIP_TEXTURE_HEIGHT);
        if (lit) {
            OriginLotsPaint.frame(graphics, x - 1, y - 1, OriginLotsLayout.SLIP_WIDTH + 2,
                    OriginLotsLayout.SLIP_HEIGHT + 2, LIT);
            if (index == stage.focused()) {
                OriginLotsPaint.frame(graphics, x - 1.5f, y - 1.5f, OriginLotsLayout.SLIP_WIDTH + 3,
                        OriginLotsLayout.SLIP_HEIGHT + 3, LIT_OUTER);
            }
        }
        SlipName label = names.get(index);
        if (!label.stacked()) {
            float right = x + (OriginLotsLayout.SLIP_WIDTH + (font.lineHeight - 1) * label.scale()) / 2f;
            OriginLotsPaint.sideways(graphics, font, label.glyphs().getFirst(), right, y + SLIP_NAME_TOP,
                    label.scale(), NAME);
            return;
        }
        int pitch = SLIP_GLYPH_PITCH * label.scale() + (label.scale() == NAME_SCALE ? 1 : 0);
        for (int row = 0; row < label.glyphs().size(); row++) {
            String glyph = label.glyphs().get(row);
            float glyphWidth = (font.width(glyph) - 1) * label.scale();
            OriginLotsPaint.text(graphics, font, glyph, x + (OriginLotsLayout.SLIP_WIDTH - glyphWidth) / 2f,
                    y + SLIP_NAME_TOP + row * pitch, label.scale(), NAME, 0 /* shadow */);
        }
    }

    private SlipName slipName(String name) {
        // 每个字都是方块字就竖着摞；有拉丁字母之类的窄字就整行转过来。先试大字，写不下用小字，还写不下截掉加省略号。
        List<String> glyphs = name.codePoints().mapToObj(Character::toString).toList();
        boolean stacked = !glyphs.isEmpty() && glyphs.stream().allMatch(glyph -> font.width(glyph) >= WIDE_GLYPH);
        if (!stacked) {
            int scale = font.width(name) * NAME_SCALE <= SLIP_NAME_ROOM ? NAME_SCALE : 1;
            String fitted = font.width(name) * scale <= SLIP_NAME_ROOM ? name
                    : font.plainSubstrByWidth(name, SLIP_NAME_ROOM - font.width("…")) + "…";
            return new SlipName(List.of(fitted), false /* stacked */, scale);
        }
        int large = SLIP_NAME_ROOM / (SLIP_GLYPH_PITCH * NAME_SCALE + 1);
        int small = SLIP_NAME_ROOM / SLIP_GLYPH_PITCH;
        if (glyphs.size() <= large) {
            return new SlipName(glyphs, true /* stacked */, NAME_SCALE);
        }
        if (glyphs.size() <= small) {
            return new SlipName(glyphs, true /* stacked */, 1);
        }
        List<String> cut = new ArrayList<>(glyphs.subList(0, small - 1));
        cut.add("…");
        return new SlipName(List.copyOf(cut), true /* stacked */, 1);
    }

    private int slipAt(double mouseX, double mouseY) {
        // 鼠标指着第几支签；叠着摆时上面那支（靠右的）优先。提起来的那一截也算在内。
        for (int index = offer.getCardsCount() - 1; index >= 0; index--) {
            Rect rest = layout.slip(index);
            if (stage.card(index) >= 1 && mouseX >= rest.x() && mouseX < rest.right()
                    && mouseY >= rest.y() - OriginLotsLayout.SLIP_LIFT && mouseY < rest.bottom()) {
                return index;
            }
        }
        return -1;
    }

    private void paper(GuiGraphicsExtractor graphics) {
        // 签文纸从中间那道折痕往上下摊开；纸上是可以滚的签文，底下一行留给按钮，正问着的时候上面多写问的那句。
        Rect box = layout.paper();
        Rect inner = layout.inner();
        int middle = box.y() + box.height() / 2;
        int opened = Math.round((box.height() / 2f + 2) * OriginStage.easeInOut(unfold));
        graphics.enableScissor(box.x() - 2, middle - opened, box.right() + 2, middle + opened);
        OriginLotsPaint.paper(graphics, box);
        Sheet content = sheet();
        int bottom = viewBottom();
        graphics.enableScissor(inner.x() - 2, inner.y() - 2, inner.right() + 2, bottom);
        sheet(graphics, content, inner.x(), inner.y() - scroll);
        graphics.disableScissor();
        int hidden = content.height() - (bottom - inner.y());
        if (hidden > 0) {
            // 右边一道滚动条：槽是整段高，滑块按露出来的比例。
            int track = bottom - inner.y();
            int thumb = Math.max(8, track * track / content.height());
            int offset = (track - thumb) * scroll / hidden;
            graphics.fill(inner.right() - 2, inner.y(), inner.right(), bottom, SCROLL_TRACK);
            graphics.fill(inner.right() - 2, inner.y() + offset, inner.right(), inner.y() + offset + thumb, CINNABAR);
            // 上面或下面还有没露出来的，就在那一头把字淡进纸色里。
            int fadeRight = inner.right() - SCROLLBAR_ROOM;
            if (scroll > 0) {
                graphics.fillGradient(inner.x() - 2, inner.y() - 2, fadeRight, inner.y() - 2 + FADE, PAPER_TONE,
                        PAPER_CLEAR);
            }
            if (scroll < hidden) {
                graphics.fillGradient(inner.x() - 2, bottom - FADE, fadeRight, bottom, PAPER_CLEAR, PAPER_TONE);
            }
        }
        if (asked) {
            int top = inner.bottom() - PAPER_BUTTON_HEIGHT - (inlineQuestion() ? 0 : question.size() * PITCH + 2);
            int offset = inlineQuestion() ? (PAPER_BUTTON_HEIGHT - font.lineHeight) / 2 + 1 : 0;
            for (int row = 0; row < question.size(); row++) {
                // 字底下垫一块纸色：纸上的朱色格点落在字缝里会被看成多打的标点。
                int y = top + offset + row * PITCH;
                graphics.fill(inner.x() - 1, y - 1, inner.x() + font.width(question.get(row)) + 1,
                        y + font.lineHeight, PAPER_TONE);
                graphics.text(font, question.get(row), inner.x(), y, CINNABAR, false /* shadow */);
            }
        }
        graphics.disableScissor();
    }

    private void sheet(GuiGraphicsExtractor graphics, Sheet content, int left, int top) {
        // 画像（带一圈框）、名字下面一道朱线、各行字、天赋和麻烦之间一道竖线；定下以后画像右下角压一方印。
        OriginLotsPaint.frame(graphics, left - 1, top - 1, ART + 2, ART + 2, ART_FRAME);
        if (content.portrait().isPresent()) {
            OriginLotsPaint.sprite(graphics, content.portrait().get(), left, top, ART_TEXTURE, ART_TEXTURE);
        } else {
            var pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(left + (ART - ICON_SIZE * ICON_SCALE) / 2f, top + (ART - ICON_SIZE * ICON_SCALE) / 2f);
            pose.scale(ICON_SCALE);
            graphics.item(content.icon(), 0, 0);
            pose.popMatrix();
        }
        graphics.fill(left + content.textX(), top + content.underlineY(),
                left + content.textX() + content.underlineWidth(), top + content.underlineY() + 1, CINNABAR);
        for (Line line : content.lines()) {
            OriginLotsPaint.text(graphics, font, line.text(), left + line.x(), top + line.y(), line.scale(),
                    line.color(), 0 /* shadow */);
        }
        graphics.fill(left + content.dividerX(), top + content.dividerTop(), left + content.dividerX() + 1,
                top + content.height() - 1, DIVIDER);
        seal(graphics, left + ART + SEAL_OVERHANG - OriginLotsPaint.SEAL_SIZE,
                top + ART + SEAL_OVERHANG - OriginLotsPaint.SEAL_SIZE);
    }

    private void seal(GuiGraphicsExtractor graphics, int x, int y) {
        // 选过的一直盖着；刚定下时印从大到小落下来、由淡到实，落定以后停着。
        boolean sealing = stage.phase() == Phase.SEALING || stage.phase() == Phase.DONE;
        if (!offer.getChosen() && !sealing) {
            return;
        }
        float drop = offer.getChosen() || stage.phase() == Phase.DONE ? 1
                : Math.min(1f, stage.progress() / SEAL_DROP);
        float rest = 1 - drop;
        OriginLotsPaint.sprite(graphics, OriginLotsPaint.SEAL, x, y, OriginLotsPaint.SEAL_TEXTURE_SIZE,
                OriginLotsPaint.SEAL_TEXTURE_SIZE, 1 + (SEAL_START_SCALE - 1) * rest * rest, ARGB.white(drop));
    }

    private Sheet sheet() {
        // 签文排一次版就留着，换签、换窗口大小时才重排。
        if (sheet == null) {
            sheet = compose(offer.getCards(shown));
        }
        return sheet;
    }

    private Sheet compose(OriginCard card) {
        // 上半：左边画像，右边名字、一句来历、来历；下半：左栏天赋、右栏天生的麻烦。右边留一道给滚动条。
        String key = key(card);
        int usable = layout.inner().width() - SCROLLBAR_ROOM;
        int textX = ART + ART_GAP;
        int textWidth = usable - textX;
        List<Line> lines = new ArrayList<>();
        String name = name(card).getString();
        int y;
        if (font.width(name) * NAME_SCALE <= textWidth) {
            lines.add(new Line(textX, 1, name, NAME, NAME_SCALE));
            y = NAME_HEIGHT;
        } else {
            y = paragraph(lines, name, textX, 1, textWidth, NAME) + 1;
        }
        int underlineY = y;
        y += UNDERLINE_GAP;
        if (Language.getInstance().has(key + ".hook")) {
            y = paragraph(lines, I18n.get(key + ".hook"), textX, y, textWidth, HOOK) + HOOK_GAP;
        }
        y = paragraph(lines, Component.translatable(key + ".story").getString(), textX, y, textWidth, INK);
        int top = Math.max(ART, y) + SECTION_GAP;
        int column = (usable - COLUMN_GAP) / 2;
        int talents = section(lines, 0, top, column, TALENTS, key + ".talent.", card.getTalentLines());
        int threats = section(lines, column + COLUMN_GAP, top, column, THREATS, key + ".threat.",
                card.getThreatLines());
        Identifier id = Identifier.parse(card.getId());
        Identifier art = Identifier.fromNamespaceAndPath(id.getNamespace(),
                "textures/gui/origin/" + id.getPath() + ".png");
        boolean drawn = portraits.computeIfAbsent(art,
                texture -> minecraft.getResourceManager().getResource(texture).isPresent());
        ItemStack icon = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(card.getIcon())));
        return new Sheet(List.copyOf(lines), Math.max(talents, threats), textX, underlineY,
                Math.min(textWidth, UNDERLINE_WIDTH), column + COLUMN_GAP / 2, top,
                drawn ? Optional.of(art) : Optional.empty(), icon);
    }

    private int section(List<Line> lines, int x, int top, int columnWidth, String titleKey, String linePrefix,
                        int count) {
        // 一栏：朱色小标题，下面每条一段；一条都没有时写「无」。返回这一栏的底。
        lines.add(new Line(x, top, Component.translatable(titleKey).getString(), CINNABAR, 1));
        int y = top + PITCH;
        if (count == 0) {
            return paragraph(lines, Component.translatable("screen.meridian_origin.none").getString(), x, y,
                    columnWidth, INK);
        }
        for (int line = 1; line <= count; line++) {
            y = paragraph(lines, Component.translatable(linePrefix + line).getString(), x, y, columnWidth, INK);
        }
        return y;
    }

    private int paragraph(List<Line> lines, String text, int x, int top, int textWidth, int color) {
        // 一段字按宽度、照中文避头尾折行，一行一行排下去；返回排完以后的底。
        int y = top;
        for (String row : OriginLines.wrap(text, textWidth, font::width).split("\n", -1)) {
            lines.add(new Line(x, y, row, color, 1));
            y += PITCH;
        }
        return y;
    }

    private List<String> question(OriginCard card) {
        // 「定下某某？定了就不能改。」按纸的宽度折好行。
        return OriginLines.paragraph(Component.translatable("screen.meridian_origin.confirm", name(card))
                .getString(), layout.inner().width(), font::width);
    }

    private boolean inlineQuestion() {
        // 问的那句短得能和两个按钮排在同一行。
        return question.size() == 1 && font.width(question.getFirst())
                <= layout.inner().width() - 2 * PAPER_BUTTON_WIDTH - 2 * PAPER_BUTTON_GAP;
    }

    private int viewBottom() {
        // 签文能露到哪：只读和盖印时一直到纸的下沿；有按钮时给按钮留一行；正问着、那句又排不进按钮那一行时再留出它的几行。
        Rect inner = layout.inner();
        if (offer.getChosen() || stage.phase() == Phase.SEALING || stage.phase() == Phase.DONE) {
            return inner.bottom();
        }
        int reserved = PAPER_BUTTON_HEIGHT + PAPER_BUTTON_GAP;
        if (asked && !inlineQuestion()) {
            reserved += question.size() * PITCH + 2;
        }
        return inner.bottom() - reserved;
    }

    private void clampScroll() {
        // 滚动不超出签文的头尾。
        scroll = layout == null || shown < 0 ? 0 : Mth.clamp(scroll, 0, overflow());
    }

    private static Component name(OriginCard card) {
        return Component.translatable(key(card) + ".name");
    }

    private static String key(OriginCard card) {
        // 出身的语言键前缀。
        Identifier id = Identifier.parse(card.getId());
        return "origin." + id.getNamespace() + "." + id.getPath();
    }
}
