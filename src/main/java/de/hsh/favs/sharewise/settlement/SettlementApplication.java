package de.hsh.favs.sharewise.settlement;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The ShareWise settlement service: the group ledgers, the settlement payments and a read
 * copy of the memberships (docs/MOVING.md). Scheduling runs the deadline of the group's
 * check ({@code PaymentCheckDeadline}).
 */
@SpringBootApplication
@EnableScheduling
public class SettlementApplication {

	public static void main(String[] args) {
		SpringApplication.run(SettlementApplication.class, args);
	}

}
