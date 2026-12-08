package dev.kizuna.meridian.origin.fabric.client;

/**
 * 新版出身界面的过场：发牌、等玩家挑、凑近看一张、定下盖印、收走重新抽。只管「现在演到哪一步、演了多少」，
 * 不管画成什么样；画面照 {@link #phase()}、{@link #progress()} 和 {@link #card(int)} 自己摆。
 *
 * <p>过场演着的时候点不动（{@link #interactive()} 为假），所以「重新抽」连点只发得出一次：
 * 点下去就进了收牌，要等服务端的新候选到了、牌重新发完才能再点。发牌中途点一下鼠标可以直接跳到发完。</p>
 */
final class OriginStage {
    /** 各段过场多长，毫秒。每个画面方向给自己的一套。 */
    record Timing(int deal, int stagger, int focus, int clear, int seal) {
        Timing {
            // 时长为零会除零，负数没有意义；错开可以是零（几张牌一起动）。
            if (deal <= 0 || focus <= 0 || clear <= 0 || seal <= 0 || stagger < 0) {
                throw new IllegalArgumentException("过场时长必须是正数：" + deal + "/" + stagger + "/" + focus + "/"
                        + clear + "/" + seal);
            }
        }
    }

    enum Phase {
        /** 牌一张张发上来。 */
        DEALING,
        /** 牌都摆好了，等玩家挑、重新抽或先不选。 */
        IDLE,
        /** 点了一张，它正移到跟前。 */
        FOCUSING,
        /** 一张在跟前，等玩家定下或再想想。 */
        CONFIRMING,
        /** 再想想：跟前那张放回去。 */
        UNFOCUSING,
        /** 重新抽：牌一张张收走。 */
        CLEARING,
        /** 牌收完了，服务端的新候选还没到。 */
        AWAITING,
        /** 定下了：盖印。 */
        SEALING,
        /** 印盖完了，界面可以合上。 */
        DONE
    }

    private static final int NONE = -1;
    private final Timing timing;
    private Phase phase = Phase.DEALING;
    private int cards;
    /** 这一段已经演了多少毫秒。 */
    private int elapsed;
    private int focused = NONE;
    /** 收牌期间到的新候选有几张；没到是 NONE。 */
    private int pending = NONE;

    OriginStage(Timing timing, int cards) {
        this.timing = timing;
        this.cards = cards;
    }

    Phase phase() {
        return phase;
    }

    /** 跟前那张是第几张；没有时是 -1。定下以后一直是它。 */
    int focused() {
        return focused;
    }

    /** 能不能点牌和按钮：只有两处等玩家的地方能。 */
    boolean interactive() {
        return phase == Phase.IDLE || phase == Phase.CONFIRMING;
    }

    /** 这一段整体演了几成，0 到 1；等玩家的两段和演完以后一直是 1。 */
    float progress() {
        int length = length();
        return length == 0 ? 1 : Math.min(1f, (float) elapsed / length);
    }

    /**
     * 第 index 张牌在台面上的程度，0 是还没上来或已经收走，1 是摆好了。
     * 发牌和收牌时一张张错开；其余时候都是 1（收完等新候选时是 0）。
     */
    float card(int index) {
        float moved = Math.clamp((elapsed - index * (float) timing.stagger()) / moving(), 0f, 1f);
        return switch (phase) {
            case DEALING -> moved;
            case CLEARING -> 1 - moved;
            case AWAITING -> 0;
            default -> 1;
        };
    }

    /** 过了 millis 毫秒；一段演完就接下一段，多出来的时间不带过去（下一段从头演）。 */
    void advance(int millis) {
        if (millis <= 0 || length() == 0) {
            return;
        }
        elapsed += millis;
        if (elapsed < length()) {
            return;
        }
        switch (phase) {
            case DEALING, UNFOCUSING -> enter(Phase.IDLE);
            case FOCUSING -> enter(Phase.CONFIRMING);
            case CLEARING -> dealPending();
            case SEALING -> enter(Phase.DONE);
            default -> { }
        }
        if (phase == Phase.IDLE) {
            focused = NONE;
        }
    }

    /** 发牌中途点了一下：不等了，直接摆好。别的时候不管。 */
    boolean skip() {
        if (phase != Phase.DEALING) {
            return false;
        }
        enter(Phase.IDLE);
        return true;
    }

    /** 点了第 index 张：它移到跟前。牌都摆好时能点；已经有一张在跟前时点另一张，直接换成那一张。 */
    boolean focus(int index) {
        boolean switching = phase == Phase.CONFIRMING && index != focused;
        if (phase != Phase.IDLE && !switching || index < 0 || index >= cards) {
            return false;
        }
        focused = index;
        enter(Phase.FOCUSING);
        return true;
    }

    /** 再想想：跟前那张放回去。 */
    boolean unfocus() {
        if (phase != Phase.CONFIRMING) {
            return false;
        }
        enter(Phase.UNFOCUSING);
        return true;
    }

    /** 定下：开始盖印。返回真的那一次才该把选定发给服务端。 */
    boolean confirm() {
        if (phase != Phase.CONFIRMING) {
            return false;
        }
        enter(Phase.SEALING);
        return true;
    }

    /**
     * 重新抽：开始收牌，跟前有一张的话一起收。返回真的那一次才该把请求发给服务端；
     * 收牌和等新候选期间再点都是假。
     */
    boolean reroll() {
        if (!interactive()) {
            return false;
        }
        focused = NONE;
        pending = NONE;
        enter(Phase.CLEARING);
        return true;
    }

    /**
     * 服务端的候选到了，共 count 张。牌还在收就先记着，收完再发；已经收完在等就马上发。
     * 别的时候到的（比如玩家自己用指令重开）也从头发一遍，跟前那张作废；盖印以后到的不理。
     */
    void offered(int count) {
        if (phase == Phase.SEALING || phase == Phase.DONE) {
            return;
        }
        if (phase == Phase.CLEARING) {
            pending = count;
            return;
        }
        cards = count;
        focused = NONE;
        pending = NONE;
        enter(Phase.DEALING);
    }

    /** 缓出：开头快、收尾慢，牌落到位时不生硬。 */
    static float easeOut(float progress) {
        float rest = 1 - Math.clamp(progress, 0f, 1f);
        return 1 - rest * rest * rest;
    }

    /** 缓入缓出：凑近看和放回去用。 */
    static float easeInOut(float progress) {
        float clamped = Math.clamp(progress, 0f, 1f);
        return clamped * clamped * (3 - 2 * clamped);
    }

    private void dealPending() {
        // 牌收完了：新候选已经到了就发，没到就等。
        if (pending == NONE) {
            enter(Phase.AWAITING);
            return;
        }
        cards = pending;
        pending = NONE;
        enter(Phase.DEALING);
    }

    private void enter(Phase next) {
        phase = next;
        elapsed = 0;
    }

    private int moving() {
        // 一张牌自己动多久：发牌、收牌各用各的时长。
        return phase == Phase.CLEARING ? timing.clear() : timing.deal();
    }

    private int length() {
        // 这一段总共多长；等玩家、等服务端和演完的几段没有长度。
        int spread = Math.max(0, cards - 1) * timing.stagger();
        return switch (phase) {
            case DEALING -> timing.deal() + spread;
            case CLEARING -> timing.clear() + spread;
            case FOCUSING, UNFOCUSING -> timing.focus();
            case SEALING -> timing.seal();
            default -> 0;
        };
    }
}
