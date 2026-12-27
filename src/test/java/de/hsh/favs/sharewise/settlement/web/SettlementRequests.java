package de.hsh.favs.sharewise.settlement.web;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.hsh.favs.sharewise.settlement.Person;
import de.hsh.favs.sharewise.settlement.Scenario;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * HTTP calls for the settlement endpoints as a given user, so controller tests set up
 * state in one line. A {@code null} note is left out of the body.
 */
public class SettlementRequests {

	private static final String AUTHORIZATION = "Authorization";

	private final MockMvc mvc;

	private final JsonMapper json;

	private final Scenario scenario;

	public SettlementRequests(MockMvc mvc, JsonMapper json, Scenario scenario) {
		this.mvc = mvc;
		this.json = json;
		this.scenario = scenario;
	}

	public ResultActions plan(UUID group, Person caller) throws Exception {
		return mvc.perform(get("/groups/{id}/settlement-plan", group).header(AUTHORIZATION, caller.bearer()));
	}

	public ResultActions record(UUID group, Person debtor, Person creditor, String amount, String note)
			throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("toCreditor", creditor.idString());
		body.put("amount", amount);
		if (note != null) {
			body.put("note", note);
		}
		return recordRaw(group, debtor, json.writeValueAsString(body));
	}

	/**
	 * Records a payment (expects 202) and lets the group agree, so it is PENDING; returns
	 * its id.
	 */
	public UUID recordedPayment(UUID group, Person debtor, Person creditor, String amount) throws Exception {
		UUID payment = idOf(record(group, debtor, creditor, amount, "Bank transfer").andExpect(status().isAccepted()));
		scenario.groupAgrees(payment, debtor, creditor);
		return payment;
	}

	/**
	 * Waives a debt (expects 202) and lets the group agree, so it is WAIVED and booked;
	 * returns its id.
	 */
	public UUID waivedDebt(UUID group, Person creditor, Person debtor, String amount, String note) throws Exception {
		UUID waiver = idOf(waive(group, creditor, debtor, amount, note).andExpect(status().isAccepted()));
		scenario.groupAgrees(waiver, creditor, debtor);
		return waiver;
	}

	/** The body is sent as given, for malformed amounts. */
	public ResultActions recordRaw(UUID group, Person debtor, String body) throws Exception {
		return mvc.perform(post("/groups/{id}/settlement-payments", group).header(AUTHORIZATION, debtor.bearer())
			.contentType(APPLICATION_JSON)
			.content(body));
	}

	public ResultActions history(UUID group, Person caller) throws Exception {
		return mvc.perform(get("/groups/{id}/settlement-payments", group).header(AUTHORIZATION, caller.bearer()));
	}

	public ResultActions confirm(UUID payment, Person caller) throws Exception {
		return mvc.perform(post("/settlement-payments/{id}/confirm", payment).header(AUTHORIZATION, caller.bearer()));
	}

	public ResultActions reject(UUID payment, Person caller, String note) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		if (note != null) {
			body.put("note", note);
		}
		return mvc.perform(post("/settlement-payments/{id}/reject", payment).header(AUTHORIZATION, caller.bearer())
			.contentType(APPLICATION_JSON)
			.content(json.writeValueAsString(body)));
	}

	public ResultActions waive(UUID group, Person creditor, Person debtor, String amount, String note)
			throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("fromDebtor", debtor.idString());
		body.put("amount", amount);
		if (note != null) {
			body.put("note", note);
		}
		return mvc.perform(post("/groups/{id}/debt-waivers", group).header(AUTHORIZATION, creditor.bearer())
			.contentType(APPLICATION_JSON)
			.content(json.writeValueAsString(body)));
	}

	/**
	 * {@code GET /me/settlement-payments}: the payments waiting for the caller's answer.
	 */
	public ResultActions awaitingMyAnswer(Person caller) throws Exception {
		return mvc.perform(get("/me/settlement-payments").header(AUTHORIZATION, caller.bearer()));
	}

	public String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString();
	}

	public UUID idOf(ResultActions result) throws Exception {
		return UUID.fromString(json.readTree(body(result)).get("id").asString());
	}

}
