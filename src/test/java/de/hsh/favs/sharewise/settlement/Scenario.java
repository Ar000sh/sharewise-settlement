package de.hsh.favs.sharewise.settlement;

import de.hsh.favs.sharewise.settlement.api.SettlementPaymentId;
import de.hsh.favs.sharewise.settlement.application.GroupLedgerService;
import de.hsh.favs.sharewise.settlement.application.MembershipService;
import de.hsh.favs.sharewise.settlement.application.SettlementPaymentService;
import de.hsh.favs.sharewise.settlement.domain.GroupFacts;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Sets up what the other services would have told settlement, through the same services
 * the message handlers call: a group in the read copy, a booked debt, the group's answer
 * to a check. How the messages themselves become these calls is tested with the handlers.
 */
public class Scenario {

	private final MembershipService memberships;

	private final GroupLedgerService ledgers;

	private final SettlementPaymentService payments;

	public Scenario(MembershipService memberships, GroupLedgerService ledgers, SettlementPaymentService payments) {
		this.memberships = memberships;
		this.ledgers = ledgers;
		this.payments = payments;
	}

	/**
	 * A new group named {@code name} with the creator and the others as active members,
	 * as {@code group.member-joined} would have told settlement.
	 * @return the group's id
	 */
	public UUID groupWith(Person creator, String name, Person... others) {
		GroupId group = new GroupId(UUID.randomUUID());
		Stream.concat(Stream.of(creator), Arrays.stream(others))
			.forEach(person -> memberships.joined(group, person.userId(), name, Instant.now()));
		return group.value();
	}

	/** The person left the group ({@code group.member-left}). */
	public void leaves(UUID group, Person person) {
		memberships.gone(new GroupId(group), person.userId(), "Left", Instant.now());
	}

	/** Books an expense so that {@code debtor} owes {@code creditor} the amount. */
	public void bookDebt(UUID group, Person creditor, Person debtor, String amount) {
		ledgers.bookExpense(new ExpenseRecordedFixture().inGroup(new GroupId(group))
			.paidBy(creditor.userId())
			.withTotalAmount(amount)
			.splitBetween(debtor.userId())
			.build());
	}

	/**
	 * The group agrees to a CHECKING payment or waiver: an open group in which both
	 * people are active.
	 */
	public void groupAgrees(UUID payment, Person... activeMembers) {
		groupAnswers(payment, GroupFacts.Status.OPEN, activeMembers);
	}

	/** The group answers with these facts ({@code settlement.group-facts}). */
	public void groupAnswers(UUID payment, GroupFacts.Status status, Person... activeMembers) {
		Set<UserId> active = Arrays.stream(activeMembers).map(Person::userId).collect(Collectors.toSet());
		payments.applyGroupFacts(new SettlementPaymentId(payment), new GroupFacts(status, active));
	}

}
