package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.Scheduler;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SchedulerRepository extends JpaRepository<Scheduler, Long> {

    List<Scheduler> findByUserIdOrderByIdDesc(Long userId);

    Optional<Scheduler> findByIdAndUserId(Long id, Long userId);

    /**
     * Due schedulers: enabled and next_run_at in the past/present. Completed ONCE
     * schedules are excluded by the caller/service (they are not re-executed).
     */
    @Query("select s from Scheduler s where s.enabled = true and s.nextRunAt is not null and s.nextRunAt <= :now order by s.nextRunAt asc")
    List<Scheduler> findDue(@Param("now") Instant now);

    /**
     * Atomically claims a due scheduler for execution by setting claimedAt.
     * Returns affected row count: 1 = claimed by this caller, 0 = not claimable
     * (already claimed recently, not due, or disabled). The stale window allows
     * reclaiming claims left behind by a crashed instance.
     */
    @Modifying
    @Query("update Scheduler s set s.claimedAt = :now where s.id = :id "
            + "and s.enabled = true and s.nextRunAt is not null and s.nextRunAt <= :now "
            + "and (s.claimedAt is null or s.claimedAt < :staleCutoff)")
    int claim(@Param("id") Long id, @Param("now") Instant now, @Param("staleCutoff") Instant staleCutoff);

    /** Disables all schedules for a user (used during account deletion to prevent new executions). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Scheduler s set s.enabled = false, s.nextRunAt = null, s.claimedAt = null where s.userId = :userId")
    int disableAllByUserId(@Param("userId") Long userId);
}
