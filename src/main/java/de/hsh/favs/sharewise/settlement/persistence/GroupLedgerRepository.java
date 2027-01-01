package de.hsh.favs.sharewise.settlement.persistence;

import de.hsh.favs.sharewise.settlement.api.MemberBalance;
import de.hsh.favs.sharewise.settlement.domain.GroupLedger;
import de.hsh.favs.sharewise.settlement.domain.GroupId;
import de.hsh.favs.sharewise.settlement.domain.Money;
import de.hsh.favs.sharewise.settlement.domain.UserId;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GroupLedgerRepository extends JpaRepository<GroupLedger, UUID> {

	/** Locked, so two events for the same group are applied one after the other. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select l from GroupLedger l where l.groupId = :groupId")
	Optional<GroupLedger> findForUpdate(@Param("groupId") UUID groupId);

	/**
	 * Race-free "create on first event": two first events cannot both insert the same
	 * ledger.
	 */
	@Modifying
	@Query(value = "INSERT INTO settlement_ledgers (group_id) VALUES (:groupId) ON CONFLICT DO NOTHING",
			nativeQuery = true)
	void createIfAbsent(@Param("groupId") UUID groupId);

	/**
	 * Whether this reference (expense, revision, removal, payment or waiver) is already
	 * booked; asked after the lock is taken. Reads the processed references, not the
	 * entries: a correction of only the title or the date writes no entry and is booked
	 * all the same.
	 */
	@Query(value = "SELECT count(*) > 0 FROM settlement_booked_references "
			+ "WHERE group_id = :groupId AND reference_id = :referenceId", nativeQuery = true)
	boolean isBooked(@Param("groupId") UUID groupId, @Param("referenceId") UUID referenceId);

	/**
	 * Remembers that this reference is booked, whether or not it wrote entries; in the
	 * transaction of the booking.
	 */
	@Modifying
	@Query(value = "INSERT INTO settlement_booked_references (group_id, reference_id, booked_at) "
			+ "VALUES (:groupId, :referenceId, :bookedAt) ON CONFLICT DO NOTHING", nativeQuery = true)
	void markBooked(@Param("groupId") UUID groupId, @Param("referenceId") UUID referenceId,
			@Param("bookedAt") Instant bookedAt);

	/** Those of {@code referenceIds} that are booked in this group. */
	@Query(value = "SELECT reference_id FROM settlement_booked_references "
			+ "WHERE group_id = :groupId AND reference_id IN (:referenceIds)", nativeQuery = true)
	List<UUID> bookedAmong(@Param("groupId") UUID groupId, @Param("referenceIds") Collection<UUID> referenceIds);

	/**
	 * The balance of every person that has entries, summed by the database instead of
	 * loading all entries.
	 */
	@Query("select e.userId as userId, sum(e.deltaAmount) as amount from LedgerEntry e "
			+ "where e.ledger.groupId = :groupId group by e.userId")
	List<UserTotal> totals(@Param("groupId") UUID groupId);

	/**
	 * The booked balance of every person that has entries, in EUR: {@link #totals} as
	 * {@link MemberBalance}s. The one place that turns the database sums into balances;
	 * the open debt, the plan and the {@code Balances} port all read through it.
	 */
	default List<MemberBalance> balances(GroupId group) {
		return totals(group.value()).stream()
			.map(total -> new MemberBalance(new UserId(total.getUserId()), Money.eur(total.getAmount())))
			.toList();
	}

	interface UserTotal {

		UUID getUserId();

		BigDecimal getAmount();

	}

}
