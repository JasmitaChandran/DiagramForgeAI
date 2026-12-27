package dev.diagramforge.knowledge;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(scanBasePackages = "dev.diagramforge", exclude = UserDetailsServiceAutoConfiguration.class)
public class KnowledgeApplication {

    public static void main(String[] args) {
        if (args.length == 2 && args[0].equals("--extract")) {
            Extraction.child(args[1]);
            return;
        }
        SpringApplication.run(KnowledgeApplication.class, args);
    }
}
