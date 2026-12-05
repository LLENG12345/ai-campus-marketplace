package com.example.marketplace_backend.file;

import java.time.Instant;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface UploadedFileRepository extends JpaRepository<UploadedFile, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from UploadedFile f where f.id = :id")
    Optional<UploadedFile> lock(@Param("id") Long id);

    long countByOwnerIdAndDeletedFalse(Long ownerId);

    @Query("select coalesce(sum(f.byteSize), 0) from UploadedFile f where f.ownerId = :ownerId and f.deleted = false")
    long sumByteSizeByOwnerIdAndDeletedFalse(@Param("ownerId") Long ownerId);

    @Query("select f.id from UploadedFile f where f.deleted = false and f.createdAt < :cutoff "
            + "and not exists (select 1 from User u where u.avatarFileId = f.id) "
            + "and not exists (select 1 from ProductImage i where i.fileId = f.id) "
            + "order by f.id asc")
    List<Long> findOrphanIds(@Param("cutoff") Instant cutoff, Pageable pageable);
}
