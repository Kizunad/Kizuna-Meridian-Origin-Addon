package dev.kizuna.meridian.origin.fabric.client;

/**
 * 盖印排队的规矩，不碰游戏类，单测直接验。
 *
 * <ul>
 *   <li>只在签筒正在盖印、盖印开始不到 {@link #HOLD_MILLIS} 毫秒时拦；签筒不在盖印时一概不拦，setScreen 照原样走。</li>
 *   <li>只拦别的附属的界面：原版界面（死亡、暂停、断线、标题等）、合上（null）、同一种抽签的另一块签筒都不拦。</li>
 *   <li>拦下的按先后排队，一个不丢，逐个放出（前一个合上再开后一个）；最晚盖印开始后 {@link #HOLD_MILLIS} 毫秒开始放。</li>
 * </ul>
 */
final class SealQueueRules {
    /** 盖印本身 900 毫秒；超过这么久不管签筒走没走完都放。 */
    static final long HOLD_MILLIS = 2000;

    private SealQueueRules() { }

    /** 这次换界面要不要先排着。elapsed 是盖印开始到现在的毫秒数，还没盖印传负数。 */
    static boolean holds(boolean sealing, long elapsed, boolean closing, boolean vanilla, boolean lots) {
        return sealing && elapsed >= 0 && elapsed < HOLD_MILLIS && !closing && !vanilla && !lots;
    }

    /** 盖印开始以后过了时限：排着的不再等签筒，直接放。 */
    static boolean late(long elapsed) {
        return elapsed < 0 || elapsed >= HOLD_MILLIS;
    }

    /** 类名算不算原版界面。 */
    static boolean vanilla(String className) {
        return className.startsWith("net.minecraft.") || className.startsWith("com.mojang.");
    }
}
