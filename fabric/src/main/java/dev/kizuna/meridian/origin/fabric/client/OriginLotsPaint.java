package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.fabric.client.OriginLotsLayout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * 签筒版出身界面的贴图和画法。贴图都按「两格贴图一格界面像素」做，画的时候把坐标系缩一半、一格贴图对一格，
 * 界面缩放是 4 时一格贴图正好两个物理像素；所以位置可以给到半个界面像素，签移动时不一顿一顿。
 */
final class OriginLotsPaint {
    static final Identifier BACKDROP = texture("backdrop");
    static final Identifier TUBE = texture("tube");
    static final Identifier SLIP = texture("slip");
    static final Identifier PAPER = texture("paper");
    static final Identifier SEAL = texture("seal");
    static final int WHITE = 0xFFFFFFFF;
    static final int TUBE_TEXTURE_WIDTH = 115;
    static final int TUBE_TEXTURE_HEIGHT = 240;
    static final int SLIP_TEXTURE_WIDTH = 44;
    static final int SLIP_TEXTURE_HEIGHT = 300;
    static final int SEAL_TEXTURE_SIZE = 72;
    /** 印在界面上的边长。 */
    static final int SEAL_SIZE = SEAL_TEXTURE_SIZE / 2;
    private static final float HALF = 0.5f;
    private static final int BACKDROP_TEXTURE_WIDTH = 960;
    private static final int BACKDROP_TEXTURE_HEIGHT = 540;
    private static final int PAPER_TEXTURE_WIDTH = 88;
    private static final int PAPER_TEXTURE_HEIGHT = 86;
    /** 纸的四角在贴图上多大；中间那块芯拿来平铺。 */
    private static final int PAPER_CORNER_WIDTH = 16;
    private static final int PAPER_CORNER_HEIGHT = 18;
    private static final int PAPER_CORE_WIDTH = PAPER_TEXTURE_WIDTH - 2 * PAPER_CORNER_WIDTH;
    private static final int PAPER_CORE_HEIGHT = PAPER_TEXTURE_HEIGHT - 2 * PAPER_CORNER_HEIGHT;

    private OriginLotsPaint() {
        // 只有静态画法。
    }

    static void backdrop(GuiGraphicsExtractor graphics, int width, int height) {
        // 整屏底图：等比铺满窗口，多出来的从两边或上下居中裁掉。
        float factor = Math.max(width * 2f / BACKDROP_TEXTURE_WIDTH, height * 2f / BACKDROP_TEXTURE_HEIGHT);
        int shownWidth = Math.min(BACKDROP_TEXTURE_WIDTH, Math.round(width * 2 / factor));
        int shownHeight = Math.min(BACKDROP_TEXTURE_HEIGHT, Math.round(height * 2 / factor));
        graphics.blit(RenderPipelines.GUI_TEXTURED, BACKDROP, 0, 0, (BACKDROP_TEXTURE_WIDTH - shownWidth) / 2f,
                (BACKDROP_TEXTURE_HEIGHT - shownHeight) / 2f, width, height, shownWidth, shownHeight,
                BACKDROP_TEXTURE_WIDTH, BACKDROP_TEXTURE_HEIGHT);
    }

    static void sprite(GuiGraphicsExtractor graphics, Identifier texture, float x, float y, int textureWidth,
                       int textureHeight) {
        sprite(graphics, texture, x, y, textureWidth, textureHeight, 1f, WHITE);
    }

