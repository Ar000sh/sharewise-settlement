package de.hsh.favs.sharewise.settlement.domain;

/**
 * What a settlement payment is: a payment the debtor reports, or a debt the creditor
 * waives (R16, R17). The name and values are those of the field {@code change} in
 * {@code group.check-payment} and {@code settlement.payment-not-recorded} (messages.md).
 */
public enum SettlementChange {

	PAYMENT, WAIVER

}
