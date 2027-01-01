package de.hsh.favs.sharewise.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;

import de.hsh.favs.sharewise.settlement.Messages;
import de.hsh.favs.sharewise.settlement.MutableClock;
import de.hsh.favs.sharewise.settlement.OutboxRows;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.PaymentStatus;
import de.hsh.favs.sharewise.settlement.domain.SettlementPayment;
import de.hsh.favs.sharewise.settlement.persistence.SettlementPaymentRepository;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The group's check of a payment over the broker (architecture design, sections 4 and 8):
 * the reply {@code settlement.group-facts} as group sends it, correlated by the payment
 * id; the 60 s deadline; and a reply that comes after the deadline. Bob owes Alice 90.00.
 */
@ServiceIntegrationTest
class PaymentCheckTest {

	@Autowired
	RabbitTemplate rabbit;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Scenario scenario;

	@Autowired
	SettlementPaymentService service;

	@Autowired
	SettlementPaymentRepository payments;

	@Autowired
	MutableClock clock;

	Messages messages;

	OutboxRows outbox;

	Person alice = Person.signUp("Alice");

	Person bob = Person.signUp("Bob");

	GroupId group;

	@BeforeEach
	void setUp() {
		clock.reset();
		messages = new Messages(rabbit, jdbc);
		outbox = new OutboxRows(jdbc);
		group = new GroupId(scenario.groupWith(alice, "Mallorca 2027", bob));
		scenario.bookDebt(group.value(), alice, bob, "90.00");
	}

	@AfterEach
	void resetClock() {
		// the scheduled deadline runs in the same context; a moved clock would give up
		// the CHECKING payments of the next test
		clock.reset();
	}

	@Test
	void theGroupsReplyThroughTheBrokerMakesThePaymentPending() {
		// given
		UUID payment = bobPays("40.00");

		// when
		messages.reply("settlement.group-facts", facts("OPEN", bob, alice), payment);

		// then
		assertThat(payments.findById(payment).orElseThrow().status()).isEqualTo(PaymentStatus.PENDING);
	}

	@Test
	void aReplyForAnUnknownGroupIsNotRecordedWithGroupNotFound() {
		// given
		UUID payment = bobPays("40.00");

		// when
		messages.reply("settlement.group-facts", facts("NOT_FOUND"), payment);

		// then
		assertThat(payments.findById(payment)).isEmpty();
		assertThat(outbox.bodies("settlement.payment-not-recorded", payment)).singleElement()
			.satisfies(body -> assertThat(body.get("reason").asString()).isEqualTo("GROUP_NOT_FOUND"));
	}

	@Test
	void withoutAReplyWithin60SecondsThePaymentIsNotRecordedAndALateReplyIsIgnored() {
		// given a payment the group does not answer
		UUID payment = bobPays("40.00");
		clock.advance(Duration.ofSeconds(59));
		assertThat(service.giveUpUnansweredChecks()).isZero();

		// when the deadline passes
		clock.advance(Duration.ofSeconds(2));
		service.giveUpUnansweredChecks();

		// then it is gone, its reservation free, and bob hears why
		assertThat(payments.findById(payment)).isEmpty();
		assertThat(outbox.bodies("settlement.payment-not-recorded", payment)).singleElement()
			.satisfies(body -> assertThat(body.get("reason").asString()).isEqualTo("CHECK_TIMED_OUT"));

		// when the group's answer arrives after all
		messages.reply("settlement.group-facts", facts("OPEN", bob, alice), payment);

		// then nothing comes back
		assertThat(payments.findById(payment)).isEmpty();
		assertThat(outbox.count("settlement.payment-not-recorded", payment)).isEqualTo(1);
	}

	private UUID bobPays(String amount) {
		SettlementPayment payment = service
			.record(new RecordSettlementPaymentCommand(group, bob.userId(), alice.userId(), Money.eur(amount), null));
		return payment.paymentId().value();
	}

	private String facts(String status, Person... active) {
		String members = String.join(", ",
				java.util.Arrays.stream(active).map(person -> "\"" + person.id() + "\"").toList());
		return """
				{"groupId": "%s", "groupStatus": "%s", "activeMembers": [%s], "actorIsAdmin": false}"""
			.formatted(group.value(), status, members);
	}

}
