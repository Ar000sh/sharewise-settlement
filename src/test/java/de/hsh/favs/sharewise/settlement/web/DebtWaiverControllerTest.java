package de.hsh.favs.sharewise.settlement.web;

import static org.assertj.core.api.Assertions.assertThat;
import static de.hsh.favs.sharewise.settlement.domain.PaymentStatus.WAIVED;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.People;
import de.hsh.favs.sharewise.settlement.OutboxRows;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.application.BalanceService;
import de.hsh.favs.sharewise.settlement.domain.GroupFacts;
import de.hsh.favs.sharewise.settlement.persistence.SettlementPaymentRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import de.hsh.favs.sharewise.settlement.application.GroupLedgerService;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * API contract of {@code POST /groups/{groupId}/debt-waivers}: 202 with the waiver
 * CHECKING, then the group's answer decides (architecture design, section 4). Bob owes
 * Alice 90.00.
 */
@ServiceIntegrationTest
class DebtWaiverControllerTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	Scenario scenario;

	@Autowired
	JsonMapper json;

	@Autowired
	GroupLedgerService ledgers;

	@Autowired
	BalanceService balances;

	@Autowired
	SettlementPaymentRepository payments;

	@Autowired
	JdbcTemplate jdbc;

	OutboxRows outbox;

	SettlementRequests settlement;

	Person alice;

	Person bob;

	UUID group;

	@BeforeEach
	void bobOwesAlice90() throws Exception {
		settlement = new SettlementRequests(mvc, json, scenario);
		outbox = new OutboxRows(jdbc);
		alice = Person.signUp("Alice");
		bob = Person.signUp("Bob");
		group = scenario.groupWith(alice, "Trip", bob);
		scenario.bookDebt(group, alice, bob, "90.00");
	}

	@Test
	void waiveByTheCreditorIs202CheckingThenWaivedWhenTheGroupAgrees() throws Exception {
		// when
		var answer = settlement.waive(group, alice, bob, "90.00", "Bob gets it as a gift")
			.andExpect(status().isAccepted())
			.andExpect(jsonPath("$.id").isNotEmpty())
			.andExpect(jsonPath("$.groupId").value(group.toString()))
			.andExpect(jsonPath("$.fromDebtor").value(bob.idString()))
			.andExpect(jsonPath("$.toCreditor").value(alice.idString()))
			.andExpect(jsonPath("$.amount").value("90.00"))
			.andExpect(jsonPath("$.status").value("CHECKING"))
			.andExpect(jsonPath("$.note").value("Bob gets it as a gift"))
			.andExpect(jsonPath("$.resolvedAt").value(nullValue()));
		UUID waiver = settlement.idOf(answer);
		assertThat(outbox.count("settlement.debt-waived", group)).isZero();

		// when the group agrees
		scenario.groupAgrees(waiver, alice, bob);

		// then it is WAIVED, booked and announced
		assertThat(payments.findById(waiver)).hasValueSatisfying(p -> assertThat(p.status()).isEqualTo(WAIVED));
		assertThat(outbox.count("settlement.debt-waived", group)).isEqualTo(1);
		assertThat(balances.balancesOf(new GroupId(group), alice.userId())).allMatch(b -> b.netBalance().isZero());
	}

	@Test
	void aWaiverTheGroupRefusesIsGoneAndTheCreditorHearsWhy() throws Exception {
		// given
		UUID waiver = settlement.idOf(settlement.waive(group, alice, bob, "10.00", null));

		// when the group was archived in the meantime
		scenario.groupAnswers(waiver, GroupFacts.Status.ARCHIVED, alice, bob);

		// then
		assertThat(payments.findById(waiver)).isEmpty();
		assertThat(outbox.bodies("settlement.payment-not-recorded", waiver)).singleElement()
			.satisfies(body -> assertThat(body.get("reason").asString()).isEqualTo("GROUP_NOT_OPEN"));
		assertThat(outbox.count("settlement.debt-waived", group)).isZero();
	}

	@Test
	void waiveByAMemberWhoIsNotOwedIs422() throws Exception {
		// bob is the debtor; alice owes bob nothing
		settlement.waive(group, bob, alice, "10.00", "reason")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
		settlement.waive(group, alice, bob, "90.01", "reason")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).isEmpty();
	}

	@Test
	void aZeroAmountIs422() throws Exception {
		settlement.waive(group, alice, bob, "0.00", "reason")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("AMOUNT_NOT_POSITIVE"));
	}

	@Test
	void aWaiverWithoutAReasonIsAccepted() throws Exception {
		// when the reason is left out
		settlement.waivedDebt(group, alice, bob, "10.00", null);

		// then it is booked like any other waiver
		assertThat(outbox.count("settlement.debt-waived", group)).isEqualTo(1);
	}

	@Test
	void aReasonLongerThan500CharactersIs400() throws Exception {
		settlement.waive(group, alice, bob, "10.00", "x".repeat(501))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).isEmpty();
	}

	@Test
	void amountWithThreeDecimalsOrExponentOrStringIs400() throws Exception {
		for (String amount : List.of("\"10.001\"", "\"1e1\"", "\"abc\"", "10", "1e1", "null")) {
			mvc.perform(post("/groups/{id}/debt-waivers", group).header("Authorization", alice.bearer())
				.contentType(APPLICATION_JSON)
				.content("{\"fromDebtor\":\"" + bob.idString() + "\",\"amount\":" + amount + ",\"note\":\"r\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "10.000", "10", "10.5", "010.00" })
	void waiveRefusesAmountsOutsideTheContractPattern(String amount) throws Exception {
		// when / then
		settlement.waive(group, alice, bob, amount, "reason")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).isEmpty();
	}

	@Test
	void aNoteWithANulCharacterIs400() throws Exception {
		// when / then
		settlement.waive(group, alice, bob, "10.00", "Gift\u0000")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).isEmpty();
	}

	@Test
	void anOutsiderOrAnUnknownGroupHasNoOpenDebtSoIs422AndNoTokenIs401() throws Exception {
		// membership is the group's to check, later; but nobody outside the group has a
		// balance in it, so the open debt refuses at once
		Person outsider = Person.signUp("Outsider");

		settlement.waive(group, outsider, bob, "1.00", "r")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
		settlement.waive(UUID.randomUUID(), alice, bob, "1.00", "r")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
		settlement.waive(group, alice, outsider, "1.00", "r")
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
		mvc.perform(post("/groups/{id}/debt-waivers", group).contentType(APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
	}

}
