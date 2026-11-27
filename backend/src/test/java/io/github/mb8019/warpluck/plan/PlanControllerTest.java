package io.github.mb8019.warpluck.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import io.github.mb8019.warpluck.config.UserFacingException;

class PlanControllerTest {

    private final PlanController controller = new PlanController();

    private static MockHttpServletRequest from(String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(ip);
        return request;
    }

    @Test
    void defaultsToTheFirstBannerAndOneHardPity() {
        PullPlan plan = controller.plan("starrail", null, 0, false, 1, null, from("10.0.0.1"));

        assertThat(plan.banner()).isEqualTo("CHARACTER_EVENT");
        assertThat(plan.pulls()).isEqualTo(90);
        assertThat(plan.banners()).extracting(PullPlan.Option::key).containsExactly("CHARACTER_EVENT", "LIGHT_CONE_EVENT");
        // 배너만 고르면 그 배너의 천장 횟수
        assertThat(controller.plan("starrail", "LIGHT_CONE_EVENT", 0, false, 1, null, from("10.0.0.1")).pulls()).isEqualTo(80);
        assertThat(controller.plan("wuwa", "WEAPON_EVENT", 10, false, 2, 40, from("10.0.0.1")).pulls()).isEqualTo(40);
    }

    @Test
    void unknownGameIsNotFoundAndBadValuesAreBadRequests() {
        assertThatThrownBy(() -> controller.plan("nope", null, 0, false, 1, null, from("10.0.0.2")))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> controller.plan("genshin", "STANDARD", 0, false, 1, null, from("10.0.0.2")))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> controller.plan("genshin", null, 90, false, 1, 10, from("10.0.0.2")))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).isEqualTo("지금 스택은 0~89 사이로 넣어 주세요.");
                });
        assertThatThrownBy(() -> controller.plan("genshin", null, 0, false, 8, 10, from("10.0.0.2"))).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> controller.plan("genshin", null, 0, false, 1, -1, from("10.0.0.2"))).isInstanceOf(UserFacingException.class);
    }

    @Test
    void limitsRequestsPerAddress() {
        for (int i = 0; i < PlanController.REQUESTS_PER_MINUTE; i++) {
            controller.plan("zzz", null, 0, false, 1, 10, from("10.0.0.3"));
        }
        assertThatThrownBy(() -> controller.plan("zzz", null, 0, false, 1, 10, from("10.0.0.3")))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        // 다른 주소는 그대로 쓸 수 있다
        assertThat(controller.plan("zzz", null, 0, false, 1, 10, from("10.0.0.4")).chance()).isBetween(0.0, 1.0);
    }
}
