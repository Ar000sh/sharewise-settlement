package de.hsh.favs.sharewise.settlement.api;

import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.time.Instant;

/**
 * The creditor rejected a payment, so the debt does not change (R16). The free-text note
 * is not part of the event.
 */
public record SettlementPaymentRejected(SettlementPaymentId paymentId, GroupId groupId, UserId fromDebtor,
		UserId toCreditor, Money amount, Instant occurredAt) {

}
