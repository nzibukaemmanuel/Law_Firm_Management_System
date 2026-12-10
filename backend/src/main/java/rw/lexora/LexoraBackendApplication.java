package rw.lexora;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
// Several modules group their repositories as nested interfaces, which Spring Data skips by default.
@EnableJpaRepositories(considerNestedRepositories = true)
public class LexoraBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(LexoraBackendApplication.class, args);
	}

}
