package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.SchedulerExecutionHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SchedulerExecutionHistoryRepository extends JpaRepository<SchedulerExecutionHistory, Long> {

    Optional<SchedulerExecutionHistory> findBySchedulerIdAndOccurrenceAt(Long schedulerId, Instant occurrenceAt);

    List<SchedulerExecutionHistory> findBySchedulerIdOrderByIdDesc(Long schedulerId);

    List<SchedulerExecutionHistory> findByOccurrenceAtBeforeAndExecutedAtIsNull(Instant before);

    @Modifying
    @Query("delete from SchedulerExecutionHistory h where h.scheduler.id = :id")
    void deleteBySchedulerId(@Param("id") Long id);
}
