package io.github.tenon.cli;

import io.github.tenon.core.TenonVersion;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class TenonCliApplication {

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.flush();
            System.err.flush();
        }, "tenon-shutdown"));
        SpringApplication app = new SpringApplication(TenonCliApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        ConfigurableApplicationContext ctx = app.run(args);
        int exitCode = ctx.getBean(CliRunner.class).run(args);
        System.exit(SpringApplication.exit(ctx, () -> exitCode));
    }
}
