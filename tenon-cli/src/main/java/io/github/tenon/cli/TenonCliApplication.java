package io.github.tenon.cli;

import io.github.tenon.core.TenonVersion;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class TenonCliApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(TenonCliApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext ctx = app.run(args)) {
            System.out.println("tenon " + TenonVersion.VERSION);
        }
    }
}
