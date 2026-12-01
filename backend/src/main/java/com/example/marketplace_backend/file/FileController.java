package com.example.marketplace_backend.file;
import com.example.marketplace_backend.common.ApiResponse;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
@RestController @RequestMapping("/api/files")
public class FileController {
    private final FileService service;
    public FileController(FileService service){this.service=service;}
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<FileService.View> upload(@RequestPart("file") MultipartFile file){return ApiResponse.ok(service.upload(file));}
    @GetMapping("/{id:[0-9]+}") public ResponseEntity<byte[]> get(@PathVariable Long id){
        var content=service.read(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.type()))
                .header("X-Content-Type-Options","nosniff").header("Cache-Control","no-store")
                .body(content.bytes());
    }
    @DeleteMapping("/{id}") public ApiResponse<Void> delete(@PathVariable Long id){service.delete(id);return ApiResponse.ok(null);}
}
