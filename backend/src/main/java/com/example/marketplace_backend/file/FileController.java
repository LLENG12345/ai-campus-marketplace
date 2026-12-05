package com.example.marketplace_backend.file;

import java.nio.file.Files;
import com.example.marketplace_backend.common.*;
import org.springframework.core.io.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/files")
public class FileController {
    private final FileService service;

    public FileController(FileService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<FileService.View> upload(@RequestPart("file") MultipartFile file) {
        return ApiResponse.ok(service.upload(file));
    }

    @GetMapping("/{id:[0-9]+}")
    public ResponseEntity<Resource> get(@PathVariable Long id) {
        var descriptor = service.authorizeRead(id);
        if (!Files.isRegularFile(descriptor.path()) || !Files.isReadable(descriptor.path())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "图片文件不可用");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(descriptor.type()))
                .header("X-Content-Type-Options", "nosniff")
                .header("Cache-Control", "no-store")
                .body(new FileSystemResource(descriptor.path()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }
}
