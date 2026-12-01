package com.example.marketplace_backend.user;
import com.example.marketplace_backend.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/users/me/avatar")
public class AvatarController {
    private final AvatarService service;
    public AvatarController(AvatarService service){this.service=service;}
    public record Input(@Positive Long fileId){}
    @PutMapping public ApiResponse<UserView> set(@Valid @RequestBody Input input){return ApiResponse.ok(service.set(input.fileId()));}
}
