package de.hsh.favs.sharewise.settlement.application;

import de.hsh.favs.sharewise.settlement.domain.DomainException;
import de.hsh.favs.sharewise.settlement.domain.ErrorCode;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import de.hsh.favs.sharewise.settlement.persistence.MembershipCopyRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What settlement knows about groups and their members, from its read copy (architecture
 * design, section 3). It answers the reads (balances, plan, payments); writes ask the
 * group itself ({@code group.check-payment}), because only the group knows the current
 * state.
 */
@Service
public class MembershipService {

	private final MembershipCopyRepository memberships;

	MembershipService(MembershipCopyRepository memberships) {
		this.memberships = memberships;
	}

	/**
	 * The check of every group-scoped read (D16): a group settlement has not heard of is
	 * 404, a person who is not an active member is 403.
	 * @throws DomainException with GROUP_NOT_FOUND or NOT_A_MEMBER
	 */
	@Transactional(readOnly = true)
	public void requireMember(GroupId group, UserId user) {
		if (!memberships.knowsGroup(group)) {
			throw new DomainException(ErrorCode.GROUP_NOT_FOUND, "Group not found");
		}
		if (!memberships.isActiveMember(group, user)) {
			throw new DomainException(ErrorCode.NOT_A_MEMBER, "You are not a member of this group");
		}
	}

	/** The group's active members, sorted by user id. */
	@Transactional(readOnly = true)
	public List<UserId> activeMembers(GroupId group) {
		return memberships.activeMembers(group);
	}

	/**
	 * The group's name for settlement's messages; empty when settlement has not heard of
	 * the group (a payment for a group that does not exist).
	 */
	@Transactional(readOnly = true)
	public Optional<String> groupName(GroupId group) {
		return memberships.groupName(group);
	}

	/** The person joined the group ({@code group.member-joined}). */
	@Transactional
	public void joined(GroupId group, UserId user, String groupName, Instant occurredAt) {
		memberships.save(group, user, groupName, true, occurredAt);
	}

	/**
	 * The person is no longer a member ({@code group.member-left} or
	 * {@code group.member-removed}).
	 */
	@Transactional
	public void gone(GroupId group, UserId user, String groupName, Instant occurredAt) {
		memberships.save(group, user, groupName, false, occurredAt);
	}

}
