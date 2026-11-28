package edu.cvmatch;

import edu.cvmatch.seed.SeedCommand;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Entry point. {@code java -jar app.jar} starts the HTTP API;
 * {@code java -jar app.jar seed} prepares the two training users and exits.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CvMatchApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "seed".equals(args[0])) {
            System.exit(runSeed());
        }
        SpringApplication.run(CvMatchApplication.class, args);
    }

    private static int runSeed() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(CvMatchApplication.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .properties("logging.level.root=WARN")
                .run()) {
            return context.getBean(SeedCommand.class).run();
        } catch (RuntimeException e) {
            // Startup failure (for example the database is unavailable): no details, no values.
            System.err.println("seed failed: " + e.getClass().getSimpleName());
            return 1;
        }
    }
}
