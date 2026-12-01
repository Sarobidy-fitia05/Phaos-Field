package mg.phaos.field;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PhaosFieldApplication {
    public static void main(String[] args) {
        SpringApplication.run(PhaosFieldApplication.class, args);
    }
}
