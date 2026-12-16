package be.cytomine.appengine;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {
    "be.cytomine.appengine",
    "org.cytomine.common.serialization"
})
public class AppEngineApplication {
    public static void main(String[] args) {
        SpringApplication.run(AppEngineApplication.class, args);
    }
}
