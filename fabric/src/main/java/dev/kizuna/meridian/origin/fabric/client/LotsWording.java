package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 签筒界面（新版 {@link OriginLotsScreen}、旧版 {@link OriginScreen}）上的字从哪里来。出身页用 {@link OriginWording}；
 * 别的附属拿同一套界面抽别的东西时自己实现一份，交给 {@link OriginLots#open}。
 *
 * <p>同一种抽签始终用同一个对象：界面靠它认出后到的候选是不是自己的。</p>
 */
public interface LotsWording {
    /**
     * 界面固定文字的语言键前缀，以点结尾。后面要有：title、title.chosen、lots.hint、choose、confirm（%s 是名字）、
     * confirm.yes、confirm.no、final、later、close、none、talents、threats；候选带着重新抽次数时还要 reroll、reroll.left（%s 是次数）。
     */
    String screen();

    /** 竖写在签上、也写在签文纸上的名字。 */
    Component name(OriginCard card);

    /** 名字底下的一行短话；没有就不占行。 */
    Optional<Component> hook(OriginCard card);

    /** 签文正文。 */
    Component story(OriginCard card);

    /** 左栏（小标题是 talents）的各条；空的写「无」。 */
    List<Component> talents(OriginCard card);

    /** 右栏（小标题是 threats）的各条；空的写「无」。 */
    List<Component> threats(OriginCard card);

    /** 160×160 的画像；没有这张图时画候选自己的物品图标。 */
    Identifier portrait(OriginCard card);

    /** 一条固定文字。 */
    default Component text(String part, Object... args) {
        return Component.translatable(screen() + part, args);
    }
}
