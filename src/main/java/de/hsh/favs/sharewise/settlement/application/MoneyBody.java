package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.settlement.domain.Money;
import java.math.BigDecimal;
import java.util.Currency;

/**
 * An amount in a message: {@code {"amount": "40.00", "currency": "EUR"}}. The amount is a
 * string, so no sender or receiver reads it as a floating point number (messages.md).
 */
record MoneyBody(String amount, String currency) {

	static MoneyBody of(Money money) {
		return new MoneyBody(money.amount().toPlainString(), money.currency().getCurrencyCode());
	}

	Money toMoney() {
		return new Money(new BigDecimal(amount), Currency.getInstance(currency));
	}

}
