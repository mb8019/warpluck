package io.github.mb8019.warpluck.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class AccountPropertiesTest {

    private static final String ID = "123456789012345678";
    private static final String SECRET = "AbCdEfGhIjKlMnOpQrStUvWxYz012345";

    private static AccountProperties with(String id, String secret, String site, String authorize, String api) {
        return new AccountProperties(id, secret, site, authorize, api, 90, Duration.ofSeconds(8), 20);
    }

    private static AccountProperties with(String id, String secret) {
        return with(id, secret, "", "https://discord.com/oauth2/authorize", "https://discord.com/api");
    }

    @Test
    void isOnOnlyWithBothValuesShapedRight() {
        assertThat(with(ID, SECRET).enabled()).isTrue();
        assertThat(with(" " + ID + "\n", " " + SECRET + " ").enabled()).isTrue();
        assertThat(with("", "").enabled()).isFalse();
        assertThat(with("", "").misconfigured()).isFalse();
        assertThat(with(null, null).enabled()).isFalse();
        assertThat(with(null, null).misconfigured()).isFalse();
        // 하나만 넣었거나 모양이 틀리면 꺼지고, 설정한 사람에게 알릴 수 있게 따로 구분한다
        for (AccountProperties wrong : new AccountProperties[] {
                with(ID, ""), with("", SECRET), with("my-app", SECRET), with(ID, "short"), with(ID, "has space in the secret value"),
                with(ID, SECRET, "", "http://evil.example/authorize", "https://discord.com/api"),
                with(ID, SECRET, "", "https://discord.com/oauth2/authorize", "ftp://discord.com/api"),
                with(ID, SECRET, "", "", "")}) {
            assertThat(wrong.enabled()).as(wrong.toString()).isFalse();
            assertThat(wrong.misconfigured()).as(wrong.toString()).isTrue();
        }
        // 테스트용 흉내 서버(이 기계·안쪽 망의 http)는 된다
        assertThat(with(ID, SECRET, "", "http://172.17.0.1:9012/oauth2/authorize", "http://172.17.0.1:9012/api").enabled()).isTrue();
        assertThat(with(ID, SECRET, "", "http://localhost:9012/oauth2/authorize", "http://127.0.0.1:9012/api/").apiUrl()).isEqualTo("http://127.0.0.1:9012/api");
        assertThat(with(ID, SECRET, "", "http://8.8.8.8/authorize", "http://172.32.0.1/api").enabled()).isFalse();
    }

    @Test
    void neverPrintsTheSecret() {
        AccountProperties properties = with(ID, SECRET, "https://warpluck.example.com", "https://discord.com/oauth2/authorize", "https://discord.com/api");
        assertThat(properties.toString()).doesNotContain(SECRET).doesNotContain(ID).contains("(가림)");
        assertThat(with("", "").toString()).contains("(없음)");
    }

    @Test
    void cleansTheSiteAddressAndFillsDefaults() {
        assertThat(with(ID, SECRET, " https://warpluck.example.com/ ", "", "").siteUrl()).isEqualTo("https://warpluck.example.com");
        assertThat(with(ID, SECRET, "http://localhost:8000", "", "").siteUrl()).isEqualTo("http://localhost:8000");
        // 경로가 붙었거나 주소가 아닌 값은 없는 것으로 본다
        for (String wrong : new String[] {"https://warpluck.example.com/app", "warpluck.example.com", "javascript:alert(1)", "https://a.example/?x=1", "https://a b"}) {
            assertThat(with(ID, SECRET, wrong, "", "").siteUrl()).as(wrong).isEmpty();
        }
        AccountProperties blank = new AccountProperties(null, null, null, null, null, 0, null, 0);
        assertThat(blank.sessionDays()).isEqualTo(90);
        assertThat(blank.timeout()).isEqualTo(Duration.ofSeconds(8));
        assertThat(blank.loginsPerMinute()).isEqualTo(20);
        assertThat(new AccountProperties(null, null, null, null, null, 5000, null, -3).sessionDays()).isEqualTo(400);
        assertThat(new AccountProperties(null, null, null, null, null, -1, null, -3).sessionDays()).isEqualTo(1);
    }
}
