package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * group's question {@code settlement.confirm-zero-balance} (messages.md): whether the
 * members are at 0 before a leave, a removal or an archive. The correlation id is the
 * saga id and goes back with the answer; the rules are applied by the service.
 */
@Component
class ConfirmZeroBalanceHandler implements MessageHandler {

	private final ZeroBalanceService zeroBalance;

	ConfirmZeroBalanceHandler(ZeroBalanceService zeroBalance) {
		this.zeroBalance = zeroBalance;
	}

	@Override
	public String type() {
		return "settlement.confirm-zero-balance";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		zeroBalance.confirmZeroBalance(message.correlationId(), new GroupId(body.groupId()),
				Objects.requireNonNullElse(body.members(), List.of()),
				Objects.requireNonNullElse(body.bookingReferences(), List.of()));
	}

	/** The fields of the message, as messages.md names them. */
	private record Body(UUID groupId, List<UUID> members, List<UUID> bookingReferences) {
	}

}
