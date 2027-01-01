package de.hsh.favs.sharewise.settlement.domain;

import java.util.Set;

/**
 * What the group answered about a payment or waiver ({@code settlement.group-facts},
 * messages.md): the group's status and which of the asked people are active members.
 * group reports facts and does not decide; settlement applies its rules to them
 * (architecture design, section 4).
 */
public record GroupFacts(Status status, Set<UserId> activeMembers) {

	public GroupFacts {
		activeMembers = Set.copyOf(activeMembers);
	}

	/** The group's status as group reports it, or NOT_FOUND when there is no group. */
	public enum Status {

		OPEN, CLOSED_FOR_SETTLEMENT, ARCHIVED, NOT_FOUND

	}

}
