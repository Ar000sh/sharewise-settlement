package de.hsh.favs.sharewise.settlement;

import de.hsh.favs.sharewise.settlement.api.ExpenseId;
import de.hsh.favs.sharewise.settlement.api.ExpenseRecorded;
import de.hsh.favs.sharewise.settlement.api.ExpenseShare;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Test data for the {@link ExpenseRecorded} fact settlement books. By default: a new
 * 900.00 EUR hotel paid by Alice and split equally between Alice, Bob, Carol and David.
 * The shares follow expense's equal split (leftover cents one each to the first
 * participants), so the fact always adds up.
 */
public class ExpenseRecordedFixture {

	public static final GroupId GROUP = new GroupId(UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001"));

	private ExpenseId expenseId = new ExpenseId(UUID.randomUUID());

	private GroupId groupId = GROUP;

	private UserId paidBy = People.ALICE;

	private UserId recordedBy = People.ALICE;

	private Money totalAmount = Money.eur("900.00");

	private List<UserId> participants = List.of(People.ALICE, People.BOB, People.CAROL, People.DAVID);

	private Instant occurredAt = MutableClock.START;

	public ExpenseRecordedFixture withExpenseId(ExpenseId expenseId) {
		this.expenseId = expenseId;
		return this;
	}

	public ExpenseRecordedFixture inGroup(GroupId groupId) {
		this.groupId = groupId;
		return this;
	}

	public ExpenseRecordedFixture paidBy(UserId paidBy) {
		this.paidBy = paidBy;
		return this;
	}

	public ExpenseRecordedFixture recordedBy(UserId recordedBy) {
		this.recordedBy = recordedBy;
		return this;
	}

	public ExpenseRecordedFixture withTotalAmount(String totalAmount) {
		this.totalAmount = Money.eur(totalAmount);
		return this;
	}

	public ExpenseRecordedFixture splitBetween(UserId... participants) {
		this.participants = List.of(participants);
		return this;
	}

	public ExpenseRecorded build() {
		return new ExpenseRecorded(expenseId, groupId, paidBy, recordedBy, totalAmount,
				equalShares(totalAmount, participants), occurredAt);
	}

	/** Expense's equal split (R4), repeated here because settlement only books shares. */
	public static List<ExpenseShare> equalShares(Money total, List<UserId> participants) {
		int count = participants.size();
		long base = total.minorUnits() / count;
		long remainder = total.minorUnits() % count;
		var shares = new ArrayList<ExpenseShare>(count);
		for (int i = 0; i < count; i++) {
			long units = base + (i < remainder ? 1 : 0);
			shares.add(new ExpenseShare(participants.get(i), Money.ofMinorUnits(units, total.currency())));
		}
		return List.copyOf(shares);
	}

}
