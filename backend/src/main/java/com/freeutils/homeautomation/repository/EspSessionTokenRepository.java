package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.entity.EspSessionToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.Optional;

@Repository
public interface EspSessionTokenRepository extends JpaRepository<EspSessionToken, Long> {

    Optional<EspSessionToken> findByToken(String token);

    void deleteByDeviceId(String deviceId);

    @Query("DELETE FROM EspSessionToken e WHERE e.expiresAt < :now")
    void deleteExpired(@Param("now") Instant now);
}
