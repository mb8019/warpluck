package io.github.mb8019.warpluck.game;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.config.WarpLuckProperties.StandardItem;
import io.github.mb8019.warpluck.gacha.GachaRecord;

/** 게임별 상시 최고 등급 아이템 목록. 이벤트 배너에서 여기 있는 아이템이 나오면 픽뚫로 본다. */
@Component
public class StandardPool {

    /** 이벤트 배너에서 나온 최고 등급이 상시 아이템인지 */
    public enum Match {
        /** 상시가 아님 (픽업) */
        NONE,
        /** 상시 아이템: 픽뚫 */
        STANDARD,
        /** 픽뚫일 수도, 자기 복각 픽업일 수도 있음 */
        AMBIGUOUS
    }

    private final Map<String, List<StandardItem>> itemsByGame;

    public StandardPool(WarpLuckProperties properties) {
        this.itemsByGame = Map.copyOf(properties.standardPools());
    }

    /** item_id 또는 이름(한국어·영어)으로 찾는다. 원신 API처럼 item_id가 비어 있어도 이름으로 찾는다 */
    public Match match(Game game, GachaRecord record) {
        Optional<StandardItem> found = itemsByGame.getOrDefault(game.slug(), List.of()).stream()
                .filter(item -> sameId(item, record) || sameName(item, record))
                .findFirst();
        if (found.isEmpty()) {
            return Match.NONE;
        }
        StandardItem item = found.get();
        if (item.since() != null) {
            if (pulledBefore(record, item.since().minusDays(1))) {
                // 상시(또는 초대 후보)에 들어오기 전에는 자기 픽업 배너에서만 나오던 한정이었다
                return Match.NONE;
            }
            if (pulledBefore(record, item.since())) {
                // 기록 시각은 서버 지역 시간이라, 업데이트 당일 기록이 미국 서버(UTC-5)에서는 전날로 찍힌다
                return Match.AMBIGUOUS;
            }
        }
        if (item.ambiguousBefore() != null && pulledBefore(record, item.ambiguousBefore())) {
            // 그 무렵에는 이 상시 아이템이 픽업으로 걸린 배너도 있어서, 픽뚫인지 픽업인지 기록만으로는 알 수 없다
            return Match.AMBIGUOUS;
        }
        return item.ambiguous() ? Match.AMBIGUOUS : Match.STANDARD;
    }

    public List<StandardItem> items(Game game, ItemKind kind) {
        return itemsByGame.getOrDefault(game.slug(), List.of()).stream()
                .filter(item -> item.kind() == kind && !item.ambiguous())
                .toList();
    }

    private static boolean sameId(StandardItem item, GachaRecord record) {
        return item.id() != null && record.itemId() != null && !record.itemId().isBlank() && item.id().equals(record.itemId());
    }

    private static boolean sameName(StandardItem item, GachaRecord record) {
        return record.name() != null && item.names().stream().anyMatch(name -> normalize(name).equals(normalize(record.name())));
    }

    /** 기록 시각은 "yyyy-MM-dd HH:mm:ss"라 앞 10자리로 날짜를 비교한다. 시각이 없으면 최근 기록으로 본다 */
    private static boolean pulledBefore(GachaRecord record, LocalDate date) {
        if (record.time() == null || record.time().length() < 10) {
            return false;
        }
        return record.time().substring(0, 10).compareTo(date.toString()) < 0;
    }

    private static String normalize(String name) {
        return name.strip().replaceAll("\\s+", " ").toLowerCase();
    }
}
