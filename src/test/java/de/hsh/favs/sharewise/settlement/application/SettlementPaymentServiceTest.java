package de.hsh.favs.sharewise.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.hsh.favs.sharewise.messaging.Outbox;
import de.hsh.favs.sharewise.settlement.MutableClock;
import de.hsh.favs.sharewise.settlement.api.SettlementPaymentId;
import de.hsh.favs.sharewise.settlement.domain.DomainException;
import de.hsh.favs.sharewise.settlement.domain.ErrorCode;
import de.hsh.favs.sharewise.settlement.domain.GroupFacts;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.GroupLedger;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.PaymentStatus;
import de.hsh.favs.sharewise.settlement.domain.SettlementPayment;
import de.hsh.favs.sharewise.settlement.domain.SettlementPaymentFixture;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import de.hsh.favs.sharewise.settlement.persistence.GroupLedgerRepository;
import de.hsh.favs.sharewise.settlement.persistence.SettlementPaymentRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Orchestration of the settlement payment use cases: the ledger lock before the open debt
 * (D6), save and ask the group, a refused call leaves nothing behind, and what the
 * group's facts do. The rules themselves are tested in {@code SettlementPaymentTest} and
 * {@link OpenDebtPolicyTest}; the messages on a real database in
 * {@link PaymentCheckTest}.
 */
@ExtendWith(MockitoExtension.class)
class SettlementPaymentServiceTest {

	static final GroupId GROUP = SettlementPaymentFixture.GROUP;

	static final UserId ALICE = SettlementPaymentFixture.ALICE;

	static final UserId BOB = SettlementPaymentFixture.BOB;

	@Mock
	MembershipService memberships;

	@Mock
	SettlementPaymentRepository payments;

	@Mock
	GroupLedgerRepository ledgers;

	@Mock
	GroupLedgerService ledgerService;

	@Mock
	OpenDebtPolicy openDebtPolicy;

	@Mock
	Outbox outbox;

	SettlementPaymentService service;

	@BeforeEach
	void setUp() {
		service = new SettlementPaymentService(memberships, payments, ledgers, ledgerService, openDebtPolicy, outbox,
				Clock.fixed(MutableClock.START, ZoneOffset.UTC));
	}

	@Test
	void recordTakesTheLedgerLockBeforeComputingOpenDebtThenSavesAndAsksTheGroup() {
		// given
		bobOwesAlice("300.00");

		// when
		SettlementPayment payment = service.record(bobPaysAlice("270.00"));

		// then
		var order = inOrder(ledgers, openDebtPolicy, payments, outbox);
		order.verify(ledgers).createIfAbsent(GROUP.value());
		order.verify(ledgers).findForUpdate(GROUP.value());
		order.verify(openDebtPolicy).openDebt(GROUP, BOB, ALICE);
		order.verify(payments).save(payment);
		order.verify(outbox)
			.command(eq("group"), eq("group.check-payment"), eq(1), any(), eq(payment.paymentId().value().toString()));
		assertThat(payment.status()).isEqualTo(PaymentStatus.CHECKING);
	}

	@Test
	void aRefusedRecordLeavesNothingBehind() {
		// given
		bobOwesAlice("100.00");

		// when / then
		assertThatThrownBy(() -> service.record(bobPaysAlice("100.01"))).isInstanceOfSatisfying(DomainException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.PAYMENT_EXCEEDS_OPEN_DEBT));
		verify(payments, never()).save(any());
		verifyNoInteractions(outbox);
	}

	@Test
	void theGroupsAgreementMakesAPaymentPendingAndSendsNothing() {
		// given
		SettlementPayment payment = new SettlementPaymentFixture().record();
		when(payments.findById(payment.paymentId().value())).thenReturn(Optional.of(payment));

		// when
		service.applyGroupFacts(payment.paymentId(), facts(GroupFacts.Status.OPEN, BOB, ALICE));

		// then
		assertThat(payment.status()).isEqualTo(PaymentStatus.PENDING);
		verify(payments).saveAndFlush(payment);
		verifyNoInteractions(outbox, ledgerService);
	}

	@Test
	void theGroupsAgreementBooksAWaiverAndAnnouncesIt() {
		// given
		SettlementPayment waiver = new SettlementPaymentFixture().withAmount("90.00").waive();
		when(payments.findById(waiver.paymentId().value())).thenReturn(Optional.of(waiver));

		// when
		service.applyGroupFacts(waiver.paymentId(), facts(GroupFacts.Status.OPEN, BOB, ALICE));

		// then
		assertThat(waiver.status()).isEqualTo(PaymentStatus.WAIVED);
		verify(ledgerService).bookDebtWaiver(any());
		verify(outbox).event(eq("settlement.debt-waived"), eq(1), any());
	}

	@Test
	void aRefusalDeletesThePaymentAndTellsTheActorWhy() {
		// given
		SettlementPayment payment = new SettlementPaymentFixture().record();
		when(payments.findById(payment.paymentId().value())).thenReturn(Optional.of(payment));

		// when bob is no longer a member
		service.applyGroupFacts(payment.paymentId(), facts(GroupFacts.Status.OPEN, ALICE));

		// then
		verify(payments).delete(payment);
		verify(outbox).event(eq("settlement.payment-not-recorded"), eq(1), any());
		verifyNoInteractions(ledgerService);
	}

	@Test
	void anAnswerForAPaymentThatIsNoLongerCheckingIsIgnored() {
		// given the deadline already gave it up
		SettlementPaymentId gone = new SettlementPaymentFixture().record().paymentId();
		when(payments.findById(gone.value())).thenReturn(Optional.empty());

		// when
		service.applyGroupFacts(gone, facts(GroupFacts.Status.OPEN, BOB, ALICE));

		// then
		verify(payments, never()).saveAndFlush(any());
		verify(payments, never()).delete(any());
		verify(outbox, never()).event(anyString(), anyInt(), any());
	}

	@Test
	void confirmBooksThePaymentInTheSameCallAndAnnouncesIt() {
		// given
		SettlementPayment payment = new SettlementPaymentFixture().build();
		when(payments.findById(payment.paymentId().value())).thenReturn(Optional.of(payment));

		// when
		service.confirm(ALICE, payment.paymentId());

		// then
		var order = inOrder(payments, ledgerService, outbox);
		order.verify(payments).saveAndFlush(payment);
		order.verify(ledgerService).bookSettlementPayment(any());
		order.verify(outbox).event(eq("settlement.payment-confirmed"), eq(1), any());
	}

	private void bobOwesAlice(String openDebt) {
		when(ledgers.findForUpdate(GROUP.value())).thenReturn(Optional.of(new GroupLedger(GROUP)));
		when(openDebtPolicy.openDebt(GROUP, BOB, ALICE)).thenReturn(Money.eur(openDebt));
	}

	private static RecordSettlementPaymentCommand bobPaysAlice(String amount) {
		return new RecordSettlementPaymentCommand(GROUP, BOB, ALICE, Money.eur(amount), "Bank transfer");
	}

	private static GroupFacts facts(GroupFacts.Status status, UserId... activeMembers) {
		return new GroupFacts(status, Set.of(activeMembers));
	}

}
