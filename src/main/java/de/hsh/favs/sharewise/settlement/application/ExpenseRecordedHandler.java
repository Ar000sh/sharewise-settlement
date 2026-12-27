package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.settlement.api.ExpenseId;
import de.hsh.favs.sharewise.settlement.api.ExpenseRecorded;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Books a recorded expense in its group's ledger (R14). */
@Component
class ExpenseRecordedHandler implements MessageHandler {

	private final GroupLedgerService ledgers;

	ExpenseRecordedHandler(GroupLedgerService ledgers) {
		this.ledgers = ledgers;
	}

	@Override
	public String type() {
		return "expense.recorded";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		ledgers.bookExpense(new ExpenseRecorded(new ExpenseId(body.expenseId()), new GroupId(body.groupId()),
				new UserId(body.paidBy()), new UserId(body.recordedBy()), body.totalAmount().toMoney(),
				ExpenseShareBody.toShares(body.shares()), message.occurredAt()));
	}

	/** The fields of the message this service needs. */
	private record Body(UUID expenseId, UUID groupId, UUID paidBy, UUID recordedBy, MoneyBody totalAmount,
			List<ExpenseShareBody> shares) {
	}

}
