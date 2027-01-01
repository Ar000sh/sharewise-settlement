package de.hsh.favs.sharewise.settlement.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.MutableClock;
import de.hsh.favs.sharewise.settlement.People;
import de.hsh.favs.sharewise.settlement.OutboxRows;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.application.BalanceService;
import de.hsh.favs.sharewise.settlement.domain.GroupFacts;
import org.springframework.jdbc.core.JdbcTemplate;
import de.hsh.favs.sharewise.settlement.api.MemberBalance;
import de.hsh.favs.sharewise.settlement.application.GroupLedgerService;
import de.hsh.favs.sharewise.settlement.domain.PaymentStatus;
import de.hsh.favs.sharewise.settlement.persistence.SettlementPaymentRepository;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * API contract of the settlement payment endpoints (record, history, confirm, reject).
 * Reporting answers 202 with the payment CHECKING; the group's answer, set up through
 * {@link Scenario}, makes it PENDING or not recorded (architecture design, section 4).
 * Bob owes Alice 90.00 in the group of each test.
 */
@ServiceIntegrationTest
class SettlementPaymentControllerTest {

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

	@Autowired
	MutableClock clock;

	SettlementRequests settlement;

	Person alice;

	Person bob;

	Person carol;

	UUID group;

	@BeforeEach
	void bobOwesAlice90() throws Exception {
		clock.reset();
		settlement = new SettlementRequests(mvc, json, scenario);
		outbox = new OutboxRows(jdbc);
		alice = Person.signUp("Alice");
		bob = Person.signUp("Bob");
		carol = Person.signUp("Carol");
		group = scenario.groupWith(alice, "Trip", bob, carol);
		scenario.bookDebt(group, alice, bob, "90.00");
	}

	@Test
	void recordReturns202CheckingWithTheFieldsOfTheContractAndAsksTheGroup() throws Exception {
		// when / then
		var answer = settlement.record(group, bob, alice, "40.00", "Bank transfer")
			.andExpect(status().isAccepted())
			.andExpect(jsonPath("$.id").isNotEmpty())
			.andExpect(jsonPath("$.groupId").value(group.toString()))
			.andExpect(jsonPath("$.fromDebtor").value(bob.idString()))
			.andExpect(jsonPath("$.toCreditor").value(alice.idString()))
			.andExpect(jsonPath("$.amount").value("40.00"))
			.andExpect(jsonPath("$.status").value("CHECKING"))
			.andExpect(jsonPath("$.note").value("Bank transfer"))
			.andExpect(jsonPath("$.createdAt").isNotEmpty())
			.andExpect(jsonPath("$.resolvedAt").value(nullValue()))
			.andExpect(jsonPath("$.length()").value(9));
		UUID payment = settlement.idOf(answer);
		var check = outbox.row("group.check-payment", payment);
		assertThat(check).containsEntry("exchange", "sharewise.commands")
			.containsEntry("routing_key", "group")
			.containsEntry("correlation_id", payment.toString());
		assertThat(json.readTree((String) check.get("payload"))).isEqualTo(json.readTree("""
				{"groupId": "%s", "change": "PAYMENT", "actor": "%s", "fromDebtor": "%s", "toCreditor": "%s"}"""
			.formatted(group, bob.id(), bob.id(), alice.id())));

		// when the group agrees
		scenario.groupAgrees(payment, bob, alice);

		// then it waits for the creditor
		assertThat(payments.findById(payment).orElseThrow().status()).isEqualTo(PaymentStatus.PENDING);
	}

	@Test
	void aPaymentTheGroupRefusesIsGoneAndTheDebtorHearsWhy() throws Exception {
		// given
		UUID payment = settlement.idOf(settlement.record(group, bob, alice, "40.00", null));

		// when bob was removed from the group in the meantime
		scenario.groupAnswers(payment, GroupFacts.Status.OPEN, alice, carol);

		// then the payment is gone, its reservation free again, and bob is told
		assertThat(payments.findById(payment)).isEmpty();
		JsonNode notRecorded = outbox.bodies("settlement.payment-not-recorded", payment).getFirst();
		assertThat(notRecorded).isEqualTo(json.readTree("""
				{"paymentId": "%s", "groupId": "%s", "groupName": "Trip", "change": "PAYMENT", "actor": "%s",
				 "reason": "NOT_A_MEMBER"}""".formatted(payment, group, bob.id())));
		settlement.recordedPayment(group, bob, alice, "90.00");
	}

	@Test
	void recordWithoutANoteHasANullNote() throws Exception {
		settlement.record(group, bob, alice, "10.00", null)
			.andExpect(status().isAccepted())
			.andExpect(jsonPath("$.note").value(nullValue()));
	}

