package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.settlement.api.MemberBalance;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import de.hsh.favs.sharewise.settlement.persistence.GroupLedgerRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The read model behind {@code GET /groups/{groupId}/balances}: the booked balances
 * merged with the group's active members from the read copy (D15), so a member without
 * expenses is listed with zero. All amounts are EUR, the only currency a group can have.
 */
@Service
public class BalanceService {

	private final GroupLedgerRepository ledgers;

	private final MembershipService memberships;

	BalanceService(GroupLedgerRepository ledgers, MembershipService memberships) {
		this.ledgers = ledgers;
		this.memberships = memberships;
	}

	/**
	 * Every active member of the group, 0 when they have no entries, sorted by user id.
	 * @throws de.hsh.favs.sharewise.settlement.domain.DomainException with
	 * GROUP_NOT_FOUND or NOT_A_MEMBER
	 */
	@Transactional(readOnly = true)
	public List<MemberBalance> balancesOf(GroupId group, UserId caller) {
		memberships.requireMember(group, caller);
		Map<UserId, Money> stored = ledgers.balances(group)
			.stream()
			.collect(Collectors.toMap(MemberBalance::userId, MemberBalance::netBalance));
		return memberships.activeMembers(group)
			.stream()
			.map(user -> new MemberBalance(user, stored.getOrDefault(user, Money.eur(BigDecimal.ZERO))))
			.toList();
	}

}
