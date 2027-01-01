package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.settlement.api.ExpenseCorrected;
import de.hsh.favs.sharewise.settlement.api.ExpenseId;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Books a correction as the difference between the two versions (R7, R14). */
@Component
class ExpenseCorrectedHandler implements MessageHandler {

	private final GroupLedgerService ledgers;

	ExpenseCorrectedHandler(GroupLedgerService ledgers) {
		this.ledgers = ledgers;
	}

	@Override
	public String type() {
		return "expense.corrected";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		ledgers.bookCorrection(new ExpenseCorrected(new ExpenseId(body.expenseId()), new GroupId(body.groupId()),
				body.revisionId(), new UserId(body.correctedBy()), new UserId(body.previousPaidBy()),
				body.previousTotalAmount().toMoney(), ExpenseShareBody.toShares(body.previousShares()),
				new UserId(body.paidBy()), body.totalAmount().toMoney(), ExpenseShareBody.toShares(body.shares()),
				message.occurredAt()));
	}

	/** The fields of the message this service needs. */
	private record Body(UUID expenseId, UUID groupId, UUID revisionId, UUID correctedBy, UUID previousPaidBy,
			MoneyBody previousTotalAmount, List<ExpenseShareBody> previousShares, UUID paidBy, MoneyBody totalAmount,
			List<ExpenseShareBody> shares) {
	}

}
