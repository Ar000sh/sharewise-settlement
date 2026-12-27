package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.settlement.api.ExpenseShare;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.List;
import java.util.UUID;

/**
 * A share in an expense message: {@code {"participantId": <id>, "owedShare": <money>}}.
 */
record ExpenseShareBody(UUID participantId, MoneyBody owedShare) {

	static List<ExpenseShare> toShares(List<ExpenseShareBody> shares) {
		return shares.stream()
			.map(share -> new ExpenseShare(new UserId(share.participantId()), share.owedShare().toMoney()))
			.toList();
	}

}
