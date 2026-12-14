package dev.kizuna.meridian.origin.fabric.client;

import com.google.protobuf.InvalidProtocolBufferException;
import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.meridian.origin.fabric.OriginNetworking;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginChoice;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginReroll;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

/** 出身的客户端入口：收到候选就按玩家用的界面版本打开出身界面，玩家选定或要重新抽时发回服务端；换出来的新候选同样走收包这条路。 */
public final class OriginClient implements ClientModInitializer {
    private static final Logger LOGGER = System.getLogger("meridian_origin");
    private static final String SELECTION_OPENED = "MERIDIAN_ORIGIN_SELECTION_OPENED";
    private static final OriginActions ACTIONS = new OriginActions(OriginClient::choose, OriginClient::reroll);

    @Override
    public void onInitializeClient() {
        // 26.2 的收包回调已在客户端主线程上，界面直接打开；解不开的包丢弃。
        SealQueue.register();
        ClientPlayNetworking.registerGlobalReceiver(OriginNetworking.OFFER.type(), (payload, context) -> {
            try {
                OriginOffer offer = OriginOffer.parseFrom(payload.bytes());
                if (offer.getCardsCount() > 0) {
                    // 玩家眼下用的是新版还是旧版界面，就摆哪一版的出身界面。
                    OriginPresentation.of(InventoryUiClient.runtime().uiVersion())
                            .show(Minecraft.getInstance(), offer, ACTIONS);
                    if (!offer.getChosen()) {
                        // 只记录选择页确实打开，不把候选内容写进日志。
                        LOGGER.log(Level.INFO, SELECTION_OPENED);
                    }
                }
            } catch (InvalidProtocolBufferException invalid) {
                // 协议不对的包不开界面。
            }
        });
    }

    private static void choose(String origin) {
        // 选定只发出身 ID，合不合规矩由服务端判断。
        ClientPlayNetworking.send(OriginNetworking.CHOOSE.payload(
                OriginChoice.newBuilder().setId(origin).build().toByteArray()));
    }

    private static void reroll(int batch) {
        // 重新抽只带界面眼下摆着的是第几批；换不换、换成什么由服务端定。
        ClientPlayNetworking.send(OriginNetworking.REROLL.payload(
                OriginReroll.newBuilder().setBatch(batch).build().toByteArray()));
    }
}
