package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mb8019.warpluck.codes.RedeemCodes;

/** 설정 파일(application.yml)에 적어 둔 실버 팰리스 코드가 모두 읽히는지 (오타로 조용히 빠지지 않게) */
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.eternalreturn.enabled=false", "warpluck.limbus.enabled=false",
        "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
class SilverPalaceConfiguredCodesTest {

    @Autowired
    private SilverPalaceProperties properties;

    @Test
    void everyConfiguredCodeIsUsable() {
        assertThat(properties.enabled()).isTrue();
        assertThat(properties.redeemUrl()).isEqualTo("https://silverpalace.elementagames.com/special/gift/");
        // 아주 옛날 시각으로 보면 기한이 지난 것도 다 나온다: 설정의 줄 수와 같아야 한다
        List<RedeemCodes.Code> all = new SilverPalaceCodeService(properties, Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC))
                .codes().codes();
        assertThat(all).hasSameSizeAs(properties.codes());
        assertThat(all).allSatisfy(code -> {
            assertThat(code.redeemUrl()).isEqualTo("https://silverpalace.elementagames.com/special/gift/");
            assertThat(code.noticeUrl()).startsWith("https://silverpalace.elementagames.com/");
            assertThat(code.rewards()).isNotEmpty();
        });
    }
}
