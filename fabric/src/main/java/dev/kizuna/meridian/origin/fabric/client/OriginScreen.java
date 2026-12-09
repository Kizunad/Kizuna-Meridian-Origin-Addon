package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import io.wispforest.owo.ui.base.BaseOwoScreen;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.component.UIComponents;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.HorizontalAlignment;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.Surface;
import io.wispforest.owo.ui.core.VerticalAlignment;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 出身界面：几张并排的纸，每张名字下面一行来历钩子，上半是来历，下半照实列天赋和天生的麻烦。
 * 没选时每张底下有「就是它」，点了以后底栏换成确认；选过以后只有一张，只能看。
 * 服务端说还能抽的时候，底栏多一个「重新抽」和剩余次数；不能换时底栏和原来一样。
 *
 * <p>中性底色，不带主题边框。窗口窄得并排放不下时改成上下排，整列可以滚动。</p>
 *
 * <p>并排时天赋和麻烦两段始终露在纸上：纸放不下时只让来历那一段自己滚；来历缩到最少还是放不下
 * （天赋和麻烦字多、窗口又矮），也改成上下排。字按中文避头尾折行。
 * 界面开着的时候把原版的聊天栏和别的抬头显示收起来，合上时恢复，免得别的模组的提示盖在纸上。</p>
 */
public final class OriginScreen extends BaseOwoScreen<FlowLayout> {
    private static final int FULL = 100;
    /** 一张纸的宽度随窗口变：并排时把宽度平分，但不宽过上限；平分下来比下限还窄就改成上下排。 */
    private static final int MAX_CARD_WIDTH = 170;
    private static final int MIN_CARD_WIDTH = 110;
    /** 窗口够宽、只是太矮才上下排的时候，一张纸可以宽到这么多：字少折几行，一屏看得到的就多。 */
    private static final int MAX_STACKED_CARD_WIDTH = 320;
    private static final int ICON_SIZE = 16;
    private static final int GAP = 8;
    private static final int PADDING = 8;
    private static final int SCROLLBAR_SPACE = 10;
    /** 来历自己滚的时候，右边给滚动条让出的宽度。 */
    private static final int STORY_SCROLLBAR_SPACE = 6;
    /** 来历再挤也至少露这么多行。 */
    private static final int MIN_STORY_LINES = 2;
    /** 标签里行与行之间的空隙；量高度和摆标签用同一个数。 */
    private static final int LINE_SPACING = 2;
    private static final int STORY_SCROLLBAR_THICKNESS = 3;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_WIDTH = 72;
    private static final int BACKDROP = 0xFA101012;
    private static final int PAPER = 0xFF26262A;
    private static final int PAPER_EDGE = 0xFF4A4A52;
    private static final int PAPER_PICKED_EDGE = 0xFFD8D8DC;
    private static final String TALENTS = "screen.meridian_origin.talents";
    private static final String THREATS = "screen.meridian_origin.threats";
    private static final Color TITLE = Color.ofArgb(0xFFF2F2F2);
    private static final Color TEXT = Color.ofArgb(0xFFD0D0D4);
    private static final Color SECTION = Color.ofArgb(0xFF9A9AA2);
    /** 来历钩子那一行用暖一点的浅色，和来历分开。 */
    private static final Color HOOK = Color.ofArgb(0xFFE6D8B4);
    private final OriginOffer offer;
    private final OriginActions actions;
    /** 点了「重新抽」、新的候选还没回来；这期间按钮按不动，免得连点。 */
    private boolean rerolling;
    /** 点了「就是它」、还没确认的那一张。 */
    private Optional<OriginCard> picked = Optional.empty();
    private FlowLayout root;
    private int cardWidth;
    private boolean sideBySide;
    /** 标题、按钮、底栏以外，留给纸的高度。 */
    private int room;
    /** 打开界面以前抬头显示是不是本来就收着；null 表示还没记。 */
    private Boolean hudWasHidden;

