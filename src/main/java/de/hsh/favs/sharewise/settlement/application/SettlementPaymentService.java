package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.Outbox;
import de.hsh.favs.sharewise.settlement.api.DebtWaived;
import de.hsh.favs.sharewise.settlement.api.SettlementPaymentConfirmed;
import de.hsh.favs.sharewise.settlement.api.SettlementPaymentId;
import de.hsh.favs.sharewise.settlement.api.SettlementPaymentRejected;
import de.hsh.favs.sharewise.settlement.domain.DomainException;
import de.hsh.favs.sharewise.settlement.domain.ErrorCode;
import de.hsh.favs.sharewise.settlement.domain.GroupFacts;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.PaymentStatus;
import de.hsh.favs.sharewise.settlement.domain.SettlementPayment;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import de.hsh.favs.sharewise.settlement.persistence.GroupLedgerRepository;
import de.hsh.favs.sharewise.settlement.persistence.SettlementPaymentRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Use cases of the settlement payment aggregate (R16, R17). A payment or waiver is saved
 * CHECKING and the group is asked ({@code group.check-payment}) in the same transaction;
 * the group's facts decide later whether it counts (architecture design, section 4).
 * Recording and waiving hold the group's ledger lock while the open debt is computed and
 * the payment is saved (D6). A confirmed payment and a waiver are booked in the ledger in
 * the transaction that confirms or accepts them, so no booking can be lost between the
 * two (architecture design, section 6). Every message goes through the outbox in the
 * transaction of its data.
 */
@Service
public class SettlementPaymentService {

	/** How long the group may take to answer (architecture design, section 8). */
	static final Duration CHECK_DEADLINE = Duration.ofSeconds(60);

	/** The reason of {@code settlement.payment-not-recorded} after the deadline. */
	static final String CHECK_TIMED_OUT = "CHECK_TIMED_OUT";

	private final MembershipService memberships;

	private final SettlementPaymentRepository payments;

	private final GroupLedgerRepository ledgers;

	private final GroupLedgerService ledgerService;

	private final OpenDebtPolicy openDebtPolicy;

	private final Outbox outbox;

	private final Clock clock;

	SettlementPaymentService(MembershipService memberships, SettlementPaymentRepository payments,
			GroupLedgerRepository ledgers, GroupLedgerService ledgerService, OpenDebtPolicy openDebtPolicy,
			Outbox outbox, Clock clock) {
		this.memberships = memberships;
		this.payments = payments;
		this.ledgers = ledgers;
		this.ledgerService = ledgerService;
		this.openDebtPolicy = openDebtPolicy;
		this.outbox = outbox;
		this.clock = clock;
	}

	/**
	 * The caller (the debtor) reports a payment to a creditor. It is saved CHECKING, with
	 * its amount reserved, and the group is asked whether both are active members of a
	 * group that is not archived; the answer arrives as {@code settlement.group-facts}
	 * ({@link #applyGroupFacts}).
	 * @throws DomainException with the codes of {@link SettlementPayment#record}
	 * (PAYMENT_EXCEEDS_OPEN_DEBT, AMOUNT_NOT_POSITIVE, BAD_REQUEST)
	 */
	@Transactional
	public SettlementPayment record(RecordSettlementPaymentCommand command) {
		GroupId group = command.groupId();
		Money openDebt = lockAndComputeOpenDebt(group, command.caller(), command.toCreditor());
		var payment = SettlementPayment.record(group, command.caller(), command.toCreditor(), command.amount(),
				openDebt, command.note(), clock.instant());
		payments.save(payment);
		askTheGroup(payment);
		return payment;
	}

	/**
	 * The caller (the creditor) forgives part of a debtor's debt. Saved CHECKING and
	 * checked by the group like {@link #record}, with the debtor as the other party; it
	 * takes effect when the group agrees (R17, D8).
	 * @throws DomainException with the codes of {@link SettlementPayment#waive}
	 * (PAYMENT_EXCEEDS_OPEN_DEBT, AMOUNT_NOT_POSITIVE, BAD_REQUEST)
	 */
	@Transactional
	public SettlementPayment waive(WaiveDebtCommand command) {
		GroupId group = command.groupId();
		Money openDebt = lockAndComputeOpenDebt(group, command.fromDebtor(), command.caller());
		var waiver = SettlementPayment.waive(group, command.caller(), command.fromDebtor(), command.amount(), openDebt,
				command.note(), clock.instant());
		payments.save(waiver);
		askTheGroup(waiver);
		return waiver;
	}

