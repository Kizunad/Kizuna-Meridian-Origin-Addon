package dev.kizuna.meridian.origin.fabric.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** 签筒版出身界面上的牌子样按钮：深色底、一圈细边、字居中；鼠标移上去或键盘选中时外面多一圈亮边。 */
final class OriginLotsButton extends Button {
    /** 三种牌子：木牌（重新抽）、朱印（就是它、定下）、素牌（先不选、再想想、合上）。 */
    enum Look {
        WOOD(0xFF4A301E, 0xFF966E3C, 0xFFE8CC8C),
        SEAL(0xFF96241C, 0xFF601410, 0xFFFFECC8),
        PLAIN(0xFF2C2622, 0xFF6E645A, 0xFFD6C8AA);

        private final int fill;
        private final int edge;
        private final int text;

        Look(int fill, int edge, int text) {
            this.fill = fill;
            this.edge = edge;
            this.text = text;
        }
    }

    private static final int LIT = 0xFFF6D682;
    private static final int DISABLED_TEXT = 0xFF8A8076;
    private static final int HIGHLIGHT = 0x28FFFFFF;
    private static final int DIMMED = 0x70000000;
    private final Look look;

    OriginLotsButton(Look look, Component label, int width, int height, Runnable action) {
        super(0, 0, width, height, label, ignored -> action.run(), DEFAULT_NARRATION);
        this.look = look;
    }

    void place(int x, int y) {
        setX(x);
        setY(y);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // 边、底、顶上一道高光、字；按不动时整块压暗，字用灰的。
        int left = getX();
        int top = getY();
        int right = left + getWidth();
        int bottom = top + getHeight();
        if (active && isHoveredOrFocused()) {
            graphics.fill(left - 1, top - 1, right + 1, bottom + 1, LIT);
        }
        graphics.fill(left, top, right, bottom, look.edge);
        graphics.fill(left + 1, top + 1, right - 1, bottom - 1, look.fill);
        graphics.fill(left + 1, top + 1, right - 1, top + 2, HIGHLIGHT);
        var font = Minecraft.getInstance().font;
        graphics.centeredText(font, getMessage(), left + getWidth() / 2, top + (getHeight() - font.lineHeight) / 2 + 1,
                active ? look.text : DISABLED_TEXT);
        if (!active) {
            graphics.fill(left, top, right, bottom, DIMMED);
        }
    }
}
