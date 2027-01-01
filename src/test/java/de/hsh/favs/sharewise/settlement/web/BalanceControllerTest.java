package de.hsh.favs.sharewise.settlement.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.settlement.Scenario;
import de.hsh.favs.sharewise.settlement.ServiceIntegrationTest;
import de.hsh.favs.sharewise.settlement.People;
import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.ExpenseRecordedFixture;
import de.hsh.favs.sharewise.settlement.application.GroupLedgerService;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * API contract of {@code GET /groups/{groupId}/balances} with real accounts and groups.
 */
@ServiceIntegrationTest
class BalanceControllerTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	Scenario scenario;

	@Autowired
	JsonMapper json;

	@Autowired
	GroupLedgerService ledgers;

	@Test
	void listsEveryMemberWithDecimalBalanceSortedByUserIdAndSummingToZero() throws Exception {
		// given bob, alice and carol in a group; bob pays 90.00 for himself and carol, so
		// alice has no expense
		Person bob = Person.signUp("Bob");
		Person alice = Person.signUp("Alice");
		Person carol = Person.signUp("Carol");
		UUID group = scenario.groupWith(bob, "Trip", alice, carol);
		ledgers.bookExpense(new ExpenseRecordedFixture().inGroup(new GroupId(group))
			.paidBy(bob.userId())
			.withTotalAmount("90.00")
			.splitBetween(bob.userId(), carol.userId())
			.build());

		// when / then
		var expectedOrder = java.util.List.of(alice.id(), bob.id(), carol.id())
			.stream()
			.sorted()
			.map(UUID::toString)
			.toList();
		mvc.perform(get("/groups/{id}/balances", group).header("Authorization", alice.bearer()))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith("application/json"))
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].userId").value(expectedOrder.get(0)))
			.andExpect(jsonPath("$[1].userId").value(expectedOrder.get(1)))
			.andExpect(jsonPath("$[2].userId").value(expectedOrder.get(2)))
			.andExpect(jsonPath("$[?(@.userId=='" + alice.idString() + "')].netBalance").value("0.00"))
			.andExpect(jsonPath("$[?(@.userId=='" + bob.idString() + "')].netBalance").value("45.00"))
			.andExpect(jsonPath("$[?(@.userId=='" + carol.idString() + "')].netBalance").value("-45.00"));
	}

	@Test
	void aCallerWhoIsNotInTheGroupGets403() throws Exception {
		// given
		Person alice = Person.signUp("Alice");
		Person outsider = Person.signUp("Outsider");
		UUID group = scenario.groupWith(alice, "Private");

		// when / then
		mvc.perform(get("/groups/{id}/balances", group).header("Authorization", outsider.bearer()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
	}

	@Test
	void anUnknownGroupIs404AndAMalformedIdIs400AndNoCredentialsIs401() throws Exception {
		Person alice = Person.signUp("Alice");

		mvc.perform(get("/groups/{id}/balances", UUID.randomUUID()).header("Authorization", alice.bearer()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("GROUP_NOT_FOUND"));
		mvc.perform(get("/groups/not-a-uuid/balances").header("Authorization", alice.bearer()))
			.andExpect(status().isBadRequest());
		mvc.perform(get("/groups/{id}/balances", UUID.randomUUID())).andExpect(status().isUnauthorized());
	}

}
