package dev.kizuna.meridian.origin.fabric.mixin;

import dev.kizuna.meridian.origin.fabric.client.SealQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class SealQueueMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void meridian$waitForSeal(Screen screen, CallbackInfo callback) {
        // 签筒正在盖印时，别的附属要弹的界面先排着，印盖完再开；规矩见 SealQueueRules，不在盖印时原样放行。
        if (SealQueue.intercept(Minecraft.getInstance().gui.screen(), screen)) {
            callback.cancel();
        }
    }
}
