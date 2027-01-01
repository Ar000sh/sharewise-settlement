-- settlement is a service of its own and asks the group before a payment or waiver counts (architecture design,
-- section 4). Both start CHECKING (PaymentStatus) and need to know what they are: a reported PAYMENT or a WAIVER
-- (SettlementChange, the field "change" of messages.md). V404 of the modulith (its processed messages) is not
-- here: the service claims messages in the library's processed_messages table (V1).
ALTER TABLE settlement_payments ADD COLUMN change VARCHAR(10);
UPDATE settlement_payments SET change = CASE WHEN status = 'WAIVED' THEN 'WAIVER' ELSE 'PAYMENT' END;
ALTER TABLE settlement_payments ALTER COLUMN change SET NOT NULL;

-- the deadline looks for CHECKING payments older than 60 s
CREATE INDEX settlement_payments_checking ON settlement_payments (created_at) WHERE status = 'CHECKING';
