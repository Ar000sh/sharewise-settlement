package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.Outbox;
import de.hsh.favs.sharewise.settlement.api.MemberBalance;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.PaymentStatus;
import de.hsh.favs.sharewise.settlement.persistence.GroupLedgerRepository;
import de.hsh.favs.sharewise.settlement.persistence.SettlementPaymentRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers group's question whether members may leave, be removed, or the group be
 * archived (L4, L5; architecture design, section 5; group's move design, section 7): a
 * member is at 0 when their balance is 0, every listed booking reference is booked and
 * none of their payments is CHECKING or PENDING. The answer is sent at once, in the
 * transaction that read the facts; the check never waits for a booking, because the
 * messaging library handles both queues on one thread and a waiting handler would hold up
 * the very booking it waits for.
 */
@Service
public class ZeroBalanceService {

	/** Payments that still change a balance: not checked yet, or not yet confirmed. */
	private static final Set<PaymentStatus> OPEN = Set.of(PaymentStatus.CHECKING, PaymentStatus.PENDING);

	private final GroupLedgerRepository ledgers;

	private final SettlementPaymentRepository payments;

	private final Outbox outbox;

	ZeroBalanceService(GroupLedgerRepository ledgers, SettlementPaymentRepository payments, Outbox outbox) {
		this.ledgers = ledgers;
		this.payments = payments;
		this.outbox = outbox;
	}

	/**
	 * Checks the members under the group's ledger lock, so no booking or confirmation can
	 * slip in between reading the references, the payments and the balances, and answers
	 * group with the saga id as correlation:
	 * <ul>
	 * <li>{@code group.not-yet} with every listed reference not booked yet and every open
	 * payment of the members, while there is any;</li>
	 * <li>otherwise {@code group.balance-not-zero} with the members whose balance is not
	 * 0;</li>
	 * <li>otherwise {@code group.zero-balance-confirmed}.</li>
	 * </ul>
	 */
	@Transactional
	public void confirmZeroBalance(String sagaId, GroupId groupId, List<UUID> members, List<UUID> bookingReferences) {
		UUID group = groupId.value();
		ledgers.createIfAbsent(group);
		ledgers.findForUpdate(group).orElseThrow();

		List<UUID> waitingFor = new ArrayList<>(notBookedYet(group, bookingReferences));
		Set<UUID> asked = new HashSet<>(members);
		payments.findByGroupIdAndStatusIn(group, OPEN)
			.stream()
			.filter(payment -> asked.contains(payment.fromDebtor().value())
					|| asked.contains(payment.toCreditor().value()))
			.map(payment -> payment.paymentId().value())
			.forEach(waitingFor::add);
		if (!waitingFor.isEmpty()) {
			outbox.command("group", "group.not-yet", 1, new NotYetBody(group, waitingFor), sagaId);
			return;
		}

		List<UUID> notAtZero = ledgers.balances(groupId)
			.stream()
			.filter(balance -> !balance.netBalance().isZero())
			.map(MemberBalance::userId)
			.map(user -> user.value())
			.filter(asked::contains)
			.toList();
		if (!notAtZero.isEmpty()) {
			outbox.command("group", "group.balance-not-zero", 1, new NotZeroBody(group, notAtZero), sagaId);
			return;
		}
		outbox.command("group", "group.zero-balance-confirmed", 1, new ConfirmedBody(group), sagaId);
	}

	private List<UUID> notBookedYet(UUID group, List<UUID> bookingReferences) {
		Set<UUID> listed = new LinkedHashSet<>(bookingReferences);
		if (listed.isEmpty()) {
			return List.of();
		}
		listed.removeAll(ledgers.bookedAmong(group, listed));
		return List.copyOf(listed);
	}

	/** The body of {@code group.zero-balance-confirmed} (messages.md). */
	private record ConfirmedBody(UUID groupId) {
	}

	/** The body of {@code group.balance-not-zero} (messages.md). */
	private record NotZeroBody(UUID groupId, List<UUID> members) {
	}

	/** The body of {@code group.not-yet} (messages.md). */
	private record NotYetBody(UUID groupId, List<UUID> waitingFor) {
	}

}