    public OriginScreen(OriginOffer offer, OriginActions actions) {
        super(Component.translatable(offer.getChosen() ? "screen.meridian_origin.title.chosen"
                : "screen.meridian_origin.title"));
        this.offer = offer;
        this.actions = actions;
    }

    @Override
    protected OwoUIAdapter<FlowLayout> createAdapter() {
        return OwoUIAdapter.create(this, UIContainers::verticalFlow);
    }

    @Override
    protected void build(FlowLayout root) {
        // 整屏一层半透明的中性底，标题、纸、底栏从上到下。
        this.root = root;
        root.surface(Surface.flat(BACKDROP));
        root.padding(Insets.of(PADDING));
        root.gap(GAP);
        root.horizontalAlignment(HorizontalAlignment.CENTER);
        rebuild();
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
        super.init();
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
    public boolean isPauseScreen() {
        // 选出身不暂停世界，多人和单人一致。
        return false;
    }

    OriginOffer offer() {
        // 界面上现在摆着的候选。
        return offer;
    }

    boolean sideBySide() {
        // 几张纸现在是不是并排着。
        return sideBySide;
    }

    boolean cardsFit() {
        // 纸不用滚就整张露着（并排时天赋和麻烦因此都看得见）。
        return contentHeight() <= room;
    }

    Optional<io.wispforest.owo.ui.component.ButtonComponent> rerollButton() {
        // 底栏上的「重新抽」；不能换、已点选或选过以后没有这个按钮。
        return Optional.ofNullable(root.childById(io.wispforest.owo.ui.component.ButtonComponent.class, "reroll"));
    }

    void pick(OriginCard card) {
        // 点了某一张的「就是它」：先不发，底栏换成确认。
        picked = Optional.of(card);
        rebuild();
    }

    void settle() {
        // 确认：把出身 ID 交出去，合上界面。
        actions.choose().accept(picked.orElseThrow().getId());
        onClose();
    }

    void reroll() {
        // 重新抽：只把眼下是第几批发出去，按钮先按住；新候选回来时客户端会换上新的界面。
        if (rerolling || offer.getRerollsLeft() == 0) {
            return;
        }
        rerolling = true;
        actions.reroll().accept(offer.getBatch());
        rebuild();
    }

    void reconsider() {
        // 再想想：回到没点选的样子。
        picked = Optional.empty();
        rebuild();
    }

    private void rebuild() {
        // 点选、取消确认时整屏重排一次；内容很少，不做局部更新。
        measure();
        root.clearChildren();
        root.child(UIComponents.label(getTitle()).color(TITLE).shadow(true /* shadow */));
        root.child(cards());
        if (sideBySide && !offer.getChosen()) {
            root.child(chooseRow());
        }
        root.child(footer());
    }

    private void measure() {
        // 并排时几张纸平分窗口宽度；平分下来太窄就上下排，一张占满能用的宽度。
        int count = offer.getCardsCount();
        int usable = width - 2 * PADDING - SCROLLBAR_SPACE;
        int shared = (usable - (count - 1) * GAP) / count;
        boolean wideEnough = shared >= MIN_CARD_WIDTH;
        arrange(wideEnough, Math.min(MAX_CARD_WIDTH, wideEnough ? shared : Math.max(MIN_CARD_WIDTH, usable)));
        if (sideBySide && !cardsFit()) {
            // 来历缩到最少，纸还是比窗口高：并排着天赋和麻烦就得滚才看得见，不如上下排、整列滚。
            arrange(false /* inRow */, Math.min(MAX_STACKED_CARD_WIDTH, usable));
        }
    }

    private void arrange(boolean inRow, int paperWidth) {
        // 定下并排还是上下排，以及这种排法下一张纸多宽、留给纸多高。
        sideBySide = inRow;
        cardWidth = paperWidth;
        int fixedRows = inRow && !offer.getChosen() ? 2 : 1;
        room = height - fixedRows * (BUTTON_HEIGHT + GAP) - font.lineHeight - GAP - 2 * PADDING;
    }

    private io.wispforest.owo.ui.core.UIComponent cards() {
        // 几张纸放在一个竖向滚动区里：纸比窗口高时滚着看，标题、按钮和底栏留在外面不动。
        FlowLayout row = sideBySide ? UIContainers.horizontalFlow(Sizing.content(), Sizing.content())
                : UIContainers.verticalFlow(Sizing.content(), Sizing.content());
        row.gap(GAP);
        row.verticalAlignment(VerticalAlignment.TOP);
        offer.getCardsList().forEach(card -> row.child(card(card)));
        var scroll = UIContainers.verticalScroll(Sizing.content(),
                Sizing.fixed(Math.max(BUTTON_HEIGHT, Math.min(room, contentHeight()))), row);
        scroll.padding(Insets.right(SCROLLBAR_SPACE));
        return scroll;
    }

    private int contentHeight() {
        // 滚动区只要纸那么高：并排时取最高的一张，上下排时把几张加起来。纸矮于窗口时按钮就贴在纸下面。
        var heights = offer.getCardsList().stream().mapToInt(this::cardHeight);
        return sideBySide ? heights.max().orElse(0)
                : heights.sum() + (offer.getCardsCount() - 1) * GAP;
    }

    private int cardHeight(OriginCard card) {
        // 一张纸的高度：来历以外的部分，加上来历露出来的那一段。
        return fixedHeight(card) + story(card).shownHeight();
    }

    private int fixedHeight(OriginCard card) {
        // 照 card() 里的排法，把来历以外各行的高度加起来；字的行数按纸的宽度折行算。
        String key = key(card);
        int textWidth = cardWidth - 2 * PADDING;
        int rowGap = GAP / 2;
        int name = wrapped(Component.translatable(key + ".name"), textWidth - ICON_SIZE - rowGap);
        int sections = sectionHeight(TALENTS, key + ".talent.", card.getTalentLines(), textWidth)
                + sectionHeight(THREATS, key + ".threat.", card.getThreatLines(), textWidth);
        int button = sideBySide || offer.getChosen() ? 0 : rowGap + rowGap + BUTTON_HEIGHT;
        int hook = hook(card).map(line -> rowGap + wrapped(line, textWidth)).orElse(0);
        return 2 * PADDING + Math.max(ICON_SIZE, name) + hook + rowGap + sections + button;
    }

    private static Optional<Component> hook(OriginCard card) {
        // 出身包在语言文件里写了 origin.命名空间.名字.hook 才有这一行；没写的出身不占行。
        // 只是一句不点破的来历；这一生悬着的那桩事，要开局后由世界里的人或物透露。
        String key = key(card) + ".hook";
        if (!Language.getInstance().has(key)) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable(key));
    }

