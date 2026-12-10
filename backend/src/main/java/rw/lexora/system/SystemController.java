package rw.lexora.system;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {
    private final String name;

    public SystemController(@Value("${spring.application.name}") String name) {
        this.name = name;
    }

    public record SystemInfo(String name, String product, String tagline, String apiVersion) {}

    @GetMapping("/info")
    public ApiResponse<SystemInfo> info() {
        return ApiResponse.ok(new SystemInfo(name, "Lexora", "Manage with clarity. Practice with confidence.", "v1"));
    }
}
