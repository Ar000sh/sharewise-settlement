package de.hsh.favs.sharewise.settlement.domain;

/**
 * Where a settlement payment stands. CHECKING while the group is asked whether the
 * payment or waiver may count (architecture design, section 4); then PENDING (a payment
 * waiting for the creditor) or WAIVED. A payment the group refuses is deleted, not kept.
 * CHECKING and PENDING can change; the other three are final (R16, R17). CHECKING and
 * PENDING reserve their amount.
 */
public enum PaymentStatus {

	CHECKING, PENDING, CONFIRMED, REJECTED, WAIVED

}
