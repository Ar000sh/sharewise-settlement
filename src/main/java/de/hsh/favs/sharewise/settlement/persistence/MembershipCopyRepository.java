package de.hsh.favs.sharewise.settlement.persistence;

import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The read copy of the memberships (table V406): settlement's own answer to "who is an
 * active member of this group, and what is it called", fed by group's events
 * (architecture design, section 3). Plain JDBC, because it is a projection with one
 * upsert, not an aggregate.
 */
@Repository
public class MembershipCopyRepository {

	/**
	 * Newest wins: a message only changes the row when it is newer than the last one, so
	 * messages that arrive out of order (left before joined) end in the right state.
	 */
	private static final String UPSERT = """
			INSERT INTO settlement_memberships (group_id, user_id, group_name, active, changed_at)
			VALUES (?, ?, ?, ?, ?)
			ON CONFLICT (group_id, user_id) DO UPDATE
			SET group_name = excluded.group_name, active = excluded.active, changed_at = excluded.changed_at
			WHERE settlement_memberships.changed_at < excluded.changed_at""";

	private final JdbcTemplate jdbc;

	MembershipCopyRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Records that the person joined ({@code active}) or left or was removed, as of
	 * {@code changedAt}, unless a newer change is already stored.
	 */
	public void save(GroupId group, UserId user, String groupName, boolean active, Instant changedAt) {
		jdbc.update(UPSERT, group.value(), user.value(), groupName, active, Timestamp.from(changedAt));
	}

	/** Whether settlement has heard of the group at all. */
	public boolean knowsGroup(GroupId group) {
		return Boolean.TRUE
			.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM settlement_memberships WHERE group_id = ?)",
					Boolean.class, group.value()));
	}

	public boolean isActiveMember(GroupId group, UserId user) {
		return Boolean.TRUE.equals(jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM settlement_memberships WHERE group_id = ? AND user_id = ? AND active)",
				Boolean.class, group.value(), user.value()));
	}

	/** The group's active members, sorted by user id. */
	public List<UserId> activeMembers(GroupId group) {
		return jdbc.query("SELECT user_id FROM settlement_memberships WHERE group_id = ? AND active ORDER BY user_id",
				(row, n) -> new UserId(row.getObject("user_id", UUID.class)), group.value());
	}

	/**
	 * The group's name as its events carry it; empty when settlement has not heard of it.
	 */
	public Optional<String> groupName(GroupId group) {
		return jdbc
			.query("SELECT group_name FROM settlement_memberships WHERE group_id = ? ORDER BY changed_at DESC LIMIT 1",
					(row, n) -> row.getString("group_name"), group.value())
			.stream()
			.findFirst();
	}

}
