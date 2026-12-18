package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.FirmwareRelease;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FirmwareReleaseRepository extends JpaRepository<FirmwareRelease, Long> {
    Optional<FirmwareRelease> findByVersion(String version);
    boolean existsByVersion(String version);
    List<FirmwareRelease> findByActiveTrueOrderByCreatedAtDesc();
    List<FirmwareRelease> findByActiveTrue();
    List<FirmwareRelease> findAllByOrderByCreatedAtDesc();
}