    /** 来历这一段怎么摆：折好行的字、露出来多高、要不要自己滚。 */
    private record Story(String lines, int shownHeight, boolean scrolls) { }

    private Story story(OriginCard card) {
        // 上下排时整列本来就能滚，来历全露。并排时纸不能比窗口高：来历放不下就只露一段、自己滚，天赋和麻烦留在纸上。
        Component content = Component.translatable(key(card) + ".story");
        int textWidth = cardWidth - 2 * PADDING;
        String full = lines(content, textWidth);
        // 露出来的高度取整行，不把一行字切一半。
        int pitch = font.lineHeight + LINE_SPACING;
        int shown = Math.max(MIN_STORY_LINES, (room - fixedHeight(card) + LINE_SPACING) / pitch);
        int limit = shown * pitch - LINE_SPACING;
        if (!sideBySide || height(full) <= limit) {
            return new Story(full, height(full), false /* scrolls */);
        }
        return new Story(lines(content, textWidth - STORY_SCROLLBAR_SPACE), limit, true /* scrolls */);
    }

    private static String key(OriginCard card) {
        // 出身的语言键前缀。
        Identifier id = Identifier.parse(card.getId());
        return "origin." + id.getNamespace() + "." + id.getPath();
    }

    private int sectionHeight(String titleKey, String linePrefix, int lines, int textWidth) {
        // 一段：上边距、小标题，下面每条一行（没有时是一行「无」），行与行之间各一个间隔。
        int rowGap = GAP / 2;
        int height = rowGap + rowGap + wrapped(Component.translatable(titleKey), textWidth);
        if (lines == 0) {
            height += rowGap + wrapped(Component.translatable("screen.meridian_origin.none"), textWidth);
        }
        for (int line = 1; line <= lines; line++) {
            height += rowGap + wrapped(Component.translatable(linePrefix + line), textWidth);
        }
        return height;
    }

