package de.hsh.favs.sharewise.settlement;

import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.util.UUID;

/**
 * A signed-in person for HTTP tests: a user id and the token {@link TestTokens} signs for
 * it. Plays the part of the modulith's {@code AccountFixture}; the service has no
 * accounts, so "signing up" is only a new id.
 */
public record Person(String name, UserId userId) {

	/** A new person with a fresh id. */
	public static Person signUp(String name) {
		return new Person(name, People.someone());
	}

	public static Person alice() {
		return new Person("Alice", People.ALICE);
	}

	public static Person bob() {
		return new Person("Bob", People.BOB);
	}

	public static Person carol() {
		return new Person("Carol", People.CAROL);
	}

	public static Person david() {
		return new Person("David", People.DAVID);
	}

	/** The {@code Authorization} header value. */
	public String bearer() {
		return TestTokens.bearer(userId);
	}

	public UUID id() {
		return userId.value();
	}

	public String idString() {
		return userId.value().toString();
	}

}
