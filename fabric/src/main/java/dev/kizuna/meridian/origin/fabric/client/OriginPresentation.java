package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.inventoryui.workspace.UiVersion;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import net.minecraft.client.Minecraft;

/**
 * 出身界面的一版。界面分新旧两版，玩家在背包里切；每版各有一个实现，收到候选时由客户端入口按玩家眼下用的版本取一个来摆。
 * 两版的差别都收在各自的实现里，别处不按版本分支。
 */
interface OriginPresentation {
    /**
     * 把服务端发来的候选摆出来。界面已经开着时又收到一份（重新抽、指令重开），怎么接由这一版自己定。
     */
    void show(Minecraft client, OriginOffer offer, OriginActions actions, LotsWording wording);

    /** 这一版界面用哪个实现。 */
    static OriginPresentation of(UiVersion version) {
        return switch (version) {
            case CLASSIC -> ClassicOriginPresentation.INSTANCE;
            case MODERN -> ModernOriginPresentation.INSTANCE;
        };
    }
}