    private int wrapped(Component content, int textWidth) {
        return height(lines(content, textWidth));
    }

    private String lines(Component content, int textWidth) {
        // 按宽度折好行的字，行与行之间是换行符。
        return OriginLines.wrap(content.getString(), textWidth, font::width);
    }

    private int height(String lines) {
        // 和标签自己算的一样：每行一个行高，行与行之间一个空隙。
        int count = (int) lines.chars().filter(character -> character == '\n').count() + 1;
        return count * font.lineHeight + (count - 1) * LINE_SPACING;
    }

    private FlowLayout chooseRow() {
        // 并排时每张纸正下方一个「就是它」，不跟着纸滚动，纸再长也点得到。
        FlowLayout row = UIContainers.horizontalFlow(Sizing.content(), Sizing.content());
        row.gap(GAP);
        row.padding(Insets.right(SCROLLBAR_SPACE));
        offer.getCardsList().forEach(card -> row.child(chooseButton(card)));
        return row;
    }

    private io.wispforest.owo.ui.component.ButtonComponent chooseButton(OriginCard card) {
        var button = UIComponents.button(Component.translatable("screen.meridian_origin.choose"),
                ignored -> pick(card));
        button.horizontalSizing(Sizing.fixed(cardWidth));
        button.verticalSizing(Sizing.fixed(BUTTON_HEIGHT));
        button.id("choose-" + card.getId());
        return button;
    }

