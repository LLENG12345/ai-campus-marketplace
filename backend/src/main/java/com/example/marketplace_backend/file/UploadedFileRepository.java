package com.example.marketplace_backend.file;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface UploadedFileRepository extends JpaRepository<UploadedFile,Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select f from UploadedFile f where f.id=:id")
    Optional<UploadedFile> lock(@Param("id") Long id);
}
