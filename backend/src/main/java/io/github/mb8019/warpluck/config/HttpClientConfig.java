package io.github.mb8019.warpluck.config;

import java.net.ProxySelector;
import java.net.http.HttpClient;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

    /** 리다이렉트를 따라가지 않아야 화이트리스트 밖 주소로 끌려가지 않는다 */
    @Bean
    RestClient hoyoRestClient(WarpLuckProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.hoyo().timeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.getDefault())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.hoyo().timeout());
        return RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("User-Agent", "warpluck")
                .build();
    }
}
