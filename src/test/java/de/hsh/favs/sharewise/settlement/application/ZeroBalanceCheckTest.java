package de.hsh.favs.sharewise.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;

import de.hsh.favs.sharewise.settlement.Messages;
import de.hsh.favs.sharewise.settlement.OutboxRows;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The group's question {@code settlement.confirm-zero-balance} over the broker
 * (messages.md; group's move design, section 7), correlated by the saga id. The answer
 * goes to group at once: {@code group.not-yet} while a listed booking reference is not
 * booked or a member's payment is still CHECKING or PENDING, else
 * {@code group.balance-not-zero} with the members not at 0, else
 * {@code group.zero-balance-confirmed}.
 */
@ServiceIntegrationTest
class ZeroBalanceCheckTest {

	@Autowired
	RabbitTemplate rabbit;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Scenario scenario;

	@Autowired
	SettlementPaymentService payments;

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
	void membersAtZeroWithEveryReferenceBookedAreConfirmed() {
		// given alice paid 80.00 for both, and the expense was removed again
		UUID expense = UUID.randomUUID();
		UUID removal = UUID.randomUUID();
		messages.deliver("expense.recorded", recorded(expense, "80.00", "40.00"));
		messages.deliver("expense.removed", removed(expense, removal));

		// when bob wants to leave
		UUID saga = ask(List.of(bob), expense, removal);

		// then
		Map<String, Object> answer = outbox.row("group.zero-balance-confirmed", saga);
		assertThat(answer).containsEntry("exchange", "sharewise.commands")
			.containsEntry("routing_key", "group")
			.containsEntry("correlation_id", saga.toString());
		assertThat(body(answer).get("groupId").asString()).isEqualTo(group.value().toString());
	}

	@Test
	void aCorrectionOfOnlyTheTitleOrTheDateCountsAsBooked() {
		// given alice paid 80.00 for both, then only the title changed: no money moves
		UUID expense = UUID.randomUUID();
		UUID revision = UUID.randomUUID();
		messages.deliver("expense.recorded", recorded(expense, "80.00", "40.00"));
		messages.deliver("expense.corrected", corrected(expense, revision, "80.00", "40.00"));

		// when bob, who still owes 40.00, wants to leave
		UUID saga = ask(List.of(bob), expense, revision);

		// then the answer is about his balance, not about a reference still on its way
		assertThat(outbox.count("group.not-yet", saga)).isZero();
		assertThat(ids(body(outbox.row("group.balance-not-zero", saga)).get("members")))
			.containsExactly(bob.idString());
	}

	@Test
	void aReferenceNotYetBookedAndAnOpenPaymentAreWaitedFor() {
		// given bob owes alice 90.00 and has reported 40.00 the group has not checked yet
		scenario.bookDebt(group.value(), alice, bob, "90.00");
		UUID payment = payments
			.record(new RecordSettlementPaymentCommand(group, bob.userId(), alice.userId(), Money.eur("40.00"), null))
			.paymentId()
			.value();
		UUID onItsWay = UUID.randomUUID();

		// when bob wants to leave while an approved expense is still on its way
		UUID saga = ask(List.of(bob), onItsWay);

		// then all that is missing is named, and nothing else is answered
		assertThat(ids(body(outbox.row("group.not-yet", saga)).get("waitingFor")))
			.containsExactlyInAnyOrder(onItsWay.toString(), payment.toString());
		assertThat(outbox.count("group.balance-not-zero", saga)).isZero();
	}

	@Test
	void theMembersNotAtZeroAreNamedForAnArchive() {
		// given bob owes alice 30.00
		scenario.bookDebt(group.value(), alice, bob, "30.00");

		// when the group asks for everybody before an archive
		UUID saga = ask(List.of(alice, bob));

		// then
		assertThat(ids(body(outbox.row("group.balance-not-zero", saga)).get("members")))
			.containsExactlyInAnyOrder(alice.idString(), bob.idString());
	}

	@Test
	void aGroupWithNothingBookedIsConfirmed() {
		// when the group asks about a group settlement has never booked anything for
		UUID saga = ask(List.of(alice, bob));

		// then
		assertThat(outbox.row("group.zero-balance-confirmed", saga)).containsEntry("routing_key", "group");
	}

	private UUID ask(List<Person> members, UUID... bookingReferences) {
		UUID saga = UUID.randomUUID();
		messages.ask("settlement.confirm-zero-balance",
				"""
						{"groupId": "%s", "members": [%s], "bookingReferences": [%s]}""".formatted(group.value(),
						quoted(members.stream().map(Person::id).toList()), quoted(Arrays.asList(bookingReferences))),
				saga);
		return saga;
	}

	private static String quoted(List<UUID> ids) {
		return ids.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(", "));
	}

	private static JsonNode body(Map<String, Object> row) {
		return JsonMapper.shared().readTree((String) row.get("payload"));
	}

	private static List<String> ids(JsonNode array) {
		return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asString).toList();
	}

	private String recorded(UUID expense, String total, String each) {
		return """
				{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "paidBy": "%s", "recordedBy": "%s",
				 "totalAmount": {"amount": "%s", "currency": "EUR"}, "shares": [%s, %s]}""".formatted(expense,
				group.value(), alice.id(), alice.id(), total, share(alice, each), share(bob, each));
	}

	private String corrected(UUID expense, UUID revision, String total, String each) {
		return """
				{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "revisionId": "%s",
				 "correctedBy": "%s", "previousPaidBy": "%s", "previousTotalAmount": {"amount": "%s", "currency": "EUR"},
				 "previousShares": [%s, %s], "paidBy": "%s", "totalAmount": {"amount": "%s", "currency": "EUR"},
				 "shares": [%s, %s]}"""
			.formatted(expense, group.value(), revision, alice.id(), alice.id(), total, share(alice, each),
					share(bob, each), alice.id(), total, share(alice, each), share(bob, each));
	}

	private String removed(UUID expense, UUID removal) {
		return """
				{"expenseId": "%s", "groupId": "%s", "groupName": "Mallorca 2027", "removalId": "%s", "removedBy": "%s",
				 "paidBy": "%s", "totalAmount": {"amount": "80.00", "currency": "EUR"}, "shares": [%s, %s]}"""
			.formatted(expense, group.value(), removal, alice.id(), alice.id(), share(alice, "40.00"),
					share(bob, "40.00"));
	}

	private static String share(Person person, String amount) {
		return """
				{"participantId": "%s", "owedShare": {"amount": "%s", "currency": "EUR"}}""".formatted(person.id(),
				amount);
	}

}
