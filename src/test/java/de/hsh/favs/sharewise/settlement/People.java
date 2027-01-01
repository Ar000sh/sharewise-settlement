package de.hsh.favs.sharewise.settlement;

import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.UUID;

/**
 * The people of the Mallorca example with fixed ids, the same ids the contract's examples
 * use. The service has no accounts: a person is a user id, and {@link TestTokens} signs
 * them in.
 */
public final class People {

	public static final UserId ALICE = person(1);

	public static final UserId BOB = person(2);

	public static final UserId CAROL = person(3);

	public static final UserId DAVID = person(4);

	private People() {
	}

	/** A new person nobody else uses, for tests that need a stranger. */
	public static UserId someone() {
		return new UserId(UUID.randomUUID());
	}

	private static UserId person(int n) {
		return new UserId(UUID.fromString("aaaaaaaa-0000-0000-0000-%012d".formatted(n)));
	}

}
