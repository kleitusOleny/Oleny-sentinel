package com.server.sentinel.controller;

import com.server.sentinel.service.TrafficMetricsService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/metrics")
@CrossOrigin(origins = "*")
public class MetricsController {

    private final TrafficMetricsService trafficMetricsService;

    public MetricsController(TrafficMetricsService trafficMetricsService) {
        this.trafficMetricsService = trafficMetricsService;
    }

    @GetMapping("/traffic")
    public ResponseEntity<Map<String, Object>> getTrafficMetrics() {
        return ResponseEntity.ok(trafficMetricsService.getTrafficOverview());
    }

    @PostMapping("/visit")
    public ResponseEntity<?> recordPageVisit(
            @RequestBody(required = false) Map<String, String> payload,
            HttpServletRequest request) {
        String path = payload != null ? payload.getOrDefault("path", "/") : "/";
        String clientIp = payload != null ? payload.get("clientIp") : null;
        if (clientIp == null || clientIp.isBlank()) {
            String cfIp = request.getHeader("CF-Connecting-IP");
            String xff = request.getHeader("X-Forwarded-For");
            clientIp = (cfIp != null && !cfIp.isBlank()) ? cfIp : (xff != null && !xff.isBlank() ? xff : request.getRemoteAddr());
        }
        trafficMetricsService.recordPageVisit(path, clientIp);
        return ResponseEntity.ok(Map.of("status", "ok"));
    }
}
