package rw.lexora;

import org.springframework.boot.SpringApplication;

public class TestLexoraBackendApplication {

	public static void main(String[] args) {
		SpringApplication.from(LexoraBackendApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