	/**
	 * The group's facts about a CHECKING payment or waiver arrived. When they allow it, a
	 * payment becomes PENDING and a waiver WAIVED, booked and announced. When they do
	 * not, it is deleted and the actor hears why ({@code settlement.payment-not-recorded}
	 * with the error code). An answer for a payment that is no longer CHECKING (the
	 * deadline came first) is ignored (messages.md: "a reply that arrives after its
	 * deadline is ignored by the asker").
	 */
	@Transactional
	public void applyGroupFacts(SettlementPaymentId paymentId, GroupFacts facts) {
		Optional<SettlementPayment> found = payments.findById(paymentId.value())
			.filter(payment -> payment.status() == PaymentStatus.CHECKING);
		if (found.isEmpty()) {
			return;
		}
		SettlementPayment payment = found.get();
		Optional<ErrorCode> refusal = payment.refusal(facts);
		if (refusal.isPresent()) {
			notRecorded(payment, refusal.get().name());
			return;
		}
		Optional<DebtWaived> waived = payment.accept(clock.instant());
		payments.saveAndFlush(payment);
		waived.ifPresent(event -> {
			ledgerService.bookDebtWaiver(event);
			announce("settlement.debt-waived", event.paymentId(), event.groupId(), event.fromDebtor(),
					event.toCreditor(), event.amount());
		});
	}

	/**
	 * Every payment or waiver the group has not answered for longer than
	 * {@link #CHECK_DEADLINE} is not recorded, reason {@code CHECK_TIMED_OUT}
	 * (architecture design, section 8). A group answer that comes at the same moment
	 * loses or wins by the payment's version column; the loser is retried and finds the
	 * payment gone or no longer CHECKING.
	 * @return how many were given up
	 */
	@Transactional
	public int giveUpUnansweredChecks() {
		List<SettlementPayment> overdue = payments.findByStatusAndCreatedAtBefore(PaymentStatus.CHECKING,
				clock.instant().minus(CHECK_DEADLINE));
		overdue.forEach(payment -> notRecorded(payment, CHECK_TIMED_OUT));
		return overdue.size();
	}

	/**
	 * The creditor confirms that the money arrived (R16); the payment is booked at once.
	 * No group check: being the creditor is enough (architecture design, section 4).
	 * @throws DomainException with SETTLEMENT_PAYMENT_NOT_FOUND, NOT_THE_CREDITOR, or
	 * PAYMENT_NOT_PENDING when it is still CHECKING or was already answered, also by a
	 * concurrent answer
	 */
	@Transactional
	public SettlementPayment confirm(UserId caller, SettlementPaymentId paymentId) {
		SettlementPayment payment = load(paymentId);
		SettlementPaymentConfirmed event = payment.confirm(caller, clock.instant());
		saveAnswer(payment);
		ledgerService.bookSettlementPayment(event);
		announce("settlement.payment-confirmed", event.paymentId(), event.groupId(), event.fromDebtor(),
				event.toCreditor(), event.amount());
		return payment;
	}

	/**
	 * The creditor says the money did not arrive; the reservation is released (R16, D4).
	 * @throws DomainException with SETTLEMENT_PAYMENT_NOT_FOUND, NOT_THE_CREDITOR,
	 * PAYMENT_NOT_PENDING (as {@link #confirm}), or BAD_REQUEST when the reason is blank
	 * or too long
	 */
	@Transactional
	public SettlementPayment reject(UserId caller, SettlementPaymentId paymentId, String note) {
		SettlementPayment payment = load(paymentId);
		SettlementPaymentRejected event = payment.reject(caller, note, clock.instant());
		saveAnswer(payment);
		announce("settlement.payment-rejected", event.paymentId(), event.groupId(), event.fromDebtor(),
				event.toCreditor(), event.amount());
		return payment;
	}

