package de.hsh.favs.sharewise.settlement.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.MutableClock;
import de.hsh.favs.sharewise.settlement.People;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.application.GroupLedgerService;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * API contract of {@code GET /me/settlement-payments}: the inbox of PENDING payments the
 * caller (the creditor) still has to answer.
 */
@ServiceIntegrationTest
class MySettlementPaymentsControllerTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	Scenario scenario;

	@Autowired
	JsonMapper json;

	@Autowired
	GroupLedgerService ledgers;

	@Autowired
	MutableClock clock;

	@BeforeEach
	void resetClock() {
		clock.reset();
	}

	@Test
	void aPaymentTheGroupAgreedToIsInTheCreditorsInboxACheckingOneIsNot() throws Exception {
		// given bob owes alice 50.00 and reports a payment
		var settlement = new SettlementRequests(mvc, json, scenario);
		Person alice = Person.signUp("Alice");
		Person bob = Person.signUp("Bob");
		UUID group = scenario.groupWith(alice, "Trip", bob);
		scenario.bookDebt(group, alice, bob, "50.00");
		UUID payment = settlement.idOf(settlement.record(group, bob, alice, "50.00", "Bank transfer")
			.andExpect(status().isAccepted())
			.andExpect(jsonPath("$.status").value("CHECKING")));
		settlement.awaitingMyAnswer(alice).andExpect(jsonPath("$.length()").value(0));
		scenario.groupAgrees(payment, bob, alice);

		// when / then the creditor sees it, the debtor does not
		settlement.awaitingMyAnswer(alice)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].groupId").value(group.toString()))
			.andExpect(jsonPath("$[0].fromDebtor").value(bob.idString()))
			.andExpect(jsonPath("$[0].toCreditor").value(alice.idString()))
			.andExpect(jsonPath("$[0].amount").value("50.00"))
			.andExpect(jsonPath("$[0].status").value("PENDING"));
		settlement.awaitingMyAnswer(bob).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void answeredPaymentsLeaveTheInboxAndTheNewestComesFirst() throws Exception {
		// given two groups with a debt each
		var settlement = new SettlementRequests(mvc, json, scenario);
		Person alice = Person.signUp("Alice");
		Person bob = Person.signUp("Bob");
		UUID first = scenario.groupWith(alice, "One", bob);
		UUID second = scenario.groupWith(alice, "Two", bob);
		scenario.bookDebt(first, alice, bob, "30.00");
		scenario.bookDebt(second, alice, bob, "40.00");
		UUID older = settlement.recordedPayment(first, bob, alice, "30.00");
		clock.advance(Duration.ofMinutes(1));
		UUID newer = settlement.recordedPayment(second, bob, alice, "40.00");

		// when / then
		JsonNode inbox = json.readTree(settlement.body(settlement.awaitingMyAnswer(alice).andExpect(status().isOk())));
		assertThat(inbox.size()).isEqualTo(2);
		assertThat(inbox.get(0).get("id").asString()).isEqualTo(newer.toString());
		assertThat(inbox.get(1).get("id").asString()).isEqualTo(older.toString());
		settlement.confirm(newer, alice).andExpect(status().isOk());
		settlement.awaitingMyAnswer(alice)
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].id").value(older.toString()));
	}

	@Test
	void noTokenIs401() throws Exception {
		mvc.perform(get("/me/settlement-payments")).andExpect(status().isUnauthorized());
	}

}
