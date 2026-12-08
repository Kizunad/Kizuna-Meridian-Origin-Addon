package dev.kizuna.meridian.origin.fabric;

import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginOffer;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginRecord;
import dev.kizuna.meridian.origin.server.OriginDraw;
import dev.kizuna.meridian.origin.server.OriginSettings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 玩家自己「重新抽」的整条链：每批三张、重新抽时上一批没出现的出身一定出现、次数用完就不换、连点只算一次、
 * 退出重进还是换过的那一批和剩下的次数、池子里没有别的出身或配置为零时不给换、选定以后不换。
 *
 * <p>正式服务照默认配置跑（能重新抽三次），池子是完整装配里所有模组的出身。要「池子里正好四个出身」的用例另建一个
 * 只留四个测试出身的服务，对同一名玩家走同一套进服和重新抽的入口。</p>
 */
public final class OriginRerollGameTest {
    private static final int TIMEOUT = 300;
    private static final int WAIT_TICKS = 100;
    private static final int RELOG_GAP_TICKS = 3;
    private static final int OFFER_COUNT = 3;
    private static final int REROLLS = OriginSettings.DEFAULT_REROLL_COUNT;
    private static final int UUID_ATTEMPTS = 10_000;
    private static final String PREFIX = OriginTestTypes.NAMESPACE + ":";
    private static final List<String> FOUR = List.of(PREFIX + "apprentice", PREFIX + "farmer", PREFIX + "merchant",
            PREFIX + "orphan");

