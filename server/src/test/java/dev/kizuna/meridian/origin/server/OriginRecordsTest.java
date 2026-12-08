package dev.kizuna.meridian.origin.server;

import com.google.protobuf.Any;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginRecord;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import org.junit.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** 出身记录：读写、只能选一次、只能选抽到的、一次性天赋记账、玩家重新抽的次数。 */
public final class OriginRecordsTest {
    private static final List<String> OFFERED = List.of("t:farmer", "t:orphan", "t:apprentice");
    private static final long NOW = 123_456L;
    private static final String GIFT = "t:gift";
    private static final String MARK = "t:mark";

    @Test
    public void recordSurvivesTheBodyProgressRoundTrip() {
        // 写进身体活动、再从身体读回来是同一份；身体上没有这一项时是空记录。
        OriginRecord empty = OriginRecords.read(BodySnapshot.getDefaultInstance());
        assertTrue(empty.getOfferedList().isEmpty());
        assertTrue(empty.getChosen().isEmpty());
        OriginRecord offered = OriginRecords.offered(empty, OFFERED);
        OriginRecord chosen = OriginRecords.chosen(offered, "t:orphan", NOW).orElseThrow();
        OriginRecord granted = OriginRecords.granted(chosen, OriginRecords.grantKeys("t:orphan", List.of(GIFT)).getFirst());
        assertEquals(granted, OriginRecords.read(stored(granted)));
        assertEquals(OFFERED, granted.getOfferedList());
        assertEquals(NOW, granted.getChosenAtMillis());
    }

    @Test
    public void playerChoosesOnceAndOnlyFromWhatWasOffered() {
        // 没抽到的不能选；选过以后再选任何一个都不行，记录不变。
        OriginRecord offered = OriginRecords.offered(OriginRecords.read(BodySnapshot.getDefaultInstance()), OFFERED);
        assertEquals(Optional.empty(), OriginRecords.chosen(offered, "t:convict", NOW));
        OriginRecord chosen = OriginRecords.chosen(offered, "t:farmer", NOW).orElseThrow();
        assertEquals("t:farmer", chosen.getChosen());
        assertEquals(Optional.empty(), OriginRecords.chosen(chosen, "t:orphan", NOW + 1));
        assertEquals(Optional.empty(), OriginRecords.chosen(chosen, "t:farmer", NOW + 1));
    }

    @Test
    public void oneShotTalentsAreBookedOnce() {
        // 发成一条记一条；同一条再记不变。调试重抽清掉候选和选定、轮次加一，已发过的不清。
        OriginRecord offered = OriginRecords.offered(OriginRecords.read(BodySnapshot.getDefaultInstance()), OFFERED);
        OriginRecord chosen = OriginRecords.chosen(offered, "t:orphan", NOW).orElseThrow();
        String key = OriginRecords.grantKeys("t:orphan", List.of(MARK, GIFT)).get(1);
        OriginRecord granted = OriginRecords.granted(chosen, key);
        assertEquals(List.of(key), granted.getGrantedList());
        assertEquals(granted, OriginRecords.granted(granted, key));
        OriginRecord redrawn = OriginRecords.redrawn(granted);
        assertTrue(redrawn.getOfferedList().isEmpty());
        assertTrue(redrawn.getChosen().isEmpty());
        assertEquals(1, redrawn.getDrawRound());
        assertEquals(List.of(key), redrawn.getGrantedList());
    }

    @Test
    public void debugAssignmentIgnoresTheOffer() {
        // 调试指令直接定出身：不看候选，也能盖掉已选的。
        OriginRecord offered = OriginRecords.offered(OriginRecords.read(BodySnapshot.getDefaultInstance()), OFFERED);
        OriginRecord assigned = OriginRecords.assigned(offered, "t:convict", NOW);
        assertEquals("t:convict", assigned.getChosen());
        assertEquals("t:farmer", OriginRecords.assigned(assigned, "t:farmer", NOW).getChosen());
        assertThrows(IllegalArgumentException.class, () -> OriginRecords.assigned(offered, "convict", NOW));
    }

