package de.hsh.favs.sharewise.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.messaging.MessagingProperties;
import de.hsh.favs.sharewise.settlement.Messages;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.domain.DomainException;
import de.hsh.favs.sharewise.settlement.domain.ErrorCode;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The read copy of the memberships from group's events as group sends them (messages.md):
 * who may read a group's balances, plan and payments, and the group's name for
 * settlement's own messages.
 */
@ServiceIntegrationTest
class GroupMessagesTest {

	static final Instant EARLIER = Instant.parse("2027-06-01T10:00:00Z");

	static final Instant LATER = EARLIER.plusSeconds(60);

	@Autowired
	RabbitTemplate rabbit;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	MembershipService memberships;

	@Autowired
	List<MessageHandler> handlers;

	@Autowired
	MessagingProperties messaging;

	Messages messages;

	Person alice = Person.signUp("Alice");

	GroupId group = new GroupId(UUID.randomUUID());

	@BeforeEach
	void setUp() {
		messages = new Messages(rabbit, jdbc);
	}

	@Test
	void aJoinedPersonIsAnActiveMemberAndTheGroupHasItsName() {
		// when
		messages.deliver("group.member-joined", joined(alice), EARLIER);

		// then
		memberships.requireMember(group, alice.userId());
		assertThat(memberships.activeMembers(group)).containsExactly(alice.userId());
		assertThat(memberships.groupName(group)).contains("Mallorca 2027");
	}

	@Test
	void aPersonWhoLeftOrWasRemovedIsNoLongerAMember() {
		// given
		Person bob = Person.signUp("Bob");
		messages.deliver("group.member-joined", joined(alice), EARLIER);
		messages.deliver("group.member-joined", joined(bob), EARLIER);

		// when
		messages.deliver("group.member-left", gone(alice), LATER);
		messages.deliver("group.member-removed", """
				{"groupId": "%s", "groupName": "Mallorca 2027", "userId": "%s", "removedBy": "%s"}"""
			.formatted(group.value(), bob.id(), alice.id()), LATER);

		// then the group is still known, but nobody is a member
		assertThat(memberships.activeMembers(group)).isEmpty();
		assertThatThrownBy(() -> memberships.requireMember(group, alice.userId()))
			.isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_A_MEMBER));
	}

	@Test
	void anOlderMessageThatArrivesLateChangesNothing() {
		// given alice left at LATER, and that message overtook her "joined" of EARLIER
		messages.deliver("group.member-left", gone(alice), LATER);

		// when
		messages.deliver("group.member-joined", joined(alice), EARLIER);

		// then the newest change wins
		assertThat(memberships.activeMembers(group)).isEmpty();
	}

	@Test
	void aGroupSettlementHasNotHeardOfIsNotFound() {
		assertThatThrownBy(() -> memberships.requireMember(new GroupId(UUID.randomUUID()), alice.userId()))
			.isInstanceOfSatisfying(DomainException.class,
					e -> assertThat(e.code()).isEqualTo(ErrorCode.GROUP_NOT_FOUND));
	}

	@Test
	void everyConsumedEventHasOneHandlerAndTheGroupsMessagesHaveOneToo() {
		// a type in consumes without a handler would fill the dead-letter queue, a
		// handler whose type is missing there would never be called; the group's reply
		// and its question come on the command queue and need no binding
		assertThat(handlers).extracting(MessageHandler::type)
			.containsExactlyInAnyOrderElementsOf(
					concat(concat(messaging.consumes(), "settlement.group-facts"), "settlement.confirm-zero-balance"))
			.hasSize(8);
	}

	private String joined(Person person) {
		return """
				{"groupId": "%s", "groupName": "Mallorca 2027", "userId": "%s", "role": "ADMIN", "invitedBy": null}"""
			.formatted(group.value(), person.id());
	}

	private String gone(Person person) {
		return """
				{"groupId": "%s", "groupName": "Mallorca 2027", "userId": "%s"}""".formatted(group.value(),
				person.id());
	}

	private static List<String> concat(List<String> types, String more) {
		return java.util.stream.Stream.concat(types.stream(), java.util.stream.Stream.of(more)).toList();
	}

}