    @GameTest(maxTicks = TIMEOUT)
    public void rerollDealsThreeOtherOriginsAndCountsDown(GameTestHelper context) {
        // 进服第一批：三张、第 0 批、还能抽三次。重新抽：仍是三张不重复、同组至多一个，
        // 池子够大所以三张全是上一批没有的；批次加一、次数减一，记录和发出去的一致。
        var fixture = new OriginTestPlayer(context, UUID.randomUUID());
        await(context, () -> !fixture.offers().isEmpty(), "进服没有收到出身候选", () -> {
            try (fixture) {
                OriginOffer first = fixture.offers().getFirst();
                context.assertTrue(first.getCardsCount() == OFFER_COUNT && first.getBatch() == 0
                        && first.getRerollsLeft() == REROLLS, "第一批不是三张、第 0 批、可换三次：" + first);
                fixture.reroll(first.getBatch());
                context.assertTrue(fixture.offers().size() == 2, "重新抽以后应当恰好再发一份候选");
                OriginOffer second = fixture.offers().getLast();
                List<String> before = ids(first);
                List<String> after = ids(second);
                context.assertTrue(new HashSet<>(after).size() == OFFER_COUNT, "新一批不是三个不同的出身：" + after);
                context.assertTrue(after.stream().noneMatch(before::contains),
                        "池子里有足够多别的出身，新一批却留了上一批的：" + before + " -> " + after);
                context.assertTrue(after.stream().filter(origin -> origin.startsWith(PREFIX + "spirit_")).count() <= 1,
                        "换出来的一批同组出了不止一个：" + after);
                context.assertTrue(!second.getChosen() && second.getBatch() == 1
                        && second.getRerollsLeft() == REROLLS - 1, "批次或剩余次数不对：" + second);
                OriginRecord record = fixture.record();
                context.assertTrue(record.getOfferedList().equals(after) && record.getRerolls() == 1
                        && record.getChosen().isEmpty() && record.getDrawRound() == 0, "记录和新一批不一致：" + record);
            }
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void withFourOriginsEveryRerollBringsBackTheMissingOne(GameTestHelper context) {
        // 池子里正好四个出身、一次抽三个：每重新抽，上一批没出现的那一个都在新一批里。
        var fixture = new OriginTestPlayer(context, UUID.randomUUID());
        OriginService four = only(FOUR, REROLLS);
        await(context, () -> !fixture.offers().isEmpty(), "进服没有收到出身候选", () -> {
            try (fixture) {
                four.join(fixture.player);
                four.tick(context.getLevel().getServer());
                OriginOffer shown = fixture.offers().getLast();
                context.assertTrue(FOUR.containsAll(ids(shown)) && shown.getCardsCount() == OFFER_COUNT
                        && shown.getRerollsLeft() == REROLLS, "只留四个出身时第一批不对：" + shown);
                for (int turn = 0; turn < REROLLS; turn++) {
                    List<String> before = ids(fixture.offers().getLast());
                    String missing = FOUR.stream().filter(origin -> !before.contains(origin)).findFirst()
                            .orElseThrow();
                    context.assertTrue(four.reroll(fixture.player, fixture.offers().getLast().getBatch()),
                            "第 " + (turn + 1) + " 次重新抽没换成");
                    List<String> after = ids(fixture.offers().getLast());
                    context.assertTrue(after.contains(missing) && new HashSet<>(after).size() == OFFER_COUNT
                            && FOUR.containsAll(after), "上一批没出现的 " + missing + " 没出现在新一批：" + after);
                }
            }
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void rerollStopsWhenTheCountIsUsedUp(GameTestHelper context) {
        // 换满三次以后界面收到的剩余次数是零；再发「重新抽」不换、不多记，回的还是现在这一批。
        var fixture = new OriginTestPlayer(context, UUID.randomUUID());
        await(context, () -> !fixture.offers().isEmpty(), "进服没有收到出身候选", () -> {
            try (fixture) {
                for (int turn = 1; turn <= REROLLS; turn++) {
                    fixture.reroll(fixture.offers().getLast().getBatch());
                    OriginOffer shown = fixture.offers().getLast();
                    context.assertTrue(shown.getBatch() == turn && shown.getRerollsLeft() == REROLLS - turn,
                            "第 " + turn + " 次重新抽以后的批次或剩余次数不对：" + shown);
                }
                OriginOffer last = fixture.offers().getLast();
                int sent = fixture.offers().size();
                fixture.reroll(last.getBatch());
                context.assertTrue(fixture.offers().size() == sent + 1 && fixture.offers().getLast().equals(last),
                        "次数用完以后应当原样回现在这一批：" + fixture.offers().getLast());
                OriginRecord record = fixture.record();
                context.assertTrue(record.getRerolls() == REROLLS && record.getOfferedList().equals(ids(last))
                        && record.getChosen().isEmpty(), "次数用完以后记录还在变：" + record);
            }
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void repeatedOrStaleRerollPacketsCountOnce(GameTestHelper context) {
        // 连点：同一个批次号的包来两次，只换一次、只扣一次，第二个包回的是已经换好的那一批。
        // 批次号对不上的旧包、乱写的批次号同样不换。
        var fixture = new OriginTestPlayer(context, UUID.randomUUID());
        await(context, () -> !fixture.offers().isEmpty(), "进服没有收到出身候选", () -> {
            try (fixture) {
                fixture.reroll(0);
                OriginOffer second = fixture.offers().getLast();
                fixture.reroll(0);
                fixture.reroll(7);
                fixture.reroll(-1);
                context.assertTrue(fixture.offers().size() == 5 && fixture.offers().subList(2, 5).stream()
                        .allMatch(second::equals), "重复的包应当只回已经换好的那一批：" + fixture.offers());
                OriginRecord record = fixture.record();
                context.assertTrue(record.getRerolls() == 1 && record.getOfferedList().equals(ids(second)),
                        "重复的包多扣了次数或又换了一批：" + record);
            }
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void rerolledBatchAndCountSurviveRelog(GameTestHelper context) {
        // 换过两次以后退出重进：收到的还是换好的那一批、第 2 批、剩一次；刚换走的那一批的出身选不了，这一批的能选。
        // 选定以后再发「重新抽」，不换也不回包。三批都和照同一个种子算出来的一样：结果只由服务端定。
        List<List<String>> batches = new ArrayList<>();
        UUID id = steadyAfterRerolls(context, 2, batches);
        var first = new OriginTestPlayer(context, id);
        await(context, () -> !first.offers().isEmpty(), "进服没有收到出身候选", () -> {
            OriginOffer kept;
            String stale;
            try (first) {
                first.reroll(0);
                // 换掉的出身取刚换走的那一批里的：池子比两批加起来还大，它不会马上又被抽回来。
                // （再往前那一批的出身可以回来，不能拿来当「选不了的」。）
                stale = ids(first.offers().getLast()).getFirst();
                first.reroll(1);
                kept = first.offers().getLast();
                context.assertTrue(first.offers().stream().map(OriginRerollGameTest::ids).toList().equals(batches),
                        "发出去的三批和按种子算的不一样：" + first.offers() + " 应当是 " + batches);
                context.assertTrue(kept.getBatch() == 2 && kept.getRerollsLeft() == REROLLS - 2
                        && !ids(kept).contains(stale), "两次重新抽以后的候选不对：" + kept);
            }
            context.runAfterDelay(RELOG_GAP_TICKS, () -> {
                var second = new OriginTestPlayer(context, id);
                await(context, () -> !second.offers().isEmpty(), "重进没有再收到候选", () -> {
                    try (second) {
                        context.assertTrue(second.offers().size() == 1 && second.offers().getFirst().equals(kept),
                                "重进收到的不是换好的那一批：" + second.offers() + " 原来是 " + kept);
                        context.assertTrue(second.record().getRerolls() == 2, "重进以后重新抽的次数丢了");
                        second.choose(stale);
                        context.assertTrue(second.record().getChosen().isEmpty(), "选到了已经换掉的出身 " + stale);
                        String pick = steady(ids(kept)).getFirst();
                        second.choose(pick);
                        context.assertTrue(second.record().getChosen().equals(pick), "换好的这一批里的出身选不了");
                        second.reroll(2);
                        OriginRecord record = second.record();
                        context.assertTrue(second.offers().size() == 1 && record.getRerolls() == 2
                                && record.getChosen().equals(pick) && record.getOfferedList().equals(ids(kept)),
                                "选定以后还能重新抽：" + record);
                    }
                    context.succeed();
                });
            });
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void noRerollWhenThePoolHasNothingElseOrTheCountIsZero(GameTestHelper context) {
        // 池子里只有抽到的这三个：界面收到的剩余次数是零，发「重新抽」也不换。
        // 池子够、但配置成零次：同样是零、不换。
        var fixture = new OriginTestPlayer(context, UUID.randomUUID());
        OriginService three = only(FOUR.subList(0, OFFER_COUNT), REROLLS);
        OriginService never = only(FOUR, 0 /* rerollCount */);
        await(context, () -> !fixture.offers().isEmpty(), "进服没有收到出身候选", () -> {
            try (fixture) {
                for (OriginService service : List.of(three, never)) {
                    service.join(fixture.player);
                    service.tick(context.getLevel().getServer());
                    OriginOffer shown = fixture.offers().getLast();
                    context.assertTrue(shown.getCardsCount() == OFFER_COUNT && shown.getRerollsLeft() == 0,
                            "不能重新抽的时候剩余次数应当是零：" + shown);
                    context.assertTrue(!service.reroll(fixture.player, shown.getBatch())
                            && fixture.record().getOfferedList().equals(ids(shown))
                            && fixture.record().getRerolls() == 0, "不能重新抽的时候还是换了：" + fixture.record());
                }
            }
            context.succeed();
        });
    }

    private static OriginService only(List<String> kept, int rerollCount) {
        // 另建一个服务：除了 kept 以外的出身全停用，重新抽的次数照给的来；数据包和身体存取都用正式的。
        Set<String> disabled = Origins.all().keySet().stream().map(Identifier::toString)
                .filter(origin -> !kept.contains(origin)).collect(Collectors.toSet());
        return new OriginService(new OriginSettings(true /* selection */, OFFER_COUNT, rerollCount, disabled),
                OriginFabric.definitions(), new OriginBodies());
    }

    private static List<String> steady(List<String> offered) {
        // 一选就能发成礼物的测试出身；别的模组的正式出身和「第一次发不成」的那个不拿来选。
        return offered.stream().filter(FOUR::contains).toList();
    }

    private static UUID steadyAfterRerolls(GameTestHelper context, int rerolls, List<List<String>> batches) {
        // 抽选只看世界种子、玩家 UUID、轮次和重新抽的次数：照框架同一个抽法先算，
        // 挑一个换过 rerolls 次（至少一次）以后那一批里有测试出身可选的玩家，并把每一批记进 batches。
        List<OriginDraw.Candidate> candidates = Origins.all().values().stream()
                .map(origin -> new OriginDraw.Candidate(origin.id().toString(), origin.weight(), origin.group()))
                .toList();
        long worldSeed = context.getLevel().getServer().overworld().getSeed();
        for (int attempt = 0; attempt < UUID_ATTEMPTS; attempt++) {
            UUID id = UUID.randomUUID();
            batches.clear();
            batches.add(OriginDraw.draw(candidates, OFFER_COUNT, OriginDraw.seed(worldSeed, id, 0 /* round */)));
            for (int reroll = 1; reroll <= rerolls; reroll++) {
                batches.add(OriginDraw.reroll(batches.getLast(), candidates, OFFER_COUNT,
                        OriginDraw.seed(worldSeed, id, 0 /* round */, reroll)));
            }
            // 最后一批里得有测试出身可选，而且和它前一批没有重的（同组互斥有时会让新一批留一个旧的，那样的玩家不要）。
            boolean disjoint = batches.getLast().stream().noneMatch(batches.get(batches.size() - 2)::contains);
            if (!steady(batches.getLast()).isEmpty() && disjoint) {
                return id;
            }
        }
        throw context.assertionException(Component.literal("找不到换过 " + rerolls + " 次以后能选测试出身的玩家"));
    }

    private static List<String> ids(OriginOffer offer) {
        return offer.getCardsList().stream().map(OriginCard::getId).toList();
    }

    private static void await(GameTestHelper context, BooleanSupplier condition, String failure, Runnable next) {
        await(context, WAIT_TICKS, condition, failure, next);
    }

    private static void await(GameTestHelper context, int ticks, BooleanSupplier condition, String failure,
                              Runnable next) {
        // 每 tick 看一次，条件满足就往下走，到期还不满足就失败。
        if (condition.getAsBoolean()) {
            next.run();
        } else if (ticks == 0) {
            throw context.assertionException(Component.literal(failure));
        } else {
            context.runAfterDelay(1, () -> await(context, ticks - 1, condition, failure, next));
        }
    }
}
