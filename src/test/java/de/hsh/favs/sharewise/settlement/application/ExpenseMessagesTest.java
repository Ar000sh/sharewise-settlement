package de.hsh.favs.sharewise.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;

import de.hsh.favs.sharewise.settlement.Messages;
import de.hsh.favs.sharewise.settlement.OutboxRows;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.api.MemberBalance;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The expense facts as expense sends them (messages.md), from the queue to the ledger:
 * booked once per fact (R14), whether the same message comes again or the same fact under
 * a new message id, and every zero-state flip told to the group.
 */
@ServiceIntegrationTest
class ExpenseMessagesTest {

	@Autowired
	RabbitTemplate rabbit;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Scenario scenario;

	@Autowired
	BalanceService balances;

	Messages messages;

	OutboxRows outbox;

	Person alice = Person.signUp("Alice");

	Person bob = Person.signUp("Bob");

	GroupId group;

	@BeforeEach
	void setUp() {
		messages = new Messages(rabbit, jdbc);
		outbox = new OutboxRows(jdbc);
		group = new GroupId(scenario.groupWith(alice, "Mallorca 2027", bob));
	}

	@Test
	void aRecordedExpenseIsBookedAndTheFlipsAreToldToTheGroup() {
		// when alice paid 80.00 for both
		messages.deliver("expense.recorded", recorded(UUID.randomUUID()));

		// then
		assertThat(balances.balancesOf(group, alice.userId())).containsExactlyInAnyOrder(
				new MemberBalance(alice.userId(), Money.eur("40.00")),
				new MemberBalance(bob.userId(), Money.eur("-40.00")));
		assertThat(outbox.bodies("settlement.member-balance-status-changed", group.value()))
			.extracting(body -> body.get("userId").asString() + "=" + body.get("hasZeroBalance").asBoolean())
			.containsExactlyInAnyOrder(alice.idString() + "=false", bob.idString() + "=false");
	}

	@Test
	void theSameMessageTwiceAndTheSameFactUnderANewIdAreBookedOnce() {
		// given
		UUID expense = UUID.randomUUID();
		UUID first = messages.deliver("expense.recorded", recorded(expense));

		// when the broker delivers it again, and a new message carries the same fact
		messages.redeliver(first, "expense.recorded", recorded(expense));
		messages.deliver("expense.recorded", recorded(expense));

		// then the balances are those of one booking
		org.awaitility.Awaitility.await()
			.during(Duration.ofMillis(500))
			.atMost(Duration.ofSeconds(5))
			.untilAsserted(() -> assertThat(balances.balancesOf(group, alice.userId())).containsExactlyInAnyOrder(
					new MemberBalance(alice.userId(), Money.eur("40.00")),
					new MemberBalance(bob.userId(), Money.eur("-40.00"))));
	}

	@Test
	void aCorrectionBooksTheDifferenceAndARemovalTakesItBack() {
		// given
		UUID expense = UUID.randomUUID();
		messages.deliver("expense.recorded", recorded(expense));

		// when the 80.00 becomes 100.00
		messages.deliver("expense.corrected",
				"""
						{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "revisionId": "%s",
						 "correctedBy": "%s", "previousPaidBy": "%s", "previousTotalAmount": {"amount": "80.00", "currency": "EUR"},
						 "previousShares": [%s, %s], "paidBy": "%s", "totalAmount": {"amount": "100.00", "currency": "EUR"},
						 "shares": [%s, %s]}"""
					.formatted(expense, group.value(), UUID.randomUUID(), alice.id(), alice.id(), share(alice, "40.00"),
							share(bob, "40.00"), alice.id(), share(alice, "50.00"), share(bob, "50.00")));

		// then
		assertThat(balances.balancesOf(group, alice.userId())).containsExactlyInAnyOrder(
				new MemberBalance(alice.userId(), Money.eur("50.00")),
				new MemberBalance(bob.userId(), Money.eur("-50.00")));

		// when it is removed
		messages.deliver("expense.removed",
				"""
						{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "removalId": "%s", "removedBy": "%s",
						 "paidBy": "%s", "totalAmount": {"amount": "100.00", "currency": "EUR"}, "shares": [%s, %s]}"""
					.formatted(expense, group.value(), UUID.randomUUID(), alice.id(), alice.id(), share(alice, "50.00"),
							share(bob, "50.00")));

		// then everybody is back at zero
		assertThat(balances.balancesOf(group, alice.userId())).allMatch(b -> b.netBalance().isZero());
	}

	private String recorded(UUID expense) {
		return """
				{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "paidBy": "%s", "recordedBy": "%s",
				 "totalAmount": {"amount": "80.00", "currency": "EUR"}, "shares": [%s, %s]}""".formatted(expense,
				group.value(), alice.id(), alice.id(), share(alice, "40.00"), share(bob, "40.00"));
	}

	private static String share(Person person, String amount) {
		return """
				{"participantId": "%s", "owedShare": {"amount": "%s", "currency": "EUR"}}""".formatted(person.id(),
				amount);
	}

}
