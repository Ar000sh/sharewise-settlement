package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.settlement.api.SettlementPaymentId;
import de.hsh.favs.sharewise.settlement.domain.GroupFacts;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The group's answer to {@code group.check-payment}: its facts about the payment or
 * waiver whose id is the correlation id (messages.md). The rules are applied by the
 * service.
 */
@Component
class GroupFactsHandler implements MessageHandler {

	private final SettlementPaymentService payments;

	GroupFactsHandler(SettlementPaymentService payments) {
		this.payments = payments;
	}

	@Override
	public String type() {
		return "settlement.group-facts";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		payments.applyGroupFacts(new SettlementPaymentId(UUID.fromString(message.correlationId())),
				new GroupFacts(GroupFacts.Status.valueOf(body.groupStatus()),
						body.activeMembers().stream().map(UserId::new).collect(Collectors.toSet())));
	}

	/** The fields of the message this service needs; actorIsAdmin plays no part here. */
	private record Body(UUID groupId, String groupStatus, List<UUID> activeMembers) {
	}

}
