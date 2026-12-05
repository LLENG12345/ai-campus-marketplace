package com.example.marketplace_backend.file;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.files.orphan-cleanup.enabled", havingValue = "true")
public class FileOrphanCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(FileOrphanCleanupJob.class);
    private final UploadedFileRepository files;
    private final FileService service;
    private final long graceHours;

    public FileOrphanCleanupJob(UploadedFileRepository files, FileService service,
                                @Value("${app.files.orphan-cleanup.grace-hours:24}") long graceHours) {
        this.files = files;
        this.service = service;
        this.graceHours = Math.max(1, graceHours);
    }

    @Scheduled(fixedDelayString = "${app.files.orphan-cleanup.interval-ms:3600000}")
    public void sweep() {
        Instant cutoff = Instant.now().minus(graceHours, ChronoUnit.HOURS);
        List<Long> ids = files.findOrphanIds(cutoff, PageRequest.of(0, 100));
        int removed = 0;
        for (Long id : ids) {
            if (service.purgeOrphan(id)) removed++;
        }
        if (removed > 0) {
            log.info("Cleaned up {} orphan uploaded files older than {}h", removed, graceHours);
        }
    }
}
