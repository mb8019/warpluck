package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 계산 요청의 주소당 한도 (바깥에 묻지 않는 계산이라 서비스는 쓰지 않는다) */
class SilverPalaceLimitsTest {

    private final SilverPalaceController controller = new SilverPalaceController(null, null, null, null);

    private static MockHttpServletRequest from(String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(ip);
        return request;
    }

    @Test
    void limitsPlanRequestsPerAddress() {
        for (int i = 0; i < SilverPalaceController.PLAN_REQUESTS_PER_MINUTE; i++) {
            controller.plan(null, 0, 1, 10, from("10.0.0.3"));
        }
        assertThatThrownBy(() -> controller.plan(null, 0, 1, 10, from("10.0.0.3")))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(e.getMessage()).isEqualTo("계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
                });
        // 다른 주소는 그대로 쓸 수 있다
        assertThat(controller.plan(null, 0, 1, 10, from("10.0.0.4")).chance()).isBetween(0.0, 1.0);
    }

    @Test
    void limitsLuckRequestsPerAddress() {
        SilverPalaceLuckRequest request =
                new SilverPalaceLuckRequest(List.of(new SilverPalaceLuckRequest.StackInput("LIMITED_CHARACTER", List.of(40), 3)));
        for (int i = 0; i < SilverPalaceController.LUCK_REQUESTS_PER_MINUTE; i++) {
            controller.luck(request, from("10.0.0.5"));
        }
        assertThatThrownBy(() -> controller.luck(request, from("10.0.0.5")))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        assertThat(controller.luck(request, from("10.0.0.6")).overall()).isNotNull();
    }
}
