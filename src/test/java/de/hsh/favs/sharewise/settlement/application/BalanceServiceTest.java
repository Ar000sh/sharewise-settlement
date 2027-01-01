package de.hsh.favs.sharewise.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.People;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.ExpenseRecordedFixture;
import de.hsh.favs.sharewise.settlement.api.MemberBalance;
import de.hsh.favs.sharewise.settlement.domain.DomainException;
import de.hsh.favs.sharewise.settlement.domain.ErrorCode;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * The balances read model against a real database, with the members from the read copy,
 * called with no surrounding transaction.
 */
@ServiceIntegrationTest
class BalanceServiceTest {

	@Autowired
	BalanceService balances;

	@Autowired
	GroupLedgerService ledgers;

	@Autowired
	Scenario scenario;

	@Test
	void everyCurrentMemberIsListedAndThoseWithoutExpensesHaveZero() {
		// given a group of three in which only alice and bob appear in an expense
		Person alice = Person.signUp("Alice");
		Person bob = Person.signUp("Bob");
		Person carol = Person.signUp("Carol");
		GroupId group = new GroupId(scenario.groupWith(alice, "Trip", bob, carol));
		ledgers.bookExpense(new ExpenseRecordedFixture().inGroup(group)
			.paidBy(alice.userId())
			.withTotalAmount("100.00")
			.splitBetween(alice.userId(), bob.userId())
			.build());

		// when
		var result = balances.balancesOf(group, alice.userId());

		// then
		assertThat(result).containsExactlyInAnyOrder(new MemberBalance(alice.userId(), Money.eur("50.00")),
				new MemberBalance(bob.userId(), Money.eur("-50.00")),
				new MemberBalance(carol.userId(), Money.eur("0.00")));
	}

	@Test
	void aGroupWithoutExpensesListsEveryoneAtZero() {
		// given
		Person alice = Person.signUp("Alice");
		GroupId group = new GroupId(scenario.groupWith(alice, "Empty"));

		// then
		assertThat(balances.balancesOf(group, alice.userId()))
			.containsExactly(new MemberBalance(alice.userId(), Money.eur("0.00")));
	}

	@Test
	void anUnknownGroupIsGroupNotFound() {
		assertThatThrownBy(() -> balances.balancesOf(new GroupId(UUID.randomUUID()), People.ALICE))
			.isInstanceOfSatisfying(DomainException.class,
					e -> assertThat(e.code()).isEqualTo(ErrorCode.GROUP_NOT_FOUND));
	}

	@Test
	void aMemberWhoLeftIsNoLongerListedAndCannotRead() {
		// given
		Person alice = Person.signUp("Alice");
		Person bob = Person.signUp("Bob");
		GroupId group = new GroupId(scenario.groupWith(alice, "Trip", bob));

		// when
		scenario.leaves(group.value(), bob);

		// then
		assertThat(balances.balancesOf(group, alice.userId()))
			.containsExactly(new MemberBalance(alice.userId(), Money.eur("0.00")));
		assertThatThrownBy(() -> balances.balancesOf(group, bob.userId())).isInstanceOfSatisfying(DomainException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_A_MEMBER));
	}

}
