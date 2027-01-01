package de.hsh.favs.sharewise.settlement;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads what the service put in its outbox, so a test sees the messages exactly as they
 * leave: type, routing, correlation and the JSON body of messages.md. Every test uses new
 * ids, so a test filters by them rather than clearing the table.
 */
public class OutboxRows {

	private final JdbcTemplate jdbc;

	public OutboxRows(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The bodies of the messages of this type whose body mentions {@code id}. */
	public List<JsonNode> bodies(String type, Object id) {
		return jdbc
			.queryForList("SELECT payload::text FROM outbox WHERE type = ? AND payload::text LIKE ? ORDER BY position",
					String.class, type, "%" + id + "%")
			.stream()
			.map(JsonMapper.shared()::readTree)
			.toList();
	}

	/**
	 * The one message of this type about {@code id}, with its routing and correlation.
	 */
	public Map<String, Object> row(String type, Object id) {
		return jdbc.queryForMap(
				"SELECT exchange, routing_key, correlation_id, payload::text AS payload FROM outbox "
						+ "WHERE type = ? AND (payload::text LIKE ? OR correlation_id = ?)",
				type, "%" + id + "%", id.toString());
	}

	/** How many messages of this type mention {@code id}. */
	public int count(String type, Object id) {
		return bodies(type, id).size();
	}

}
