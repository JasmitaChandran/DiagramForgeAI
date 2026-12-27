package dev.diagramforge.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(scanBasePackages = "dev.diagramforge", exclude = UserDetailsServiceAutoConfiguration.class)
public class AiOrchestrationApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiOrchestrationApplication.class, args);
    }
}
