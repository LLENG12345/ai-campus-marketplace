package com.example.marketplace_backend.file;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "uploaded_files")
public class UploadedFile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(nullable = false) public Long ownerId;
    @Column(nullable = false, unique = true, length = 100) public String storageKey;
    @Column(nullable = false, length = 40) public String contentType;
    @Column(nullable = false) public long byteSize;
    @Column(nullable = false) public boolean deleted;
    @Column(nullable = false, updatable = false) public Instant createdAt;

    @PrePersist void create() { createdAt = Instant.now(); }
}
