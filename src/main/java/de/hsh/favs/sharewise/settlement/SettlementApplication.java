package de.hsh.favs.sharewise.settlement;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The ShareWise settlement service. Until the settlement module of the modulith is moved
 * in it holds only the set-up of the service template (docs/MOVING.md).
 */
@SpringBootApplication
public class SettlementApplication {

	public static void main(String[] args) {
		SpringApplication.run(SettlementApplication.class, args);
	}

}
