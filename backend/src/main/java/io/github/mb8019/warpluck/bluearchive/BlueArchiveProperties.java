package io.github.mb8019.warpluck.bluearchive;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 블루 아카이브(한국 서버). 기록 API가 없어서 가챠운은 직접 입력하고, 쿠폰과 미래시는 바깥 목록을 받아 둔다.
 *
 * @param enabled         끄면 쿠폰·미래시를 받지 않고 "지금은 볼 수 없어요"로 답한다 (가챠운 계산은 그대로 된다)
 * @param forumUrl        공식 커뮤니티(넥슨 포럼) 주소
 * @param couponBoards    쿠폰 공지를 찾는 게시판 (진행 이벤트, 공지사항)
 * @param couponLookback  이 기간 안에 올라온 공지만 읽는다
 * @param undatedLifetime 사용 기한을 찾지 못한 쿠폰을 공지 뒤 얼마 동안 보여 줄지
 * @param futuresUrl      몰루로그 미래시 데이터 (화면이 받는 것과 같은 데이터)
 * @param refresh         쿠폰 목록을 다시 확인하는 간격
 * @param futuresRefresh  미래시를 다시 받는 간격
 * @param retryAfter      받지 못했을 때 다시 시도하기까지 기다리는 시간
 * @param timeout         요청 제한 시간
 * @param studentImageUrl 함께 배포하는 아이콘에 아직 없는 새 학생의 그림을 받는 곳 (몰루로그가 미래시에 쓰는 학생 그림). 뒤에 "{번호}.webp"를 붙인다
 */
@ConfigurationProperties("warpluck.bluearchive")
public record BlueArchiveProperties(
        boolean enabled,
        String forumUrl,
        List<String> couponBoards,
        Duration couponLookback,
        Duration undatedLifetime,
        String futuresUrl,
        Duration refresh,
        Duration futuresRefresh,
        Duration retryAfter,
        Duration timeout,
        String studentImageUrl) {
}
