package com.inuteamflow.server.domain.verification.repository;

import com.inuteamflow.server.domain.verification.entity.VerificationToken;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VerificationTokenRepository extends JpaRepository<VerificationToken, Long> {

    Optional<VerificationToken> findByTokenHash(String tokenHash);

    // 같은 토큰으로 동시에 요청해도 한 요청만 1을 받도록, 삭제된 행 수로 사용 여부를 판단한다.
    @Modifying
    @Query("DELETE FROM VerificationToken vt WHERE vt.tokenHash = :tokenHash")
    int deleteByTokenHash(@Param("tokenHash") String tokenHash);

    @Modifying
    @Query("DELETE FROM VerificationToken vt WHERE vt.expiresAt <= :now")
    void deleteExpired(@Param("now") LocalDateTime now);
}
