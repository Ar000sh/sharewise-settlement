package de.hsh.favs.sharewise.settlement.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Gives up payments and waivers the group has not answered within 60 s, every few seconds
 * (architecture design, section 8: a timeout where someone is waiting). The work is in
 * {@link SettlementPaymentService#giveUpUnansweredChecks}, so tests call it directly.
 */
@Component
class PaymentCheckDeadline {

	private final SettlementPaymentService payments;

	PaymentCheckDeadline(SettlementPaymentService payments) {
		this.payments = payments;
	}

	@Scheduled(fixedDelayString = "${sharewise.settlement.check-deadline-interval:5s}")
	void giveUpUnansweredChecks() {
		payments.giveUpUnansweredChecks();
	}

}
