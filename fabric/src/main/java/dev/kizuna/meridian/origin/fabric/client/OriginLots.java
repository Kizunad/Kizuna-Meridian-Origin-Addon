package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import net.minecraft.client.Minecraft;

/** 对别的附属公开的签筒界面入口：给候选、动作和文字，按玩家眼下用的界面版本摆出新版签筒或旧版纸卡。只在客户端线程用。 */
public final class OriginLots {
    private OriginLots() { }

    /**
     * 打开界面；同一种抽签的界面已经开着、还能接新候选时，交给开着的那块。别的抽签正在盖印时排在它后面开。
     *
     * @param offer 候选至少一张；每张的 ID 是 namespace:path，图标是物品 ID
     */
    public static void open(OriginOffer offer, OriginActions actions, LotsWording wording) {
        OriginPresentation.of(InventoryUiClient.runtime().uiVersion())
                .show(Minecraft.getInstance(), offer, actions, wording);
    }
}
