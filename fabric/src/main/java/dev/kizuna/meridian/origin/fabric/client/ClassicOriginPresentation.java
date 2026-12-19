package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import net.minecraft.client.Minecraft;

/** 旧版出身界面：几张并排的中性底色的纸。每收到一份候选就换上一个新的界面。 */
final class ClassicOriginPresentation implements OriginPresentation {
    static final ClassicOriginPresentation INSTANCE = new ClassicOriginPresentation();

    private ClassicOriginPresentation() { }

    @Override
    public void show(Minecraft client, OriginOffer offer, OriginActions actions, LotsWording wording) {
        client.gui.setScreen(new OriginScreen(offer, actions, wording));
    }
}
