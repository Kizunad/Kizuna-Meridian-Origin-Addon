package dev.kizuna.meridian.origin.fabric;

import com.google.protobuf.InvalidProtocolBufferException;
import dev.kizuna.meridian.fabric.ProtobufChannel;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginChoice;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginReroll;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;

/** 三条通道：服务端发候选让客户端开界面，客户端要求重新抽，客户端回选定的出身。 */
public final class OriginNetworking {
    private static final int MAX_OFFER_BYTES = 4096;
    private static final int MAX_CHOICE_BYTES = 512;
    private static final int MAX_REROLL_BYTES = 16;
    public static final ProtobufChannel OFFER = new ProtobufChannel(
            Identifier.fromNamespaceAndPath("meridian_origin", "offer"), MAX_OFFER_BYTES);
    public static final ProtobufChannel CHOOSE = new ProtobufChannel(
            Identifier.fromNamespaceAndPath("meridian_origin", "choose"), MAX_CHOICE_BYTES);

    public static final ProtobufChannel REROLL = new ProtobufChannel(
            Identifier.fromNamespaceAndPath("meridian_origin", "reroll"), MAX_REROLL_BYTES);

    private OriginNetworking() {
        // 只有通道定义和服务端收包。
    }

    static void register(OriginService service) {
        // 通道两端都要登记；选定包只带出身 ID、重新抽的包只带批次，合不合规矩由服务端的记录规则判断。
        OFFER.registerClientbound();
        CHOOSE.registerServerbound();
        REROLL.registerServerbound();
        ServerPlayNetworking.registerGlobalReceiver(REROLL.type(), (payload, context) -> {
            try {
                service.reroll(context.player(), OriginReroll.parseFrom(payload.bytes()).getBatch());
            } catch (InvalidProtocolBufferException invalid) {
                // 解不开的包当没收到。
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(CHOOSE.type(), (payload, context) -> {
            Identifier origin;
            try {
                origin = Identifier.tryParse(OriginChoice.parseFrom(payload.bytes()).getId());
            } catch (InvalidProtocolBufferException invalid) {
                return;
            }
            if (origin != null) {
                service.choose(context.player(), origin);
            }
        });
    }
}
