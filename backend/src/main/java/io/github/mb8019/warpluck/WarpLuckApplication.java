package io.github.mb8019.warpluck;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class WarpLuckApplication {

    public static void main(String[] args) {
        SpringApplication.run(WarpLuckApplication.class, args);
    }
}
