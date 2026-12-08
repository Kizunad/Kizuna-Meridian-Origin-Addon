package dev.kizuna.meridian.origin.fabric.client;

/**
 * 签筒版出身界面各样东西摆在哪：左下一只签筒，筒右边立着抽出来的几支签，再往右是摊开的签文纸，最底下一条底栏。
 * 只按窗口大小和签的支数算位置，不碰 Minecraft，单测直接核对。单位是界面像素。
 *
 * <p>窗口窄得放不下签筒时不画签筒，签靠左摆；签多得把纸挤得太窄时，签与签叠着摆，纸至少留够宽度。</p>
 *
 * @param tube 签筒的位置；窗口太窄不画签筒时是空的（宽高为零）
 * @param slipPitch 相邻两支签左边相隔多少
 * @param paper 签文纸
 * @param inner 纸上能写字的范围（去掉四边的花边）
 */
record OriginLotsLayout(int width, int height, int cards, Rect tube, int slipsX, int slipPitch, Rect paper,
                        Rect inner) {
    static final int MARGIN = 10;
    static final int FOOTER_HEIGHT = 26;
    static final int TUBE_WIDTH = 58;
    static final int TUBE_HEIGHT = 120;
    static final int SLIP_WIDTH = 22;
    static final int SLIP_HEIGHT = 150;
    static final int SLIP_GAP = 5;
    static final int SLIP_Y = 27;
    /** 点中的那支签往上提这么多。 */
    static final int SLIP_LIFT = 8;
    static final int PAPER_Y = 20;
    static final int PAPER_BORDER = 13;
    static final int BUTTON_WIDTH = 52;
    static final int BUTTON_HEIGHT = 16;
    /** 窗口不到这么宽就不画签筒。 */
    private static final int TUBE_MIN_WIDTH = 400;
    private static final int NARROW_MARGIN = 8;
    private static final int TUBE_TO_SLIPS = 14;
    private static final int SLIPS_TO_PAPER = 5;
    private static final int PAPER_BOTTOM_GAP = 2;
    /** 纸至少这么宽：放得下画像和旁边一栏字。 */
    private static final int MIN_PAPER_WIDTH = 190;
    private static final int MIN_SLIP_PITCH = 6;

    /** 一块矩形。 */
    record Rect(int x, int y, int width, int height) {
        int right() {
            return x + width;
        }

        int bottom() {
            return y + height;
        }

        boolean contains(double pointX, double pointY) {
            return pointX >= x && pointX < right() && pointY >= y && pointY < bottom();
        }

        boolean overlaps(Rect other) {
            return x < other.right() && other.x < right() && y < other.bottom() && other.y < bottom();
        }
    }

    static OriginLotsLayout of(int width, int height, int cards) {
        // 签筒在左下，签从筒右边排起；纸占掉剩下的宽度。纸太窄就把签叠起来让地方。
        boolean withTube = width >= TUBE_MIN_WIDTH;
        Rect tube = withTube
                ? new Rect(MARGIN, height - FOOTER_HEIGHT - 4 - TUBE_HEIGHT, TUBE_WIDTH, TUBE_HEIGHT)
                : new Rect(NARROW_MARGIN, height - FOOTER_HEIGHT, 0, 0);
        int slipsX = withTube ? tube.right() + TUBE_TO_SLIPS : NARROW_MARGIN;
        int pitch = SLIP_WIDTH + SLIP_GAP;
        int room = width - MARGIN - MIN_PAPER_WIDTH - SLIPS_TO_PAPER - slipsX;
        if (cards > 1 && (cards - 1) * pitch + SLIP_WIDTH > room) {
            pitch = Math.max(MIN_SLIP_PITCH, (room - SLIP_WIDTH) / (cards - 1));
        }
        int paperX = slipsX + (cards - 1) * pitch + SLIP_WIDTH + SLIPS_TO_PAPER;
        Rect paper = new Rect(paperX, PAPER_Y, width - MARGIN - paperX,
                height - FOOTER_HEIGHT - PAPER_BOTTOM_GAP - PAPER_Y);
        Rect inner = new Rect(paper.x() + PAPER_BORDER, paper.y() + PAPER_BORDER,
                paper.width() - 2 * PAPER_BORDER, paper.height() - 2 * PAPER_BORDER);
        return new OriginLotsLayout(width, height, cards, tube, slipsX, pitch, paper, inner);
    }

    boolean hasTube() {
        return tube.width() > 0;
    }

    /** 第 index 支签立好以后的位置（没提起来时）。 */
    Rect slip(int index) {
        return new Rect(slipsX + index * slipPitch, SLIP_Y, SLIP_WIDTH, SLIP_HEIGHT);
    }

    /** 底栏那一条。 */
    Rect footer() {
        return new Rect(0, height - FOOTER_HEIGHT, width, FOOTER_HEIGHT);
    }

    /** 底栏左边的「重新抽」：有签筒时摆在筒正下方。 */
    Rect rerollButton() {
        int x = hasTube() ? Math.max(MARGIN, tube.x() + (tube.width() - BUTTON_WIDTH) / 2) : NARROW_MARGIN;
        return new Rect(x, buttonY(), BUTTON_WIDTH, BUTTON_HEIGHT);
    }

    /** 底栏右边的「先不选」或「合上」。 */
    Rect closeButton() {
        return new Rect(width - MARGIN - BUTTON_WIDTH, buttonY(), BUTTON_WIDTH, BUTTON_HEIGHT);
    }

    private int buttonY() {
        return height - FOOTER_HEIGHT + (FOOTER_HEIGHT - BUTTON_HEIGHT) / 2;
    }
}
