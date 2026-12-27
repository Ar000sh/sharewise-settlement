package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.messaging.IncomingMessage;
import de.hsh.favs.sharewise.messaging.MessageHandler;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Keeps the read copy of the memberships: the person joined the group. */
@Component
class MemberJoinedHandler implements MessageHandler {

	private final MembershipService memberships;

	MemberJoinedHandler(MembershipService memberships) {
		this.memberships = memberships;
	}

	@Override
	public String type() {
		return "group.member-joined";
	}

	@Override
	public void handle(IncomingMessage message) {
		Body body = message.payload(Body.class);
		memberships.joined(new GroupId(body.groupId()), new UserId(body.userId()), body.groupName(),
				message.occurredAt());
	}

	/** The fields of the message this service needs. */
	private record Body(UUID groupId, String groupName, UUID userId) {
	}

}
