package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.settlement.api.ExpenseId;
import de.hsh.favs.sharewise.settlement.api.ExpenseRemoved;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Takes a removed expense back out of the balances (R8, R14). */
@Component
class ExpenseRemovedHandler implements MessageHandler {

	private final GroupLedgerService ledgers;

	ExpenseRemovedHandler(GroupLedgerService ledgers) {
		this.ledgers = ledgers;
	}

	@Override
	public String type() {
		return "expense.removed";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		ledgers.bookRemoval(new ExpenseRemoved(new ExpenseId(body.expenseId()), new GroupId(body.groupId()),
				body.removalId(), new UserId(body.removedBy()), new UserId(body.paidBy()), body.totalAmount().toMoney(),
				ExpenseShareBody.toShares(body.shares()), message.occurredAt()));
	}

	/** The fields of the message this service needs. */
	private record Body(UUID expenseId, UUID groupId, UUID removalId, UUID removedBy, UUID paidBy,
			MoneyBody totalAmount, List<ExpenseShareBody> shares) {
	}

}
