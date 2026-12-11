package io.github.mb8019.warpluck.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class SiteAddressTest {

    private static SiteAddress with(String siteUrl) {
        return new SiteAddress(new AccountProperties("", "", siteUrl, "", "", 90, Duration.ofSeconds(8), 20));
    }

    private static MockHttpServletRequest from(String host, int port) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName(host);
        request.setServerPort(port);
        return request;
    }

    @Test
    void usesTheConfiguredAddressFirst() {
        SiteAddress address = with("https://warpluck.example.com");
        assertThat(address.of(from("evil.example", 80))).isEqualTo("https://warpluck.example.com");
        assertThat(address.secure(from("localhost", 8000))).isTrue();
        assertThat(with("http://localhost:8000").secure(from("warpluck.example.com", 80))).isFalse();
    }

    @Test
    void guessesFromTheHostOtherwise() {
        SiteAddress address = with("");
        // 공개 사이트는 HTTPS 프록시 뒤에 있어서 요청은 http·80으로 보인다
        assertThat(address.of(from("warpluck.example.com", 80))).isEqualTo("https://warpluck.example.com");
        assertThat(address.of(from("WarpLuck.Example.COM", 8080))).isEqualTo("https://warpluck.example.com");
        assertThat(address.secure(from("warpluck.example.com", 80))).isTrue();
        assertThat(address.of(from("localhost", 8000))).isEqualTo("http://localhost:8000");
        assertThat(address.of(from("localhost", 80))).isEqualTo("http://localhost");
        assertThat(address.of(from("192.168.0.5", 8000))).isEqualTo("http://192.168.0.5:8000");
        assertThat(address.secure(from("localhost", 8000))).isFalse();
        // 호스트에 이상한 글자가 있으면 그대로 쓰지 않는다
        for (String odd : new String[] {"a b", "evil.example/@x", "x\r\nSet-Cookie: a=b", "[::1]", "", "한글.kr"}) {
            assertThat(address.of(from(odd, 8000))).as(odd).isEqualTo("http://localhost:8000");
        }
    }
}
