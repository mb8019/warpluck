package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class YostarBroadcastsTest {

    @Test
    void picksOnlyFesAndAnniversaryBroadcasts() {
        // 분기 らいぶ SP(가을·여름 시작), 미니 방송, 설문, 픽업·점검 공지는 빠진다. 같은 방송의 실시 결정(564)과 배신 정보(573)는 하나로
        assertThat(YostarBroadcasts.parse(Fixtures.json("yostar-news.json")))
                .extracting(Broadcast::id, Broadcast::region, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl, Broadcast::noticeUrl)
                .containsExactly(
                        tuple("bluearchive-jp-675", "jp", "ブルーアーカイブ5.5周年生放送 ～これが本当のごー！ごー！！です♪～", Instant.parse("2026-07-26T06:00:00Z"),
                                "https://www.youtube.com/live/tQ4z_gAngHc", "https://bluearchive.jp/news/newsJump/675"),
                        tuple("bluearchive-jp-622", "jp", "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day2生中継", Instant.parse("2026-01-18T01:00:00Z"),
                                "https://www.youtube.com/live/kgCwc2EHDgY", "https://bluearchive.jp/news/newsJump/622"),
                        tuple("bluearchive-jp-621", "jp", "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day1生中継", Instant.parse("2026-01-17T01:00:00Z"),
                                "https://www.youtube.com/live/mdafTit0lTA", "https://bluearchive.jp/news/newsJump/621"),
                        tuple("bluearchive-jp-573", "jp", "夏のブルアカらいぶ！さんしゃいんさまーぱーてぃー！SP", Instant.parse("2025-07-19T09:30:00Z"),
                                "https://www.youtube.com/live/yYorFhF3T_Q", "https://bluearchive.jp/news/newsJump/573"));
    }

    @Test
    void recognisesFesTitles() {
        assertThat(YostarBroadcasts.isFes("ブルアカふぇす！～4えばーちゃれんじ♪～ スペシャルステージ Day3生中継")).isTrue();
        assertThat(YostarBroadcasts.isFes("「ブルアカらいぶ！ ふぁーすとあにばSP！～いつもありがとう、先生！～」公式生放送、配信決定！")).isTrue();
        assertThat(YostarBroadcasts.isFes("「ブルーアーカイブ6周年生放送」配信情報！")).isTrue();
        assertThat(YostarBroadcasts.isFes("「ブルーアーカイブ ６ｔｈ ＦＥＳ」生中継")).isTrue();
        assertThat(YostarBroadcasts.isFes("「ブルアカらいぶ！秋の夜長、いかがおすごしですか？SP」配信情報！")).isFalse();
        assertThat(YostarBroadcasts.isFes("「ブルアカらいぶ！みに♪ ～京都出張編～」配信決定！")).isFalse();
        assertThat(YostarBroadcasts.isFes("『ブルーアーカイブ』5th Anniversary 特別アンケート開催")).isFalse();
        assertThat(YostarBroadcasts.isFes("5周年記念楽曲 配信開始！")).isFalse();
        assertThat(YostarBroadcasts.isFes("5周年記念キャンペーン 生放送連動")).isFalse();
        assertThat(YostarBroadcasts.isFes(null)).isFalse();
    }

    @Test
    void readsTheStartFromTheScheduleWithFullWidthCharacters() {
        Instant posted = Instant.parse("2026-07-20T03:00:00Z");
        assertThat(YostarBroadcasts.startsAt("<p>▼配信日時</p><p>2026年7月26日（日）１５：００～２２：３０（予定）</p>", posted)).isEqualTo("2026-07-26T06:00:00Z");
        // 일정 칸이 없으면 본문 첫 시각, 연도가 없으면 공지한 해
        assertThat(YostarBroadcasts.startsAt("<p>7月26日(日) 19:00から</p>", posted)).isEqualTo("2026-07-26T10:00:00Z");
        // 공지보다 한참 전 시각(지난 방송 이야기)은 고르지 않는다
        assertThat(YostarBroadcasts.startsAt("<p>配信日時 2025年7月19日(土) 18:30</p>", posted)).isNull();
        assertThat(YostarBroadcasts.startsAt("<p>配信日時は後日お知らせします</p>", posted)).isNull();
        assertThat(YostarBroadcasts.startsAt(null, posted)).isNull();
    }

    @Test
    void rejectsFailedAnswers() {
        assertThat(YostarBroadcasts.parse(JsonMapper.shared().readTree("{\"meta\":{\"ok\":false},\"data\":{\"rows\":[]}}"))).isNull();
        assertThat(YostarBroadcasts.parse(JsonMapper.shared().readTree("{\"meta\":{\"ok\":true},\"data\":{}}"))).isNull();
        assertThat(YostarBroadcasts.parse(null)).isNull();
        assertThat(YostarBroadcasts.parse(JsonMapper.shared().readTree(
                "{\"meta\":{\"ok\":true},\"data\":{\"rows\":[{\"id\":\"../1\",\"publishTime\":1,\"summary\":\"ブルアカふぇす！生中継\",\"content\":\"\"}]}}"))).isEmpty();
    }

    @Test
    void cleansTitles() {
        assertThat(YostarBroadcasts.cleanTitle("「夏のブルアカらいぶ！あっちっちSP」配信情報！")).isEqualTo("夏のブルアカらいぶ！あっちっちSP");
        assertThat(YostarBroadcasts.cleanTitle("公開生放送「夏のブルアカらいぶ！SP」実施決定！")).isEqualTo("公開生放送「夏のブルアカらいぶ！SP」");
        assertThat(YostarBroadcasts.cleanTitle("ブルアカふぇす！ Day1生中継")).isEqualTo("ブルアカふぇす！ Day1生中継");
    }
}
