package io.github.mb8019.warpluck;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
// 새 리딤코드·쿠폰과 마감 임박 디스코드 알림 (notify.CodeNotifier)
@EnableScheduling
public class WarpLuckApplication {

    public static void main(String[] args) {
        SpringApplication.run(WarpLuckApplication.class, args);
    }
}
