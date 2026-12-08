package com.example.marketplace_backend.report;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, Long>, JpaSpecificationExecutor<Report> {
    boolean existsByProductIdAndReporterIdAndStatus(Long productId, Long reporterId, Report.Status status);

    /** 处理举报前对举报行加悲观写锁，串行化并发处置，避免两个管理员分别下架/驳回。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Report r where r.id = :id")
    Optional<Report> lockById(@Param("id") Long id);
}
