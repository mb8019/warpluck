package io.github.mb8019.warpluck.income;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 버전마다 손으로 넣는 재화 자료 (resources/income/게임.json). 이벤트·스토리·탐사 성옥은 공지에 그림으로만 실려서
 * 위키의 합계를 조사해 넣는다. 파일이 잘못됐으면 서버가 뜨지 않게 해서(테스트에서 걸리게) 틀린 숫자가 나가지 않게 한다.
 */
public final class IncomeTable {

    /** 손으로 넣는 묶음 (나머지 묶음은 서버가 규칙과 공지로 만든다) */
    static final List<String> GROUPS = List.of("event", "story", "explore", "gift");
    /** fixed는 공식 공지에 글로 적힌 숫자 */
    private static final Set<String> BASES = Set.of("fixed", "wiki", "estimate");
    private static final int MAX_JADE = 20_000;

    /**
     * @param asOf  조사한 날 (yyyy-MM-dd)
     * @param items   그 버전의 줄
     * @param unusual 다른 버전의 평균 어림에 넣지 않는 줄의 이름표 (주년 선물처럼 그 버전에만 있는 것)
     */
    public record Entry(String asOf, List<IncomeReport.Item> items, Set<String> unusual) {
    }

    private final Map<String, Entry> versions;

    private IncomeTable(Map<String, Entry> versions) {
        this.versions = versions;
    }

    /** 그 버전의 자료 (없으면 null) */
    public Entry of(String version) {
        return versions.get(version);
    }

    /** 자료가 있는 버전 수 */
    public int size() {
        return versions.size();
    }

    /** 묶음마다 버전 평균 (10 단위로 맞춘다). 자료가 없으면 0 */
    public Map<String, Integer> averages() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String group : GROUPS) {
            long sum = 0;
            for (Entry entry : versions.values()) {
                sum += entry.items().stream().filter(item -> item.group().equals(group) && !entry.unusual().contains(item.id())).mapToInt(IncomeReport.Item::jade).sum();
            }
            out.put(group, versions.isEmpty() ? 0 : (int) (Math.round(sum / (double) versions.size() / 10) * 10));
        }
        return out;
    }

    public static IncomeTable load(String game) {
        String path = "income/" + game + ".json";
        try (InputStream in = IncomeTable.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("missing " + path);
            }
            return parse(JsonMapper.shared().readTree(in.readAllBytes()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static IncomeTable parse(JsonNode root) {
        Map<String, Entry> versions = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> version : root.path("versions").properties()) {
            String name = version.getKey();
            if (!name.matches("\\d{1,2}\\.\\d{1,2}")) {
                throw new IllegalStateException("bad version " + name);
            }
            List<IncomeReport.Item> items = new ArrayList<>();
            Set<String> ids = new java.util.HashSet<>();
            Set<String> unusual = new java.util.HashSet<>();
            for (JsonNode node : version.getValue().path("items")) {
                String id = node.path("id").asString("");
                String group = node.path("group").asString("");
                String label = node.path("label").asString("").strip();
                String basis = node.path("basis").asString("");
                int jade = node.path("jade").asInt(-1);
                int tickets = node.path("tickets").asInt(0);
                if (!id.matches("[a-z0-9-]{1,40}") || !ids.add(id) || !GROUPS.contains(group) || !id.startsWith(group + "-") || label.isEmpty()
                        || label.length() > 60 || !BASES.contains(basis) || jade < 0 || jade > MAX_JADE || tickets < 0 || tickets > 100
                        || jade + tickets == 0
                        // 서버가 스스로 만드는 줄의 이름표와 겹치면 안 된다 (화면이 이름표로 줄을 가린다)
                        || id.equals("gift-login") || id.startsWith("gift-compensation") || id.endsWith("-usual")) {
                    throw new IllegalStateException("bad income item " + name + "/" + id);
                }
                if (node.path("unusual").asBoolean(false)) {
                    unusual.add(id);
                }
                String note = node.path("note").asString("").strip();
                items.add(new IncomeReport.Item(id, group, label, "once", jade, tickets, null, basis, false, instant(node.path("startsAt"), name, id),
                        instant(node.path("endsAt"), name, id), note.isEmpty() ? null : note, List.of()));
            }
            String asOf = version.getValue().path("asOf").asString("");
            if (items.isEmpty() || !asOf.matches("\\d{4}-\\d{2}-\\d{2}")) {
                throw new IllegalStateException("bad income version " + name);
            }
            versions.put(name, new Entry(asOf, List.copyOf(items), Set.copyOf(unusual)));
        }
        return new IncomeTable(Map.copyOf(versions));
    }

    private static Instant instant(JsonNode node, String version, String id) {
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        try {
            return Instant.parse(node.asString(""));
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("bad time in income item " + version + "/" + id);
        }
    }
}
