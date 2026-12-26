package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.Device;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<Device, Long> {
    List<Device> findByOwnerIdOrderByIdDesc(Long ownerId);
    List<Device> findByIdInAndOwnerId(List<Long> ids, Long ownerId);
    Optional<Device> findByIdAndOwnerId(Long id, Long ownerId);
    Optional<Device> findByUniqueId(String uniqueId);
    boolean existsByUniqueId(String uniqueId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Device d where d.id = :id and d.ownerId = :ownerId")
    Optional<Device> findByIdAndOwnerIdForUpdate(@Param("id") Long id, @Param("ownerId") Long ownerId);
}
