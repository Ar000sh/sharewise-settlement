-- The read copy of the memberships (architecture design, section 3): who is an active member of which group, and
-- the group's name for settlement's own messages. Fed by group.member-joined, group.member-left and
-- group.member-removed; never written by settlement itself and never read from group's database. One row per
-- person and group, kept after leaving (active false), so a late "joined" cannot bring back somebody who left:
-- changed_at is the occurred-at of the newest message, and an older message changes nothing.
CREATE TABLE settlement_memberships
(
  group_id   UUID         NOT NULL,
  user_id    UUID         NOT NULL,
  group_name VARCHAR(100) NOT NULL,
  active     BOOLEAN      NOT NULL,
  changed_at TIMESTAMPTZ  NOT NULL,
  PRIMARY KEY (group_id, user_id)
);
