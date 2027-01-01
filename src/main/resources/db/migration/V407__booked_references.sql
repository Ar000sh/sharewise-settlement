-- Every booking reference the ledger has processed (expense id, revision id, removal id, payment id), also when it
-- wrote no entry: a correction of only the title or the date moves no money and so books no entry, but it is booked.
-- "Is it booked" (R14, and settlement.confirm-zero-balance) reads this table, not the entries. Filled with the
-- references booked before.
CREATE TABLE settlement_booked_references
(
  group_id     UUID        NOT NULL REFERENCES settlement_ledgers (group_id),
  reference_id UUID        NOT NULL,
  booked_at    TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (group_id, reference_id)
);

INSERT INTO settlement_booked_references (group_id, reference_id, booked_at)
SELECT group_id, reference_id, min(occurred_at)
FROM settlement_ledger_entries
GROUP BY group_id, reference_id;
