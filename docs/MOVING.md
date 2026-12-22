# Moving the settlement module into this repository

The full guide with the reasons: `../sharewise/docs/moving/README.md`. This is the checklist for **settlement**.

- [ ] Set up once: both repositories side by side, `git config core.hooksPath .githooks`, `docker compose up -d db keycloak rabbitmq` in `sharewise`.
- [ ] The messages of this service read in `../sharewise/docs/specs/2026-12-20-microservices-tooling/messages.md` (agreed 21.12); a change goes there by pull request, with the other side's yes.
  - publishes: SettlementPaymentConfirmed, SettlementPaymentRejected, DebtWaived, SettlementPaymentNotRecorded; CheckPayment (to group); the saga replies
  - consumes: the expense events (to book them); GroupFacts (reply); ConfirmZeroBalance (saga); group.created, member-joined, member-left, member-removed (read copy)
- [ ] The module's packages copied from `../sharewise/backend/src/main/java/de/hsh/favs/sharewise/settlement/` into `src/main/java/de/hsh/favs/sharewise/settlement/`, the tests likewise, what it uses from `shared` copied in.
- [ ] Its migrations from `../sharewise/backend/src/main/resources/db/migration/settlement/` into `src/main/resources/db/migration/` (after `V1`, numbers kept).
- [ ] Every call across the module border replaced (a command and reply, a read copy, or the page asking through the gateway); every event for others sent with `Outbox`; every listener for others' events a `MessageHandler`, its type under `sharewise.messaging.consumes`.
- [ ] A change to this service's HTTP paths (e.g. 202 instead of 201): a pull request to `../sharewise/docs/api/openapi.yaml` first, the gateway's contract for all services.
- [ ] The ping example removed (`PingService`, `PingHandler`, `PingRoundTripTest`, `settlement.pinged`).
- [ ] `./mvnw verify` green, pull request, merged.
- [ ] In `sharewise`, one pull request: the modulith side, the module deleted from `backend/` **except its migrations** (without them the modulith does not start on production's database) and the `api` types others still listen to (move guide, step 7), the tag in `deploy/services/services.env`, the compose entries, the gateway route; the e2e run green.
- [ ] After that merge: the `production-reset` workflow (app data reset, logins kept).

keep the booked-once rule (R14, `settlement_ledger_entry_once`) next to the library's claim: it also catches a fact re-sent under a new message id. A confirmed payment and a waiver must still be booked without loss once Spring Modulith is gone (architecture design, section 6, "Inside settlement").

## Still missing (22.12)

- Nothing answers `group.check-payment` yet, neither the modulith nor `sharewise-group`: agree with group who builds it and where, before this service goes live.
- `group.created` is agreed but not sent yet (`GroupOutboxListener` in the modulith); the read copy needs it.
- The 202 answers (architecture design, section 4) are not in `openapi.yaml` yet: contract first.
