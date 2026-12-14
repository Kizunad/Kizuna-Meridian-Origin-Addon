package dev.kizuna.meridian.origin.fabric.client;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** 录像截帧：在客户端线程把当前画面立刻重画一遍再存图，相邻两刻各一帧（截图的异步回读会跳刻，录过场不能用）。 */
final class OriginFrames {
    private OriginFrames() { }

    static void capture(Minecraft client, Path path) {
        var renderer = client.gameRenderer;
        renderer.update(DeltaTracker.ONE);
        renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
        renderer.render(DeltaTracker.ONE, true /* renderLevel */);
        RenderSystem.getDevice().createCommandEncoder().submit();
        Screenshot.takeScreenshot(renderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(path);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
    }
}
