package io.github.mb8019.warpluck.income;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** 젠레스 존 제로의 버전 업데이트 공지 (HoYoLAB 공식 공지) */
@Service
public class ZzzNoticeService extends HoyoNoticeService {

    /** HoYoLAB의 젠레스 번호 */
    private static final int GID = 8;

    @Autowired
    public ZzzNoticeService(RestClient hoyoIncomeRestClient, HoyoIncomeProperties properties) {
        this(hoyoIncomeRestClient, properties, Clock.systemUTC());
    }

    ZzzNoticeService(RestClient restClient, HoyoIncomeProperties properties, Clock clock) {
        super(restClient, properties, properties.zzzEnabled(), "zzz", GID, new ZzzVersionNotice(), clock);
    }
}
