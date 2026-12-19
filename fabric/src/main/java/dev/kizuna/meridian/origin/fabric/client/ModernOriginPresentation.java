package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import net.minecraft.client.Minecraft;

/**
 * 新版出身界面：签筒抽签。重新抽换来的候选交给已经开着的那块界面，旧签收回筒里、新签再发出来；
 * 别的情形（头一回打开、选过以后再看、正盖着印又来了一份）另开一块。
 */
final class ModernOriginPresentation implements OriginPresentation {
    static final ModernOriginPresentation INSTANCE = new ModernOriginPresentation();

    private ModernOriginPresentation() { }

    @Override
    public void show(Minecraft client, OriginOffer offer, OriginActions actions, LotsWording wording) {
        if (client.gui.screen() instanceof OriginLotsScreen open && open.accepts(offer, wording)) {
            open.offered(offer);
        } else {
            client.gui.setScreen(new OriginLotsScreen(offer, actions, wording));
        }
    }
}
