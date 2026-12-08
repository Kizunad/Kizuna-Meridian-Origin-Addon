package dev.kizuna.meridian.origin.server;

import com.google.protobuf.Any;
import com.google.protobuf.InvalidProtocolBufferException;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginRecord;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 玩家的出身记录存在他唯一身体的 addon_progress 里，不另建玩家账本；这里只做编解码和记录上的规则。 */
public final class OriginRecords {
    public static final String PROGRESS_KEY = "meridian_origin:origin";
    public static final int SCHEMA_VERSION = 1;
    private static final char GRANT_SEPARATOR = '#';
    private static final String INDEX = "\\d+";
    private static final int MAX_INDEX_DIGITS = 6;

    private OriginRecords() {
        // 不在进程里另存一份。
    }

    public static OriginRecord read(BodySnapshot body) {
        // 还没抽过时进度里没有这一项，当成空记录；有但解不开、版本不对、内容不合法都是存档损坏，必须报错。
        Any stored = body.getAddonProgressMap().get(PROGRESS_KEY);
        if (stored == null) {
            return OriginRecord.newBuilder().setSchemaVersion(SCHEMA_VERSION).build();
        }
        OriginRecord record;
        try {
            record = stored.unpack(OriginRecord.class);
        } catch (InvalidProtocolBufferException invalid) {
            throw new IllegalArgumentException(OriginErrors.RECORD_CORRUPT, invalid);
        }
        if (record.getSchemaVersion() != SCHEMA_VERSION) {
            throw OriginErrors.invalid(OriginErrors.RECORD_VERSION, String.valueOf(record.getSchemaVersion()));
        }
        validate(record);
        return record;
    }

    public static void write(BodyActivity.Builder activity, OriginRecord record) {
        // 整份覆盖写入；写之前同样核对，坏记录不落盘。
        validate(record);
        activity.putProgress(PROGRESS_KEY, Any.pack(record));
    }

    public static OriginRecord offered(OriginRecord record, List<String> offered) {
        // 记下抽到的候选。
        return record.toBuilder().clearOffered().addAllOffered(offered).build();
    }

    public static Optional<OriginRecord> chosen(OriginRecord record, String origin, long nowMillis) {
        // 玩家自己选：只能选一次，只能选抽到的那几个。不合规矩时为空，记录不变。
        if (!record.getChosen().isEmpty() || !record.getOfferedList().contains(origin)) {
            return Optional.empty();
        }
        return Optional.of(assigned(record, origin, nowMillis));
    }

    public static OriginRecord assigned(OriginRecord record, String origin, long nowMillis) {
        // 直接定下出身，不看候选；调试指令用。已发过的一次性天赋照旧记着，新出身的另算。
        return record.toBuilder().setChosen(OriginIds.require(origin)).setChosenAtMillis(nowMillis).build();
    }

    public static OriginRecord redrawn(OriginRecord record) {
        // 调试用：清掉候选和选定，轮次加一，下次抽出另一组；已发过的一次性天赋不收回，也不重发。
        // 新的一轮从头算，玩家重新抽过的次数清零。
        return record.toBuilder().clearOffered().clearChosen().clearChosenAtMillis().clearRerolls()
                .setDrawRound(record.getDrawRound() + 1).build();
    }

    public static Optional<OriginRecord> rerolled(OriginRecord record, int batch, List<String> offered) {
        // 玩家自己重新抽：还没选定、而且他看到的那一批就是记录里现在这一批，才换。
        // 批次对不上说明是连点或迟到的旧包，为空，记录不变。
        if (!record.getChosen().isEmpty() || record.getRerolls() != batch) {
            return Optional.empty();
        }
        return Optional.of(record.toBuilder().clearOffered().addAllOffered(offered)
                .setRerolls(record.getRerolls() + 1).build());
    }

    public static List<String> grantKeys(String origin, List<String> talentTypes) {
        // 一次性天赋按「出身 + 天赋类型 + 它是这个出身里第几份同类型天赋」记账：
        // 数据包里调换不同类型天赋的先后、或在中间插一份别的类型，已发的都还认得出来。
        Map<String, Integer> seen = new HashMap<>();
        List<String> keys = new ArrayList<>();
        for (String type : talentTypes) {
            int occurrence = seen.merge(OriginIds.require(type), 1, Integer::sum) - 1;
            keys.add(OriginIds.require(origin) + GRANT_SEPARATOR + type + GRANT_SEPARATOR + occurrence);
        }
        return List.copyOf(keys);
    }

    public static OriginRecord migrated(OriginRecord record, String origin, List<String> talentTypes) {
        // 旧记录按 talents 下标记账（「出身#下标」）。出身还在数据包里时，按现在的 talents 把下标换成新写法；
        // 下标超出现有 talents 的留着不动，免得把认不出的已发记录丢掉。
        List<String> keys = grantKeys(origin, talentTypes);
        String prefix = origin + GRANT_SEPARATOR;
        List<String> next = new ArrayList<>();
        for (String grant : record.getGrantedList()) {
            String rest = grant.startsWith(prefix) ? grant.substring(prefix.length()) : "";
            int index = legacyIndex(rest);
            if (index >= 0 && index < keys.size()) {
                next.add(keys.get(index));
            } else {
                next.add(grant);
            }
        }
        List<String> distinct = List.copyOf(new LinkedHashSet<>(next));
        if (distinct.equals(record.getGrantedList())) {
            return record;
        }
        return record.toBuilder().clearGranted().addAllGranted(distinct).build();
    }

    private static int legacyIndex(String rest) {
        // 旧写法的下标；不是一串数字、或大得不像下标时为 -1。
        if (!rest.matches(INDEX) || rest.length() > MAX_INDEX_DIGITS) {
            return -1;
        }
        return Integer.parseInt(rest);
    }

    public static OriginRecord granted(OriginRecord record, String grantKey) {
        // 发成一条记一条；已经记过的不重复记。
        if (record.getGrantedList().contains(grantKey)) {
            return record;
        }
        return record.toBuilder().addGranted(grantKey).build();
    }

    private static void validate(OriginRecord record) {
        // ID 都带命名空间，候选和已发记录不重复，轮次和重新抽的次数不为负。
        record.getOfferedList().forEach(OriginIds::require);
        if (!record.getChosen().isEmpty()) {
            OriginIds.require(record.getChosen());
        }
        if (new HashSet<>(record.getOfferedList()).size() != record.getOfferedCount()
                || new HashSet<>(record.getGrantedList()).size() != record.getGrantedCount()
                || record.getDrawRound() < 0 || record.getRerolls() < 0 || record.getChosenAtMillis() < 0) {
            throw OriginErrors.invalid(OriginErrors.RECORD_CONTENT, record.toString());
        }
        for (String grant : record.getGrantedList()) {
            if (!validGrant(grant)) {
                throw OriginErrors.invalid(OriginErrors.RECORD_CONTENT, grant);
            }
        }
    }

    private static boolean validGrant(String grant) {
        // 新写法「出身#类型#序号」；旧写法「出身#下标」还会留在没迁移的记录里（比如退役出身的），照样认。
        String[] parts = grant.split(String.valueOf(GRANT_SEPARATOR), -1);
        boolean legacy = parts.length == 2 && parts[1].matches(INDEX);
        boolean typed = parts.length == 3 && OriginIds.valid(parts[1]) && parts[2].matches(INDEX);
        return OriginIds.valid(parts[0]) && (legacy || typed);
    }
}
