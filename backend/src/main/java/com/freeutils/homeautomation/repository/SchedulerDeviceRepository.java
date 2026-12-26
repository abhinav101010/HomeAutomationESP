package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.SchedulerDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SchedulerDeviceRepository extends JpaRepository<SchedulerDevice, Long> {

    List<SchedulerDevice> findBySchedulerIdOrderByIdAsc(Long schedulerId);

    java.util.Optional<SchedulerDevice> findBySchedulerIdAndDeviceId(Long schedulerId, Long deviceId);

    @Modifying
    @Query("delete from SchedulerDevice sd where sd.scheduler.id = :schedulerId")
    void deleteBySchedulerId(@Param("schedulerId") Long schedulerId);

    @Modifying
    @Query("delete from SchedulerDevice sd where sd.deviceId = :deviceId")
    void deleteByDeviceId(@Param("deviceId") Long deviceId);

    boolean existsBySchedulerIdAndDeviceId(Long schedulerId, Long deviceId);
}