	@Test
	void recordAboveTheEdgeIs422PaymentExceedsOpenDebt() throws Exception {
		settlement.record(group, bob, alice, "90.01", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
	}

	@Test
	void aZeroOrNegativeAmountIs422AmountNotPositive() throws Exception {
		settlement.record(group, bob, alice, "0.00", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("AMOUNT_NOT_POSITIVE"));
		settlement.record(group, bob, alice, "-5.00", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("AMOUNT_NOT_POSITIVE"));
	}

	@Test
	void aSecondRecordForTheSameEdgeIsRefusedWhileTheFirstIsPending() throws Exception {
		// given the first payment reserves the whole debt
		settlement.recordedPayment(group, bob, alice, "90.00");

		// when / then
		settlement.record(group, bob, alice, "0.01", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
	}

	@Test
	void aWaitingCheckAlreadyReservesTheDebt() throws Exception {
		// given the first payment is still CHECKING
		settlement.record(group, bob, alice, "90.00", null).andExpect(status().isAccepted());

		// when / then
		settlement.record(group, bob, alice, "0.01", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
	}

	@Test
	void recordToSomeoneOutsideTheGroupIs422BecauseNobodyOutsideIsOwedAnything() throws Exception {
		Person outsider = Person.signUp("Outsider");

		settlement.record(group, bob, outsider, "10.00", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
	}

	@Test
	void amountWithThreeDecimalsOrExponentOrStringIs400() throws Exception {
		String creditor = alice.idString();
		for (String amount : List.of("\"10.001\"", "\"1e1\"", "\"abc\"", "\"\"", "10", "10.5", "null", "1e1", "[]")) {
			settlement.recordRaw(group, bob, "{\"toCreditor\":\"" + creditor + "\",\"amount\":" + amount + "}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		}
		settlement.recordRaw(group, bob, "{\"amount\":\"10.00\"}").andExpect(status().isBadRequest());
		settlement.recordRaw(group, bob, "{\"toCreditor\":\"" + creditor + "\"}").andExpect(status().isBadRequest());
		settlement.recordRaw(group, bob, "{\"toCreditor\":\"not-a-uuid\",\"amount\":\"10.00\"}")
			.andExpect(status().isBadRequest());
		settlement.recordRaw(group, bob, "{").andExpect(status().isBadRequest());
	}

	@ParameterizedTest
	@ValueSource(strings = { "10.000", "10", "10.5", "010.00" })
	void recordRefusesAmountsOutsideTheContractPattern(String amount) throws Exception {
		// when / then
		settlement.record(group, bob, alice, amount, null)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).isEmpty();
	}

	@Test
	void aNoteWithANulCharacterIs400OnRecordAndOnReject() throws Exception {
		// given
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");
		int rowsBefore = payments.findByGroupIdOrderByCreatedAtDesc(group).size();

		// when / then
		settlement.record(group, bob, alice, "10.00", "Bank\u0000transfer")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		settlement.reject(payment, alice, "No\u0000pe")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).hasSize(rowsBefore);
		assertThat(payments.findById(payment).orElseThrow().status()).isEqualTo(PaymentStatus.PENDING);
	}

	@Test
	void aTooLongNoteIs400() throws Exception {
		settlement.record(group, bob, alice, "10.00", "x".repeat(501))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void anOutsiderOrAnUnknownGroupOwesNothingSoRecordIs422() throws Exception {
		Person outsider = Person.signUp("Outsider");

		settlement.record(group, outsider, alice, "10.00", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
		settlement.record(UUID.randomUUID(), bob, alice, "10.00", null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OPEN_DEBT"));
	}

	@Test
	void historyOfAnUnknownGroupIs404() throws Exception {
		settlement.history(UUID.randomUUID(), bob)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_FOUND"));
	}

	@Test
	void noTokenIs401() throws Exception {
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");

		mvc.perform(
				post("/groups/{id}/settlement-payments", group).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		mvc.perform(post("/settlement-payments/{id}/confirm", payment)).andExpect(status().isUnauthorized());
		mvc.perform(post("/settlement-payments/{id}/reject", payment).contentType(MediaType.APPLICATION_JSON)
			.content("{\"note\":\"x\"}")).andExpect(status().isUnauthorized());
	}

	@Test
	void confirmByTheCreditorIs200AndBalancesFollow() throws Exception {
		// given
		UUID payment = settlement.recordedPayment(group, bob, alice, "90.00");

		// when
		settlement.confirm(payment, alice)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(payment.toString()))
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.resolvedAt").isNotEmpty());

		// then the payment is booked in the same call, announced, and everybody is at
		// zero
		assertThat(outbox.bodies("settlement.payment-confirmed", payment)).singleElement().isEqualTo(json.readTree("""
				{"paymentId": "%s", "groupId": "%s", "groupName": "Trip", "fromDebtor": "%s", "toCreditor": "%s",
				 "amount": {"amount": "90.00", "currency": "EUR"}}""".formatted(payment, group, bob.id(), alice.id())));
		assertThat(balancesOf(group)).allMatch(balance -> balance.netBalance().isZero());
		settlement.plan(group, alice).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void confirmByTheDebtorIs403NotTheCreditor() throws Exception {
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");

		settlement.confirm(payment, bob)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_THE_CREDITOR"));
		settlement.confirm(payment, carol)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_THE_CREDITOR"));
	}

	@Test
	void onlyTheCreditorMayAnswerAndAnUnknownIdIs404() throws Exception {
		// being the creditor is the whole check; no group is asked (architecture design,
		// section 4), so an outsider is refused as not the creditor
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");
		Person outsider = Person.signUp("Outsider");

		settlement.confirm(payment, outsider)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_THE_CREDITOR"));
		settlement.confirm(UUID.randomUUID(), alice)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("SETTLEMENT_PAYMENT_NOT_FOUND"));
	}

	@Test
	void aCheckingPaymentCannotBeConfirmedYet() throws Exception {
		// given the group has not answered
		UUID payment = settlement.idOf(settlement.record(group, bob, alice, "10.00", null));

		// when / then
		settlement.confirm(payment, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PAYMENT_NOT_PENDING"));
	}

	@Test
	void confirmTwiceIs409PaymentNotPending() throws Exception {
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");
		settlement.confirm(payment, alice).andExpect(status().isOk());

		settlement.confirm(payment, alice)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PAYMENT_NOT_PENDING"));
		settlement.reject(payment, alice, "too late")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PAYMENT_NOT_PENDING"));
	}

	@Test
	void rejectWithTheReasonIs200AndReleasesTheReservation() throws Exception {
		UUID payment = settlement.recordedPayment(group, bob, alice, "90.00");

		settlement.reject(payment, alice, "Money has not arrived")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"))
			.andExpect(jsonPath("$.note").value("Money has not arrived"))
			.andExpect(jsonPath("$.resolvedAt").isNotEmpty());

		assertThat(outbox.count("settlement.payment-rejected", payment)).isEqualTo(1);
		settlement.recordedPayment(group, bob, alice, "90.00");
	}

	@Test
	void rejectWithoutANoteIs400() throws Exception {
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");

		settlement.reject(payment, alice, null)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		settlement.reject(payment, alice, "   ")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		settlement.reject(payment, alice, "x".repeat(501)).andExpect(status().isBadRequest());
	}

	@Test
	void rejectByTheDebtorIs403() throws Exception {
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");

		settlement.reject(payment, bob, "no")
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_THE_CREDITOR"));
	}

	@Test
	void historyListsPaymentsNewestFirstForMembersOnly() throws Exception {
		// given two payments recorded a minute apart
		UUID first = settlement.recordedPayment(group, bob, alice, "10.00");
		clock.advance(Duration.ofMinutes(1));
		UUID second = settlement.recordedPayment(group, bob, alice, "20.00");
		settlement.confirm(first, alice).andExpect(status().isOk());

		// when / then
		JsonNode list = json.readTree(settlement.body(settlement.history(group, carol).andExpect(status().isOk())));
		assertThat(list.size()).isEqualTo(2);
		assertThat(list.get(0).get("id").asString()).isEqualTo(second.toString());
		assertThat(list.get(1).get("id").asString()).isEqualTo(first.toString());
		assertThat(list.get(1).get("status").asString()).isEqualTo("CONFIRMED");
		Person outsider = Person.signUp("Outsider");
		settlement.history(group, outsider)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
	}

	@Test
	void everyRefusedCallLeavesNoRowNoEventNoLedgerEntry() throws Exception {
		// given one pending payment of 10.00
		UUID payment = settlement.recordedPayment(group, bob, alice, "10.00");
		Person outsider = Person.signUp("Outsider");
		List<MemberBalance> balancesBefore = balancesOf(group);
		int rowsBefore = payments.findByGroupIdOrderByCreatedAtDesc(group).size();

		// when every kind of refusal is tried
		settlement.record(group, bob, alice, "90.00", null).andExpect(status().isUnprocessableContent());
		settlement.record(group, bob, alice, "0.00", null).andExpect(status().isUnprocessableContent());
		settlement.recordRaw(group, bob, "{\"toCreditor\":\"" + alice.idString() + "\",\"amount\":\"1e1\"}")
			.andExpect(status().isBadRequest());
		settlement.record(group, outsider, alice, "1.00", null).andExpect(status().isUnprocessableContent());
		settlement.record(group, bob, outsider, "1.00", null).andExpect(status().isUnprocessableContent());
		settlement.confirm(payment, bob).andExpect(status().isForbidden());
		settlement.confirm(payment, outsider).andExpect(status().isForbidden());
		settlement.reject(payment, alice, null).andExpect(status().isBadRequest());
		settlement.waive(group, bob, alice, "1.00", "no").andExpect(status().isUnprocessableContent());

		// then nothing was stored, published or booked
		assertThat(payments.findByGroupIdOrderByCreatedAtDesc(group)).hasSize(rowsBefore);
		assertThat(payments.findById(payment).orElseThrow().status()).isEqualTo(PaymentStatus.PENDING);
		assertThat(outbox.count("group.check-payment", group)).isEqualTo(1);
		assertThat(outbox.count("settlement.payment-confirmed", group)).isZero();
		assertThat(outbox.count("settlement.payment-rejected", group)).isZero();
		assertThat(outbox.count("settlement.debt-waived", group)).isZero();
		assertThat(balancesOf(group)).containsExactlyInAnyOrderElementsOf(balancesBefore);
	}

	private List<MemberBalance> balancesOf(UUID groupId) {
		return balances.balancesOf(new GroupId(groupId), alice.userId());
	}

}