    static void sprite(GuiGraphicsExtractor graphics, Identifier texture, float x, float y, int textureWidth,
                       int textureHeight, float scale, int tint) {
        // 左上角摆在界面坐标 (x, y)，整张贴图按一半大小画；scale 在此之上再放大，绕贴图中心。
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x + textureWidth * HALF / 2, y + textureHeight * HALF / 2);
        pose.scale(HALF * scale);
        pose.translate(-textureWidth / 2f, -textureHeight / 2f);
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, 0, 0, 0f, 0f, textureWidth, textureHeight,
                textureWidth, textureHeight, tint);
        pose.popMatrix();
    }

    static void paper(GuiGraphicsExtractor graphics, Rect box) {
        // 九宫格：四角原样，四边和芯平铺到给的大小。坐标系缩一半以后一格贴图对一格。
        int width = box.width() * 2;
        int height = box.height() * 2;
        int right = width - PAPER_CORNER_WIDTH;
        int bottom = height - PAPER_CORNER_HEIGHT;
        int farU = PAPER_TEXTURE_WIDTH - PAPER_CORNER_WIDTH;
        int farV = PAPER_TEXTURE_HEIGHT - PAPER_CORNER_HEIGHT;
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(box.x(), box.y());
        pose.scale(HALF);
        tile(graphics, PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT, PAPER_CORE_WIDTH, PAPER_CORE_HEIGHT,
                PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT, right, bottom);
        tile(graphics, PAPER_CORNER_WIDTH, 0, PAPER_CORE_WIDTH, PAPER_CORNER_HEIGHT,
                PAPER_CORNER_WIDTH, 0, right, PAPER_CORNER_HEIGHT);
        tile(graphics, PAPER_CORNER_WIDTH, farV, PAPER_CORE_WIDTH, PAPER_CORNER_HEIGHT,
                PAPER_CORNER_WIDTH, bottom, right, height);
        tile(graphics, 0, PAPER_CORNER_HEIGHT, PAPER_CORNER_WIDTH, PAPER_CORE_HEIGHT,
                0, PAPER_CORNER_HEIGHT, PAPER_CORNER_WIDTH, bottom);
        tile(graphics, farU, PAPER_CORNER_HEIGHT, PAPER_CORNER_WIDTH, PAPER_CORE_HEIGHT,
                right, PAPER_CORNER_HEIGHT, width, bottom);
        tile(graphics, 0, 0, PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT, 0, 0, PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT);
        tile(graphics, farU, 0, PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT, right, 0, width, PAPER_CORNER_HEIGHT);
        tile(graphics, 0, farV, PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT, 0, bottom, PAPER_CORNER_WIDTH, height);
        tile(graphics, farU, farV, PAPER_CORNER_WIDTH, PAPER_CORNER_HEIGHT, right, bottom, width, height);
        pose.popMatrix();
    }

    private static void tile(GuiGraphicsExtractor graphics, int u, int v, int pieceWidth, int pieceHeight,
                             int left, int top, int right, int bottom) {
        // 把贴图上的一块从 (left, top) 铺到 (right, bottom)，最后一行一列只画放得下的那一截。
        for (int y = top; y < bottom; y += pieceHeight) {
            for (int x = left; x < right; x += pieceWidth) {
                graphics.blit(RenderPipelines.GUI_TEXTURED, PAPER, x, y, u, v, Math.min(pieceWidth, right - x),
                        Math.min(pieceHeight, bottom - y), PAPER_TEXTURE_WIDTH, PAPER_TEXTURE_HEIGHT);
            }
        }
    }

    static void text(GuiGraphicsExtractor graphics, Font font, String text, float x, float y, int scale, int color,
                     int shadow) {
        // 放大 scale 倍的一行字；shadow 不是零就先在右下一格画一遍影子。
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale);
        if (shadow != 0) {
            graphics.text(font, text, 1, 1, shadow, false /* shadow */);
        }
        graphics.text(font, text, 0, 0, color, false /* shadow */);
        pose.popMatrix();
    }

    static void sideways(GuiGraphicsExtractor graphics, Font font, String text, float right, float top, int scale,
                         int color) {
        // 顺时针转四分之一圈的一行字：从上往下念，字头朝右。(right, top) 是转完以后那一条的右上角。
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(right, top);
        pose.rotate((float) (Math.PI / 2));
        pose.scale(scale);
        graphics.text(font, text, 0, 0, color, false /* shadow */);
        pose.popMatrix();
    }

    static void frame(GuiGraphicsExtractor graphics, float x, float y, float width, float height, int color) {
        // 半个界面像素粗的一圈线。
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(HALF);
        int w = Math.round(width * 2);
        int h = Math.round(height * 2);
        graphics.fill(0, 0, w, 1, color);
        graphics.fill(0, h - 1, w, h, color);
        graphics.fill(0, 1, 1, h - 1, color);
        graphics.fill(w - 1, 1, w, h - 1, color);
        pose.popMatrix();
    }

    private static Identifier texture(String name) {
        return Identifier.fromNamespaceAndPath("meridian_origin", "textures/gui/lots/" + name + ".png");
    }
}
