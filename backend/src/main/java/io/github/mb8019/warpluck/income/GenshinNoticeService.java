package io.github.mb8019.warpluck.income;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** 원신의 버전 업데이트 안내와 점검 예고 (HoYoLAB 공식 공지) */
@Service
public class GenshinNoticeService extends HoyoNoticeService {

    /** HoYoLAB의 원신 번호 */
    private static final int GID = 2;

    @Autowired
    public GenshinNoticeService(RestClient hoyoIncomeRestClient, HoyoIncomeProperties properties) {
        this(hoyoIncomeRestClient, properties, Clock.systemUTC());
    }

    GenshinNoticeService(RestClient restClient, HoyoIncomeProperties properties, Clock clock) {
        super(restClient, properties, properties.genshinEnabled(), "genshin", GID, new GenshinVersionNotice(), clock);
    }
}
