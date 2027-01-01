# sharewise-settlement (the settlement service)

The **settlement** service of ShareWise. It is one of five services the modulith in `Ar000sh/sharewise` is split into (FAVS, Hochschule Hannover, WS 26/27). This repository is cloned **next to** `sharewise`: everything shared is read from `../sharewise/`, never copied here.

## What this service is

| | |
|---|---|
| Owns | GroupLedger, SettlementPayment; a read copy of the memberships (with group names) |
| Publishes | SettlementPaymentConfirmed, SettlementPaymentRejected, DebtWaived, SettlementPaymentNotRecorded; CheckPayment (to group); MemberBalanceStatusChanged (transitional, until group's saga ships); the saga replies ZeroBalanceConfirmed, BalanceNotZero, NotYet (to group) |
| Consumes | the expense events (to book them); GroupFacts (reply on the command queue); member-joined, member-left, member-removed (read copy; the creator's member-joined carries the group name, so group.created is not needed); ConfirmZeroBalance (group's saga, on the command queue) |
| Port | 8084 (fixed: local, CI, production) |
| Database | `sharewise_settlement`, its own; no other service reads it |

keep the booked-once rule (R14, `settlement_booked_references`, with `settlement_ledger_entry_once` behind it) next to the library's claim: it also catches a fact re-sent under a new message id. Every processed reference is remembered, also one that wrote no entry (a correction of only the title or the date), so the zero-balance check counts it as booked. A confirmed payment and a waiver must still be booked without loss once Spring Modulith is gone (architecture design, section 6, "Inside settlement").

## Read first
1. `../sharewise/docs/moving/README.md`: how a module moves into its service, the rules, the traps. This repository's checklist: `docs/MOVING.md`.
2. `../sharewise/docs/specs/2026-12-06-microservices-architecture/design.md`: the target (sections 2 to 6 for this service).
3. `../sharewise/docs/specs/2026-12-20-microservices-tooling/messages.md`: the messages and their fields, agreed on 21.12, the one contract for senders and receivers. A change there is a pull request in `sharewise`, agreed with the other side first.

## Sources of truth, in this order (as in `sharewise`)
1. The domain diagram `../sharewise/docs/domain/ShareWise_Domain_Model.drawio` decides the names.
2. `../sharewise/docs/api/openapi.yaml` decides the HTTP interface of every service: it is the gateway's contract (decided 21.12). A change to this service's paths is a pull request there first, in its own commit, before this repository implements it. There is no `openapi.yaml` in this repository.
3. `../sharewise/docs/conventions/` decides everything else (layers, naming, tests, code style). There is no copy here; a rule changes there.
4. Business rules R1 to R18, L1 to L6: `../sharewise/docs/domain/ShareWise_Requirements.md`. Code and Javadoc cite them: `(R4)`.

## How we work
- **Explain the why** and say what comes from the lecture slides and what is our choice (the project is presented and defended).
- **Messages only through the library** (`messaging/` in `sharewise`): send with `Outbox` inside the transaction of the data, receive with one `MessageHandler` per type and version in `application`. Never read another service's database.
- **Gates are not optional.** `git config core.hooksPath .githooks` once per clone; never use `--no-verify`.
- **Branches** `feature/`, `fix/`, `refactor/`, `chore/`; `main` only by pull request with a green `verify` check, merged with a merge commit. Commits `<type>(<scope>): <subject>`, one concern each, trailer `Co-Authored-By: Claude <model> <noreply@anthropic.com>` naming the model.
- **A release** of this service is a pull request in `sharewise` that changes its tag in `deploy/services/services.env`; the e2e run there must stay green.
- **Keep line endings** (the edit tools, not `sed -i`).

## Commands
`./mvnw verify` (Docker must run) · `./mvnw spring-javaformat:apply` · `./mvnw spring-boot:run`