    private FlowLayout card(OriginCard card) {
        // 一张纸：图标和名字、来历、天赋、天生的麻烦；上下排时「就是它」跟在纸的最后。
        String key = key(card);
        boolean highlighted = picked.filter(card::equals).isPresent();
        int textWidth = cardWidth - 2 * PADDING;
        FlowLayout paper = UIContainers.verticalFlow(Sizing.fixed(cardWidth), Sizing.content());
        paper.surface(Surface.flat(PAPER).and(Surface.outline(highlighted ? PAPER_PICKED_EDGE : PAPER_EDGE)));
        paper.padding(Insets.of(PADDING));
        paper.gap(GAP / 2);
        FlowLayout heading = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.content());
        heading.gap(GAP / 2);
        heading.verticalAlignment(VerticalAlignment.CENTER);
        var icon = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(card.getIcon())));
        heading.child(UIComponents.item(icon));
        heading.child(text(Component.translatable(key + ".name"), TITLE, textWidth - ICON_SIZE - GAP / 2));
        paper.child(heading);
        hook(card).ifPresent(line -> paper.child(text(line, HOOK, textWidth)));
        paper.child(storyPart(story(card), textWidth));
        section(paper, TALENTS, key + ".talent.", card.getTalentLines(), textWidth);
        section(paper, THREATS, key + ".threat.", card.getThreatLines(), textWidth);
        if (!sideBySide && !offer.getChosen()) {
            paper.child(chooseButton(card).margins(Insets.top(GAP / 2)));
        }
        return paper;
    }

    private io.wispforest.owo.ui.core.UIComponent storyPart(Story story, int textWidth) {
        // 来历放得下就是一段字；放不下时装进一个只有这么高的滚动区，右边留出滚动条。
        if (!story.scrolls()) {
            return label(story.lines(), TEXT, textWidth);
        }
        LabelComponent label = label(story.lines(), TEXT, textWidth - STORY_SCROLLBAR_SPACE);
        var scroll = UIContainers.verticalScroll(Sizing.fixed(textWidth), Sizing.fixed(story.shownHeight()), label);
        // 用一直画着的那种滚动条（扁平的那种不动它就淡出）：来历没露全，一眼看得出还能往下滚。
        scroll.scrollbar(io.wispforest.owo.ui.container.ScrollContainer.Scrollbar.vanillaFlat());
        scroll.scrollbarThiccness(STORY_SCROLLBAR_THICKNESS);
        return scroll;
    }

    private void section(FlowLayout paper, String titleKey, String linePrefix, int lines, int textWidth) {
        // 一段界面文字：小标题，下面每条一行；一条都没有时写「无」。
        paper.child(text(Component.translatable(titleKey), SECTION, textWidth).margins(Insets.top(GAP / 2)));
        if (lines == 0) {
            paper.child(text(Component.translatable("screen.meridian_origin.none"), TEXT, textWidth));
        }
        for (int line = 1; line <= lines; line++) {
            paper.child(text(Component.translatable(linePrefix + line), TEXT, textWidth));
        }
    }

    private FlowLayout footer() {
        // 底栏三种样子：选过的只有「合上」；没点选时提醒不能改，可以先不选，还能抽的话多一个「重新抽」；
        // 点选以后问一遍再定。
        FlowLayout bar = UIContainers.horizontalFlow(Sizing.content(), Sizing.content());
        bar.gap(GAP);
        bar.verticalAlignment(VerticalAlignment.CENTER);
        if (offer.getChosen()) {
            bar.child(button("screen.meridian_origin.close", "close", this::onClose));
        } else if (picked.isEmpty()) {
            bar.child(UIComponents.label(Component.translatable("screen.meridian_origin.final")).color(TEXT));
            if (offer.getRerollsLeft() > 0) {
                var reroll = button("screen.meridian_origin.reroll", "reroll", this::reroll);
                reroll.active = !rerolling;
                bar.child(reroll);
                bar.child(UIComponents.label(Component.translatable("screen.meridian_origin.reroll.left",
                        offer.getRerollsLeft())).color(TEXT).id("reroll-left"));
            }
            bar.child(button("screen.meridian_origin.later", "later", this::onClose));
        } else {
            Component name = Component.translatable(key(picked.get()) + ".name");
            bar.child(UIComponents.label(Component.translatable("screen.meridian_origin.confirm", name)).color(TITLE));
            bar.child(button("screen.meridian_origin.confirm.yes", "confirm", this::settle));
            bar.child(button("screen.meridian_origin.confirm.no", "cancel", this::reconsider));
        }
        return bar;
    }

    private static io.wispforest.owo.ui.component.ButtonComponent button(String key, String id, Runnable action) {
        var button = UIComponents.button(Component.translatable(key), ignored -> action.run());
        button.horizontalSizing(Sizing.fixed(BUTTON_WIDTH));
        button.verticalSizing(Sizing.fixed(BUTTON_HEIGHT));
        button.id(id);
        return button;
    }

    private LabelComponent text(Component content, Color color, int width) {
        // 纸上的字按纸的宽度、照中文避头尾折行。
        return label(lines(content, width), color, width);
    }

    private static LabelComponent label(String lines, Color color, int width) {
        // 已经折好行的字，不带阴影；宽度给足，标签不会再折一次。
        LabelComponent label = UIComponents.label(Component.literal(lines)).color(color);
        label.shadow(false /* shadow */);
        label.lineSpacing(LINE_SPACING);
        label.maxWidth(width);
        label.horizontalSizing(Sizing.fixed(width));
        return label;
    }
}
