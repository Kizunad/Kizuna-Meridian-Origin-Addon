package dev.kizuna.meridian.origin.fabric.client;

import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 出身页的字：都按出身 ID 取语言键 {@code origin.<命名空间>.<路径>.*}。 */
final class OriginWording implements LotsWording {
    static final OriginWording INSTANCE = new OriginWording();

    private OriginWording() { }

    @Override
    public String screen() {
        return "screen.meridian_origin.";
    }

    @Override
    public Component name(OriginCard card) {
        return Component.translatable(key(card) + ".name");
    }

    @Override
    public Optional<Component> hook(OriginCard card) {
        // 出身包在语言文件里写了 origin.命名空间.名字.hook 才有这一行；没写的出身不占行。
        // 只是一句不点破的来历；这一生悬着的那桩事，要开局后由世界里的人或物透露。
        String key = key(card) + ".hook";
        return Language.getInstance().has(key) ? Optional.of(Component.translatable(key)) : Optional.empty();
    }

    @Override
    public Component story(OriginCard card) {
        return Component.translatable(key(card) + ".story");
    }

    @Override
    public List<Component> talents(OriginCard card) {
        return numbered(key(card) + ".talent.", card.getTalentLines());
    }

    @Override
    public List<Component> threats(OriginCard card) {
        return numbered(key(card) + ".threat.", card.getThreatLines());
    }

    @Override
    public Identifier portrait(OriginCard card) {
        Identifier id = Identifier.parse(card.getId());
        return Identifier.fromNamespaceAndPath(id.getNamespace(), "textures/gui/origin/" + id.getPath() + ".png");
    }

    private static List<Component> numbered(String prefix, int count) {
        // 序号从 1 起。
        return IntStream.rangeClosed(1, count).mapToObj(line -> (Component) Component.translatable(prefix + line))
                .toList();
    }

    private static String key(OriginCard card) {
        Identifier id = Identifier.parse(card.getId());
        return "origin." + id.getNamespace() + "." + id.getPath();
    }
}
