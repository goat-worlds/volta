package ci.volta.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class VoltaBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(VoltaBackendApplication.class, args);
	}

}
