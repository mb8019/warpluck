package io.github.mb8019.warpluck.gacha;

/**
 * 기록을 불러오는 중간 상태. 기록이 많으면 수십 초 걸리므로 화면에 진행 상황을 보여준다.
 *
 * @param bannerLabel  지금 읽는 배너
 * @param bannerIndex  몇 번째 배너인지 (1부터)
 * @param bannerCount  읽을 배너 수
 * @param page         지금까지 읽은 페이지 수 (이 배너)
 * @param totalRecords 지금까지 받은 기록 수 (전체)
 */
public record FetchProgress(String bannerLabel, int bannerIndex, int bannerCount, int page, int totalRecords) {

    @FunctionalInterface
    public interface Listener {
        void onProgress(FetchProgress progress);

        Listener NONE = progress -> {
        };
    }
}
