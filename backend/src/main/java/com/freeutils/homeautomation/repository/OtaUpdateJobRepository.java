package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.OtaUpdateJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OtaUpdateJobRepository extends JpaRepository<OtaUpdateJob, Long> {
    List<OtaUpdateJob> findByDeviceIdOrderByRequestedAtDesc(Long deviceId);
    List<OtaUpdateJob> findByDeviceIdInOrderByRequestedAtDesc(Collection<Long> deviceIds);
    Optional<OtaUpdateJob> findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(Long deviceId, Collection<OtaUpdateJob.Status> statuses);
    Optional<OtaUpdateJob> findTopByDeviceIdOrderByRequestedAtDesc(Long deviceId);
    Optional<OtaUpdateJob> findTopByDeviceIdAndFirmwareReleaseIdOrderByRequestedAtDesc(Long deviceId, Long firmwareReleaseId);
    Optional<OtaUpdateJob> findByIdAndDeviceId(Long id, Long deviceId);
    List<OtaUpdateJob> findByFirmwareReleaseIdAndStatusIn(Long firmwareReleaseId, Collection<OtaUpdateJob.Status> statuses);
    List<OtaUpdateJob> findByStatusInAndRequestedAtBefore(Collection<OtaUpdateJob.Status> statuses, Instant requestedAtBefore);
    List<OtaUpdateJob> findByStatusInAndStartedAtBefore(Collection<OtaUpdateJob.Status> statuses, Instant startedAtBefore);
    List<OtaUpdateJob> findByDeviceIdAndStatusIn(Long deviceId, Collection<OtaUpdateJob.Status> statuses);
}
