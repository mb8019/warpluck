package io.github.mb8019.warpluck.config;

import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.account.AccountProperties;
import io.github.mb8019.warpluck.bluearchive.BlueArchiveProperties;
import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.codes.RedeemCodeProperties;
import io.github.mb8019.warpluck.endgame.EndgameProperties;
import io.github.mb8019.warpluck.ggst.GgstNewsProperties;
import io.github.mb8019.warpluck.ggst.GgstProperties;
import io.github.mb8019.warpluck.income.HoyoIncomeProperties;
import io.github.mb8019.warpluck.income.WuwaIncomeProperties;
import io.github.mb8019.warpluck.limbus.LimbusProperties;
import io.github.mb8019.warpluck.lostark.LostArkProperties;
import io.github.mb8019.warpluck.maplestory.MapleProperties;
import io.github.mb8019.warpluck.notify.CharacterRevealProperties;
import io.github.mb8019.warpluck.notify.CodeNotifyProperties;
import io.github.mb8019.warpluck.notify.YoutubeNotifyProperties;

@Configuration
public class HttpClientConfig {

    /** 리다이렉트를 따라가지 않아야 화이트리스트 밖 주소로 끌려가지 않는다 */
    @Bean
    RestClient hoyoRestClient(WarpLuckProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.hoyo().timeout()))
                .defaultHeader("User-Agent", "warpluck")
                .build();
    }

    /** Enka는 요청마다 알아볼 수 있는 User-Agent를 보내 달라고 한다 */
    @Bean
    RestClient enkaRestClient(WarpLuckProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.enka().timeout()))
                .baseUrl(properties.enka().baseUrl())
                .defaultHeader("User-Agent", "warpluck/0.2 (gacha luck analyzer; github.com/mb8019/devops)")
                .build();
    }

    /** 리딤코드 목록 (커뮤니티 API) */
    @Bean
    RestClient codesRestClient(RedeemCodeProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (redeem code list; github.com/mb8019/devops)")
                .build();
    }

    /** 블루 아카이브 쿠폰 공지(넥슨 포럼)와 미래시(몰루로그) */
    @Bean
    RestClient blueArchiveRestClient(BlueArchiveProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (coupon list, future schedule; github.com/mb8019/devops)")
                .build();
    }

    /** 특별방송 공지 (HoYoLAB 소식, 넥슨 포럼) */
    @Bean
    RestClient broadcastRestClient(BroadcastProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (special broadcast schedule; github.com/mb8019/devops)")
                .build();
    }

    /** 길티기어 전적 (puddle.farm API) */
    @Bean
    RestClient ggstRestClient(GgstProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .baseUrl(properties.apiUrl())
                .defaultHeader("User-Agent", "warpluck/0.2 (guilty gear player stats; github.com/mb8019/devops)")
                .build();
    }

    /** 길티기어 -Strive- 새소식 (스팀 뉴스 API) */
    @Bean
    RestClient ggstNewsRestClient(GgstNewsProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (guilty gear strive news; github.com/mb8019/devops)")
                .build();
    }

    /** 고난이도 콘텐츠 일정 (HoYoLAB 스타레일 공지) */
    @Bean
    RestClient endgameRestClient(EndgameProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (endgame schedule; github.com/mb8019/devops)")
                .build();
    }

    /** 명조 버전 재화 (공식 사이트의 버전 업데이트 내용 안내) */
    @Bean
    RestClient wuwaIncomeRestClient(WuwaIncomeProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (version income; github.com/mb8019/devops)")
                .build();
    }

    /** 원신 버전 재화 (HoYoLAB 공식 공지의 버전 업데이트 안내) */
    @Bean
    RestClient hoyoIncomeRestClient(HoyoIncomeProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (version income; github.com/mb8019/devops)")
                .build();
    }

    /** 새 코드 디스코드 알림 (웹후크) */
    @Bean
    RestClient notifyRestClient(CodeNotifyProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (new code notifications; github.com/mb8019/devops)")
                .build();
    }

    /** 새 캐릭터 공개 알림 (HoYoLAB 공식 소식) */
    @Bean
    RestClient revealRestClient(CharacterRevealProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (new character notifications; github.com/mb8019/devops)")
                .build();
    }

    /** 림버스 컴퍼니 새 유튜브 영상 (채널 RSS) */
    @Bean
    RestClient youtubeRestClient(YoutubeNotifyProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (new video notifications; github.com/mb8019/devops)")
                .build();
    }

    /** 림버스 컴퍼니 스팀 공지 (스팀 뉴스 API) */
    @Bean
    RestClient steamRestClient(LimbusProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (limbus company news; github.com/mb8019/devops)")
                .build();
    }

    /** 메이플스토리 공지 (넥슨 Open API. 키는 요청마다 헤더로 붙인다) */
    @Bean
    RestClient nexonRestClient(MapleProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (maplestory notices; github.com/mb8019/devops)")
                .build();
    }

    /** 로스트아크 소식 (공식 홈페이지의 이벤트·공지 목록) */
    @Bean
    RestClient lostArkRestClient(LostArkProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (lost ark news; github.com/mb8019/devops)")
                .build();
    }

    /** 디스코드로 로그인 (토큰 교환과 이름 묻기. 비밀값은 요청 본문으로만 보낸다) */
    @Bean
    RestClient accountRestClient(AccountProperties properties) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.timeout()))
                .defaultHeader("User-Agent", "warpluck/0.2 (discord login; github.com/mb8019/devops)")
                .build();
    }

    private static JdkClientHttpRequestFactory requestFactory(Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.getDefault())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);
        return requestFactory;
    }
}
