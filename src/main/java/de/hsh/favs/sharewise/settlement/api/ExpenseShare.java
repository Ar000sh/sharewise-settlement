package de.hsh.favs.sharewise.settlement.api;

import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.UserId;

/**
 * What one participant owes for an expense. The shares of an expense add up to its total
 * amount.
 */
public record ExpenseShare(UserId participantId, Money owedShare) {

}