	/**
	 * The group's settlement payments, newest first, CHECKING ones included.
	 * @throws DomainException with GROUP_NOT_FOUND or NOT_A_MEMBER
	 */
	@Transactional(readOnly = true)
	public List<SettlementPayment> listPayments(GroupId groupId, UserId caller) {
		memberships.requireMember(groupId, caller);
		return payments.findByGroupIdOrderByCreatedAtDesc(groupId.value());
	}

	/**
	 * The PENDING payments the caller still has to answer as creditor (D10, I1), newest
	 * first.
	 */
	@Transactional(readOnly = true)
	public List<SettlementPayment> listAwaitingMyAnswer(UserId caller) {
		return payments.findByToCreditorAndStatusOrderByCreatedAtDesc(caller.value(), PaymentStatus.PENDING);
	}

	/**
	 * Lock first, then read (D6): two records or waivers of the same group wait for each
	 * other, so the second sees the reservation of the first. A group without a ledger
	 * gets an empty one, whose open debt is zero.
	 */
	private Money lockAndComputeOpenDebt(GroupId group, UserId debtor, UserId creditor) {
		ledgers.createIfAbsent(group.value());
		ledgers.findForUpdate(group.value()).orElseThrow();
		return openDebtPolicy.openDebt(group, debtor, creditor);
	}

	/** {@code group.check-payment}, correlated by the payment id (messages.md). */
	private void askTheGroup(SettlementPayment payment) {
		outbox.command("group", "group.check-payment", 1,
				new CheckPaymentBody(payment.groupId().value(), payment.change().name(), payment.actor().value(),
						payment.fromDebtor().value(), payment.toCreditor().value()),
				payment.paymentId().value().toString());
	}

	/**
	 * Deletes the payment, which frees its reservation, and tells the actor why. Deleted,
	 * not kept with a status: for the group it never existed (design 2026-12-27).
	 */
	private void notRecorded(SettlementPayment payment, String reason) {
		payments.delete(payment);
		payments.flush();
		outbox.event("settlement.payment-not-recorded", 1,
				new NotRecordedBody(payment.paymentId().value(), payment.groupId().value(),
						memberships.groupName(payment.groupId()).orElse(null), payment.change().name(),
						payment.actor().value(), reason));
	}

	private void announce(String type, SettlementPaymentId payment, GroupId group, UserId debtor, UserId creditor,
			Money amount) {
		outbox.event(type, 1, new PaymentBody(payment.value(), group.value(), memberships.groupName(group).orElse(null),
				debtor.value(), creditor.value(), MoneyBody.of(amount)));
	}

	/**
	 * The payment, whoever asks: the answer rules (only the creditor) say what the caller
	 * may do with it.
	 */
	private SettlementPayment load(SettlementPaymentId paymentId) {
		return payments.findById(paymentId.value())
			.orElseThrow(
					() -> new DomainException(ErrorCode.SETTLEMENT_PAYMENT_NOT_FOUND, "Settlement payment not found"));
	}

	/**
	 * Flushed here, not at commit, so that losing the version check to a concurrent
	 * answer becomes the same PAYMENT_NOT_PENDING a late answer gets.
	 */
	private void saveAnswer(SettlementPayment payment) {
		try {
			payments.saveAndFlush(payment);
		}
		catch (OptimisticLockingFailureException concurrentAnswer) {
			throw new DomainException(ErrorCode.PAYMENT_NOT_PENDING, "This payment was already answered");
		}
	}

	/** The bodies of messages.md. */
	private record CheckPaymentBody(UUID groupId, String change, UUID actor, UUID fromDebtor, UUID toCreditor) {
	}

	private record PaymentBody(UUID paymentId, UUID groupId, String groupName, UUID fromDebtor, UUID toCreditor,
			MoneyBody amount) {
	}

	private record NotRecordedBody(UUID paymentId, UUID groupId, String groupName, String change, UUID actor,
			String reason) {
	}

}
