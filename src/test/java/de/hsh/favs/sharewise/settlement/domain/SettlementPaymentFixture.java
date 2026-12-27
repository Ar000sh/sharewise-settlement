package de.hsh.favs.sharewise.settlement.domain;

import de.hsh.favs.sharewise.settlement.MutableClock;
import de.hsh.favs.sharewise.settlement.People;
import java.time.Instant;
import java.util.UUID;

/**
 * Test data for a {@link SettlementPayment}. By default: Bob pays Alice 270.00 EUR of the
 * 300.00 EUR he owes her, with the note "Bank transfer", at {@link MutableClock#START}.
 * The result always goes through {@link SettlementPayment#record} or
 * {@link SettlementPayment#waive}; {@link #build} and {@link #waived} also let the group
 * agree, as group's answer does in the service.
 */
public class SettlementPaymentFixture {

	public static final UserId ALICE = People.ALICE;

	public static final UserId BOB = People.BOB;

	public static final UserId CAROL = People.CAROL;

	public static final GroupId GROUP = new GroupId(UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001"));

	private UserId fromDebtor = BOB;

	private UserId toCreditor = ALICE;

	private Money amount = Money.eur("270.00");

	private Money openDebt = Money.eur("300.00");

	private String note = "Bank transfer";

	private Instant now = MutableClock.START;

	public SettlementPaymentFixture withFromDebtor(UserId fromDebtor) {
		this.fromDebtor = fromDebtor;
		return this;
	}

	public SettlementPaymentFixture withToCreditor(UserId toCreditor) {
		this.toCreditor = toCreditor;
		return this;
	}

	public SettlementPaymentFixture withAmount(String amount) {
		this.amount = Money.eur(amount);
		return this;
	}

	public SettlementPaymentFixture withOpenDebt(String openDebt) {
		this.openDebt = Money.eur(openDebt);
		return this;
	}

	public SettlementPaymentFixture withNote(String note) {
		this.note = note;
		return this;
	}

	public SettlementPaymentFixture withNow(Instant now) {
		this.now = now;
		return this;
	}

	/** A reported payment, CHECKING while the group is asked. */
	public SettlementPayment record() {
		return SettlementPayment.record(GROUP, fromDebtor, toCreditor, amount, openDebt, note, now);
	}

	/** A reported payment the group agreed to: PENDING, waiting for the creditor. */
	public SettlementPayment build() {
		SettlementPayment payment = record();
		payment.accept(now);
		return payment;
	}

	/**
	 * A debt waiver, CHECKING while the group is asked: the creditor forgives the
	 * fixture's amount, the note is the reason.
	 */
	public SettlementPayment waive() {
		return SettlementPayment.waive(GROUP, toCreditor, fromDebtor, amount, openDebt, note, now);
	}

	/** A debt waiver the group agreed to: WAIVED. */
	public SettlementPayment waived() {
		SettlementPayment payment = waive();
		payment.accept(now);
		return payment;
	}

}
