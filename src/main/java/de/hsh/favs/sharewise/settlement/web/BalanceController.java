package de.hsh.favs.sharewise.settlement.web;

import de.hsh.favs.sharewise.settlement.application.BalanceService;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /groups/{groupId}/balances}: every member's balance, sorted by user id.
 * Display names are resolved by the client through {@code sharewise-account}.
 */
@RestController
class BalanceController {

	private final BalanceService balances;

	BalanceController(BalanceService balances) {
		this.balances = balances;
	}

	@GetMapping("/groups/{groupId}/balances")
	List<BalanceResponse> getBalances(@PathVariable UUID groupId, @AuthenticationPrincipal UserId caller) {
		return balances.balancesOf(new GroupId(groupId), caller)
			.stream()
			.map(balance -> new BalanceResponse(balance.userId().value(),
					balance.netBalance().amount().toPlainString()))
			.sorted(Comparator.comparing(BalanceResponse::userId))
			.toList();
	}

}
