package de.hsh.favs.sharewise.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Sends messages to the service the way another service does: through RabbitMQ, with the
 * body as JSON text exactly as messages.md of the sharewise repository describes it.
 * Events go to {@code sharewise.events} by type, the group's reply to
 * {@code sharewise.commands} with the routing key {@code settlement} and the payment id
 * as correlation.
 */
public class Messages {

	private final RabbitTemplate rabbit;

	private final JdbcTemplate jdbc;

	public Messages(RabbitTemplate rabbit, JdbcTemplate jdbc) {
		this.rabbit = rabbit;
		this.jdbc = jdbc;
	}

	/** Sends a new event and waits until the service has processed it. */
	public UUID deliver(String type, String json) {
		return deliver(type, json, Instant.parse("2027-06-01T10:00:00Z"));
	}

	/** Sends a new event that happened at {@code occurredAt} and waits for it. */
	public UUID deliver(String type, String json, Instant occurredAt) {
		UUID id = UUID.randomUUID();
		send(id, "sharewise.events", type, type, json, occurredAt, null);
		awaitProcessed(id);
		return id;
	}

	/** Sends an event again under an id that was sent before, and waits a moment. */
	public void redeliver(UUID id, String type, String json) {
		send(id, "sharewise.events", type, type, json, Instant.parse("2027-06-01T10:00:00Z"), null);
	}

	/**
	 * Sends the group's reply to a check and waits until the service has processed it.
	 */
	public UUID reply(String type, String json, UUID correlation) {
		UUID id = UUID.randomUUID();
		send(id, "sharewise.commands", "settlement", type, json, Instant.now(), correlation.toString());
		awaitProcessed(id);
		return id;
	}

	/**
	 * Sends a command of another service to settlement, correlated by
	 * {@code correlation}, and waits until the service has processed it.
	 */
	public UUID ask(String type, String json, UUID correlation) {
		return reply(type, json, correlation);
	}

	private void send(UUID id, String exchange, String routingKey, String type, String json, Instant occurredAt,
			String correlation) {
		var message = MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
			.setContentType(MessageProperties.CONTENT_TYPE_JSON)
			.setHeader("message-id", id.toString())
			.setHeader("message-type", type)
			.setHeader("message-version", 1)
			.setHeader("occurred-at", occurredAt.toString());
		if (correlation != null) {
			message.setHeader("correlation-id", correlation);
		}
		rabbit.send(exchange, routingKey, message.build());
	}

	private void awaitProcessed(UUID id) {
		await().atMost(Duration.ofSeconds(15))
			.untilAsserted(
					() -> assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE message_id = ?",
							Integer.class, id))
						.isEqualTo(1));
	}

}
