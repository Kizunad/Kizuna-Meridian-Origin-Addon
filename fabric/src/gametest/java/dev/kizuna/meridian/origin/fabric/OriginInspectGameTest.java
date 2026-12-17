package dev.kizuna.meridian.origin.fabric;

import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostResponse;
import dev.kizuna.meridian.server.BodyHealthHost;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 出身读玩家身体改走进程内 inspect：同一刻和原来走字节读到的一样；顺带量每次多少毫秒。 */
public final class OriginInspectGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("meridian_origin_test");
    private static final int BENCH_READS = 40;

    @GameTest(maxTicks = 200)
    public void originReadMatchesTheOldByteRead(GameTestHelper context) {
        var testPlayer = new OriginTestPlayer(context, UUID.randomUUID());
        ServerPlayer player = testPlayer.player;
        var bodies = new OriginBodies();
        context.startSequence()
                .thenWaitUntil(() -> context.assertTrue(byteRead(player).isPresent(), "玩家身体还没建好"))
                .thenExecute(() -> {
                    // 同一刻先旧后新、再新后旧，两次都得逐字段相同。
                    Optional<BodySnapshot> old = byteRead(player);
                    Optional<BodySnapshot> fresh = bodies.read(player);
                    context.assertTrue(old.equals(fresh), "新旧读法同一刻读到的身体不同");
                    context.assertTrue(bodies.read(player).equals(byteRead(player)), "反过来读也应相同");
                    double[] byteMs = new double[BENCH_READS];
                    double[] inspectMs = new double[BENCH_READS];
                    for (int index = 0; index < BENCH_READS; index++) {
                        long start = System.nanoTime();
                        byteRead(player);
                        byteMs[index] = (System.nanoTime() - start) / 1e6;
                        start = System.nanoTime();
                        bodies.read(player);
                        inspectMs[index] = (System.nanoTime() - start) / 1e6;
                    }
                    LOGGER.info("ORREAD-BENCH origin player inspect[ms] median={} p90={} bytes[ms] median={} p90={}",
                            percentile(inspectMs, 50), percentile(inspectMs, 90),
                            percentile(byteMs, 50), percentile(byteMs, 90));
                    testPlayer.close();
                })
                .thenSucceed();
    }

    /** 改之前出身读身体的写法，原样留作对照。 */
    private static Optional<BodySnapshot> byteRead(ServerPlayer player) {
        String requestId = UUID.randomUUID().toString();
        byte[] payload = HealthHostProtobuf.encodeRequest(HealthHostRequest.newBuilder()
                .setProtocolVersion(MeridianProtocol.VERSION).setRequestId(requestId)
                .setSubjectId(player.getStringUUID()).setInspect(true /* inspect */).build());
        for (BodyHealthHost host : FabricLoader.getInstance().getEntrypoints("meridian_health_host",
                BodyHealthHost.class)) {
            HealthHostResponse response = HealthHostProtobuf.decodeResponse(host.exchange(payload));
            if (response.getRequestId().equals(requestId) && !response.hasFailure() && response.hasBody()) {
                return Optional.of(response.getBody());
            }
        }
        return Optional.empty();
    }

    private static String percentile(double[] values, int percent) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int index = Math.min(sorted.length - 1, (int) Math.ceil(percent / 100.0 * sorted.length) - 1);
        return String.format("%.3f", sorted[Math.max(0, index)]);
    }
}