    @Test
    public void damagedRecordsAreRejectedOnReadAndWrite() {
        // 版本不对、不是这种消息、ID 不带命名空间、候选重复、已发记录写错，读和写都报错。
        OriginRecord valid = OriginRecord.newBuilder().setSchemaVersion(OriginRecords.SCHEMA_VERSION).build();
        assertThrows(IllegalArgumentException.class,
                () -> OriginRecords.read(stored(valid.toBuilder().setSchemaVersion(2).build())));
        assertThrows(IllegalArgumentException.class, () -> OriginRecords.read(BodySnapshot.newBuilder()
                .putAddonProgress(OriginRecords.PROGRESS_KEY, Any.pack(BodySnapshot.getDefaultInstance())).build()));
        for (OriginRecord broken : List.of(valid.toBuilder().addOffered("farmer").build(),
                valid.toBuilder().addOffered("t:farmer").addOffered("t:farmer").build(),
                valid.toBuilder().setChosen("Farmer").build(),
                valid.toBuilder().addGranted("t:farmer").build(),
                valid.toBuilder().addGranted("t:farmer#x").build(),
                valid.toBuilder().addGranted("t:farmer#gift#0").build(),
                valid.toBuilder().addGranted("t:farmer#t:gift#x").build(),
                valid.toBuilder().addGranted("t:farmer#t:gift#0#1").build())) {
            assertThrows(IllegalArgumentException.class, () -> OriginRecords.read(stored(broken)));
            assertThrows(IllegalArgumentException.class,
                    () -> OriginRecords.write(BodyActivity.newBuilder(), broken));
        }
        assertFalse(valid.getOfferedList().contains("t:farmer"));
    }

    @Test
    public void grantKeysFollowTheTalentTypeNotItsPosition() {
        // 同一出身里调换不同类型天赋的先后、在前面插一份别的类型，已发那份的记账键不变；同类型按第几份区分。
        List<String> before = OriginRecords.grantKeys("t:orphan", List.of(GIFT, MARK, GIFT));
        List<String> reordered = OriginRecords.grantKeys("t:orphan", List.of(MARK, GIFT, GIFT));
        assertEquals(List.of("t:orphan#t:gift#0", "t:orphan#t:mark#0", "t:orphan#t:gift#1"), before);
        assertEquals(before.get(0), reordered.get(1));
        assertEquals(before.get(1), reordered.get(0));
        assertEquals(before.get(2), reordered.get(2));
        assertEquals(before.getFirst(), OriginRecords.grantKeys("t:orphan", List.of("t:other", GIFT)).get(1));
    }

    @Test
    public void legacyIndexKeysMigrateToTypeKeys() {
        // 旧存档按下标记的账，按出身现在的 talents 换成新写法；别的出身、超出下标的旧记录原样留着，读写都合法。
        OriginRecord legacy = OriginRecord.newBuilder().setSchemaVersion(OriginRecords.SCHEMA_VERSION)
                .addGranted("t:orphan#1").addGranted("t:orphan#7").addGranted("t:retired#0").build();
        OriginRecord migrated = OriginRecords.migrated(OriginRecords.read(stored(legacy)), "t:orphan",
                List.of(MARK, GIFT));
        assertEquals(List.of("t:orphan#t:gift#0", "t:orphan#7", "t:retired#0"), migrated.getGrantedList());
        assertEquals(migrated, OriginRecords.read(stored(migrated)));
        assertEquals(migrated, OriginRecords.migrated(migrated, "t:orphan", List.of(MARK, GIFT)));
        OriginRecord both = legacy.toBuilder().addGranted("t:orphan#t:gift#0").build();
        assertEquals(List.of("t:orphan#t:gift#0", "t:orphan#7", "t:retired#0"),
                OriginRecords.migrated(both, "t:orphan", List.of(MARK, GIFT)).getGrantedList());
    }

    private static BodySnapshot stored(OriginRecord record) {
        // 绕过写入时的核对，直接把一份记录放到身体进度里。
        return BodySnapshot.newBuilder().putAddonProgress(OriginRecords.PROGRESS_KEY, Any.pack(record)).build();
    }

    @Test
    public void rerollCountsOncePerBatchAndStopsAfterChoosing() {
        // 玩家看到第 0 批时重新抽：换成新一批、记一次，原样读写得回来。
        // 同一个批次号再来一次（连点）不换也不多记；选定以后不能再换；调试换轮把次数清零。
        OriginRecord offered = OriginRecords.offered(OriginRecords.read(BodySnapshot.getDefaultInstance()), OFFERED);
        List<String> second = List.of("t:convict", "t:farmer", "t:orphan");
        OriginRecord rerolled = OriginRecords.rerolled(offered, 0, second).orElseThrow();
        assertEquals(second, rerolled.getOfferedList());
        assertEquals(1, rerolled.getRerolls());
        assertEquals(rerolled, OriginRecords.read(stored(rerolled)));
        assertEquals(Optional.empty(), OriginRecords.rerolled(rerolled, 0, OFFERED));
        assertEquals(2, OriginRecords.rerolled(rerolled, 1, OFFERED).orElseThrow().getRerolls());
        OriginRecord chosen = OriginRecords.chosen(rerolled, "t:convict", NOW).orElseThrow();
        assertEquals(Optional.empty(), OriginRecords.rerolled(chosen, 1, OFFERED));
        assertEquals(Optional.empty(), OriginRecords.chosen(rerolled, "t:apprentice", NOW));
        assertEquals(0, OriginRecords.redrawn(rerolled).getRerolls());
        assertThrows(IllegalArgumentException.class, () -> OriginRecords.read(stored(
                rerolled.toBuilder().setRerolls(-1).build())));
    }
}
