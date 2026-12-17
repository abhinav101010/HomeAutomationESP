package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.Device;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<Device, Long> {
    List<Device> findByOwnerIdOrderByIdDesc(Long ownerId);
    Optional<Device> findByIdAndOwnerId(Long id, Long ownerId);
    Optional<Device> findByUniqueId(String uniqueId);
    boolean existsByUniqueId(String uniqueId);
}
