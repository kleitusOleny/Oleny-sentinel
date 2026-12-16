package com.server.sentinel.service;

import com.server.sentinel.entity.SharedLinkEntity;
import com.server.sentinel.entity.TrafficDailyEntity;
import com.server.sentinel.repository.SharedLinkRepository;
import com.server.sentinel.repository.TrafficDailyRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Service
public class TrafficMetricsService {

    private static final Logger log = LoggerFactory.getLogger(TrafficMetricsService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter MINUTE_FMT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE);
    private static final int RETENTION_DAYS = 90;
    private static final int MAX_COUNTER_ENTRIES = 500;

    private final TrafficDailyRepository dailyRepository;
    private final SharedLinkRepository sharedLinkRepository;

    private volatile String currentDate;
    private volatile TrafficDailyEntity todayEntity;
    private final AtomicBoolean dirty = new AtomicBoolean(false);

    // Real-time tracking structures
    private final Set<String> todayUniqueIps = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> activeVisitorsMap = new ConcurrentHashMap<>(); // ip -> lastSeenMs
    private final Map<Long, long[]> minuteBuckets = new ConcurrentHashMap<>(); // epochMin -> [requests, visits]
    private final Map<String, EndpointCounter> endpointCounters = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> pageCounters = new ConcurrentHashMap<>();
    private final Deque<Long> recentLatencies = new ConcurrentLinkedDeque<>();
    private final Deque<Map<String, Object>> recentRequests = new ConcurrentLinkedDeque<>();

    private static class EndpointCounter {
        final AtomicLong count = new AtomicLong(0);
        final AtomicLong totalLatencyMs = new AtomicLong(0);
    }

    public TrafficMetricsService(TrafficDailyRepository dailyRepository, SharedLinkRepository sharedLinkRepository) {
        this.dailyRepository = dailyRepository;
        this.sharedLinkRepository = sharedLinkRepository;
    }

    @PostConstruct
    public void init() {
        cleanupOldMetrics();
        ensureTodayLoaded();
    }

    @PreDestroy
    public void shutdown() {
        flushToDatabase();
    }

    private synchronized void ensureTodayLoaded() {
        String todayStr = LocalDate.now(ZONE).toString();
        if (todayEntity != null && todayStr.equals(currentDate)) {
            return;
        }
        if (todayEntity != null && dirty.getAndSet(false)) {
            try {
                dailyRepository.save(todayEntity);
            } catch (Exception ignored) {}
        }
        currentDate = todayStr;
        todayUniqueIps.clear();
        todayEntity = dailyRepository.findById(todayStr).orElseGet(() -> new TrafficDailyEntity(todayStr));
    }

    @Scheduled(fixedRate = 15000)
    public void flushToDatabase() {
        if (!dirty.getAndSet(false) || todayEntity == null) {
            return;
        }
        try {
            synchronized (this) {
                dailyRepository.save(todayEntity);
            }
        } catch (Exception e) {
            log.warn("Khong the luu traffic_daily_stats vao MySQL: {}", e.getMessage());
            dirty.set(true);
        }
    }

    public void recordApiRequest(String method, String path, int status, long latencyMs, String clientIp) {
        ensureTodayLoaded();

        long now = System.currentTimeMillis();
        long epochMin = now / 60_000L;

        synchronized (this) {
            todayEntity.setTotalRequests(todayEntity.getTotalRequests() + 1);
            if (status >= 200 && status < 400) {
                todayEntity.setSuccess2xx(todayEntity.getSuccess2xx() + 1);
            } else if (status >= 400 && status < 500) {
                todayEntity.setError4xx(todayEntity.getError4xx() + 1);
            } else if (status >= 500) {
                todayEntity.setError5xx(todayEntity.getError5xx() + 1);
            }
            todayEntity.setTotalLatencyMs(todayEntity.getTotalLatencyMs() + Math.max(0, latencyMs));

            if (clientIp != null && !clientIp.isEmpty()) {
                if (todayUniqueIps.add(clientIp)) {
                    todayEntity.setUniqueVisitors(Math.max(todayEntity.getUniqueVisitors(), todayUniqueIps.size()));
                }
            }
            dirty.set(true);
        }

        if (clientIp != null && !clientIp.isEmpty()) {
            activeVisitorsMap.put(clientIp, now);
        }

        minuteBuckets.compute(epochMin, (k, v) -> {
            if (v == null) v = new long[]{0L, 0L};
            v[0]++;
            return v;
        });
        pruneOldMinuteBuckets(epochMin);

        String endpointKey = method + " " + normalizeEndpointPath(path);
        EndpointCounter ec = endpointCounters.computeIfAbsent(endpointKey, k -> new EndpointCounter());
        ec.count.incrementAndGet();
        ec.totalLatencyMs.addAndGet(Math.max(0, latencyMs));

        recentLatencies.addLast(Math.max(0, latencyMs));
        while (recentLatencies.size() > 500) {
            recentLatencies.pollFirst();
        }

        Map<String, Object> reqLog = new LinkedHashMap<>();
        reqLog.put("method", method);
        reqLog.put("path", path);
        reqLog.put("status", status);
        reqLog.put("latencyMs", latencyMs);
        reqLog.put("clientIp", maskOrCleanIp(clientIp));
        reqLog.put("timestamp", now);
        recentRequests.addFirst(reqLog);
        while (recentRequests.size() > 20) {
            recentRequests.pollLast();
        }
    }

    public void recordPageVisit(String path, String clientIp) {
        ensureTodayLoaded();

        long now = System.currentTimeMillis();
        long epochMin = now / 60_000L;

        synchronized (this) {
            todayEntity.setPageVisits(todayEntity.getPageVisits() + 1);
            if (clientIp != null && !clientIp.isEmpty()) {
                if (todayUniqueIps.add(clientIp)) {
                    todayEntity.setUniqueVisitors(Math.max(todayEntity.getUniqueVisitors(), todayUniqueIps.size()));
                }
            }
            dirty.set(true);
        }

        if (clientIp != null && !clientIp.isEmpty()) {
            activeVisitorsMap.put(clientIp, now);
        }

        minuteBuckets.compute(epochMin, (k, v) -> {
            if (v == null) v = new long[]{0L, 0L};
            v[1]++;
            return v;
        });
        pruneOldMinuteBuckets(epochMin);

        String cleanPage = (path == null || path.isEmpty()) ? "/" : path;
        pageCounters.computeIfAbsent(cleanPage, k -> new AtomicLong(0)).incrementAndGet();
    }

    @Cacheable("trafficOverview")
    public Map<String, Object> getTrafficOverview() {
        ensureTodayLoaded();
        flushToDatabase();

        long now = System.currentTimeMillis();
        long currentEpochMin = now / 60_000L;
        long fifteenMinAgo = now - 15 * 60_000L;

        // Prune inactive visitors (> 15 mins)
        activeVisitorsMap.entrySet().removeIf(e -> e.getValue() < fifteenMinAgo);

        // Build 30-minute timeline + RPM / last hour totals
        List<Map<String, Object>> minuteTimeline = new ArrayList<>();
        long requestsLastHour = 0;
        long visitsLastHour = 0;
        long requestsCurrentMin = 0;

        for (long m = currentEpochMin - 59; m <= currentEpochMin; m++) {
            long[] counts = minuteBuckets.getOrDefault(m, new long[]{0L, 0L});
            requestsLastHour += counts[0];
            visitsLastHour += counts[1];
            if (m == currentEpochMin || m == currentEpochMin - 1) {
                requestsCurrentMin = Math.max(requestsCurrentMin, counts[0]);
            }
            if (m >= currentEpochMin - 29) {
                Map<String, Object> point = new LinkedHashMap<>();
                point.put("time", MINUTE_FMT.format(Instant.ofEpochMilli(m * 60_000L)));
                point.put("requests", counts[0]);
                point.put("visits", counts[1]);
                minuteTimeline.add(point);
            }
        }

        // Latency percentiles from recent 500 requests
        List<Long> latList = new ArrayList<>(recentLatencies);
        Collections.sort(latList);
        double avgLatencyMs = latList.isEmpty() ? 0 : latList.stream().mapToLong(Long::longValue).average().orElse(0);
        long p95LatencyMs = latList.isEmpty() ? 0 : latList.get(Math.min(latList.size() - 1, (int) Math.floor(latList.size() * 0.95)));
        long maxLatencyMs = latList.isEmpty() ? 0 : latList.get(latList.size() - 1);

        // Today summary
        long todayAvgLatency = todayEntity.getTotalRequests() > 0
                ? Math.round((double) todayEntity.getTotalLatencyMs() / todayEntity.getTotalRequests())
                : 0;

        Map<String, Object> todayMap = new LinkedHashMap<>();
        todayMap.put("date", todayEntity.getDate());
        todayMap.put("pageVisits", todayEntity.getPageVisits());
        todayMap.put("totalRequests", todayEntity.getTotalRequests());
        todayMap.put("uniqueVisitors", todayEntity.getUniqueVisitors());
        todayMap.put("success2xx", todayEntity.getSuccess2xx());
        todayMap.put("error4xx", todayEntity.getError4xx());
        todayMap.put("error5xx", todayEntity.getError5xx());
        todayMap.put("avgLatencyMs", todayAvgLatency);

        // All-time totals from MySQL
        List<TrafficDailyEntity> allDaily = dailyRepository.findAll();
        long allVisits = 0, allRequests = 0, all2xx = 0, all4xx = 0, all5xx = 0;
        for (TrafficDailyEntity d : allDaily) {
            allVisits += d.getPageVisits();
            allRequests += d.getTotalRequests();
            all2xx += d.getSuccess2xx();
            all4xx += d.getError4xx();
            all5xx += d.getError5xx();
        }
        double successRatePercent = allRequests > 0 ? (all2xx * 100.0) / allRequests : 100.0;

        Map<String, Object> allTimeMap = new LinkedHashMap<>();
        allTimeMap.put("pageVisits", allVisits);
        allTimeMap.put("totalRequests", allRequests);
        allTimeMap.put("success2xx", all2xx);
        allTimeMap.put("error4xx", all4xx);
        allTimeMap.put("error5xx", all5xx);
        allTimeMap.put("successRatePercent", Math.round(successRatePercent * 10.0) / 10.0);

        // 14-day history (chronological order)
        List<TrafficDailyEntity> top14 = dailyRepository.findTop14ByOrderByDateDesc();
        Collections.reverse(top14);
        List<Map<String, Object>> dailyHistory = top14.stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.getDate());
            m.put("pageVisits", d.getPageVisits());
            m.put("totalRequests", d.getTotalRequests());
            m.put("uniqueVisitors", d.getUniqueVisitors());
            return m;
        }).collect(Collectors.toList());

        // Share & public upload stats
        List<SharedLinkEntity> links = sharedLinkRepository.findAll();
        long totalShareDownloads = 0;
        long totalShareUploads = 0;
        for (SharedLinkEntity l : links) {
            totalShareDownloads += l.getDownloadCount();
            totalShareUploads += l.getUploadCount();
        }
        Map<String, Object> shareStats = new LinkedHashMap<>();
        shareStats.put("activeLinks", links.size());
        shareStats.put("totalShareDownloads", totalShareDownloads);
        shareStats.put("totalShareUploads", totalShareUploads);

        // Top Endpoints
        List<Map<String, Object>> topEndpoints = endpointCounters.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue().count.get(), a.getValue().count.get()))
                .limit(8)
                .map(e -> {
                    long count = e.getValue().count.get();
                    long avgMs = count > 0 ? Math.round((double) e.getValue().totalLatencyMs.get() / count) : 0;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("endpoint", e.getKey());
                    m.put("count", count);
                    m.put("avgLatencyMs", avgMs);
                    return m;
                }).collect(Collectors.toList());

        // Top Pages
        List<Map<String, Object>> topPages = pageCounters.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue().get(), a.getValue().get()))
                .limit(6)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("path", e.getKey());
                    m.put("visits", e.getValue().get());
                    return m;
                }).collect(Collectors.toList());

        Map<String, Object> realtimeMap = new LinkedHashMap<>();
        realtimeMap.put("requestsPerMinute", requestsCurrentMin);
        realtimeMap.put("requestsLastHour", requestsLastHour);
        realtimeMap.put("visitsLastHour", visitsLastHour);
        realtimeMap.put("activeVisitorsLast15m", activeVisitorsMap.size());
        realtimeMap.put("avgLatencyMs", Math.round(avgLatencyMs));
        realtimeMap.put("p95LatencyMs", p95LatencyMs);
        realtimeMap.put("maxLatencyMs", maxLatencyMs);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("today", todayMap);
        result.put("allTime", allTimeMap);
        result.put("realtime", realtimeMap);
        result.put("shareStats", shareStats);
        result.put("minuteTimeline", minuteTimeline);
        result.put("dailyHistory", dailyHistory);
        result.put("topEndpoints", topEndpoints);
        result.put("topPages", topPages);
        result.put("recentRequests", new ArrayList<>(recentRequests));
        return result;
    }

    private void pruneOldMinuteBuckets(long currentEpochMin) {
        long cutoff = currentEpochMin - 65;
        minuteBuckets.keySet().removeIf(k -> k < cutoff);
    }

    /**
     * Tu dong xoa du lieu metrics trong MySQL qua 90 ngay va gioi han kich thuoc bo dem RAM
     */
    @Scheduled(cron = "0 15 3 * * *", zone = "Asia/Ho_Chi_Minh")
    public void cleanupOldMetrics() {
        try {
            String cutoffDate = LocalDate.now(ZONE).minusDays(RETENTION_DAYS).toString();
            int deleted = dailyRepository.deleteOlderThan(cutoffDate);
            if (deleted > 0) {
                log.info("Da tu dong xoa {} ban ghi traffic_daily_stats cu hon {} ngay (truoc {}).", deleted, RETENTION_DAYS, cutoffDate);
            }
        } catch (Exception e) {
            log.warn("Loi khi xoa du lieu metrics cu: {}", e.getMessage());
        }

        // Giu so luong endpoint & page counters trong RAM o muc an toan
        if (endpointCounters.size() > MAX_COUNTER_ENTRIES) {
            List<String> keysToKeep = endpointCounters.entrySet().stream()
                    .sorted((a, b) -> Long.compare(b.getValue().count.get(), a.getValue().count.get()))
                    .limit(MAX_COUNTER_ENTRIES / 2)
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toList());
            endpointCounters.keySet().retainAll(keysToKeep);
        }

        if (pageCounters.size() > MAX_COUNTER_ENTRIES) {
            List<String> keysToKeep = pageCounters.entrySet().stream()
                    .sorted((a, b) -> Long.compare(b.getValue().get(), a.getValue().get()))
                    .limit(MAX_COUNTER_ENTRIES / 2)
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toList());
            pageCounters.keySet().retainAll(keysToKeep);
        }
    }

    private String normalizeEndpointPath(String path) {
        if (path == null) return "/";
        // Group dynamic container/share/expense IDs for cleaner aggregation
        if (path.startsWith("/api/containers/") && path.length() > 16) {
            String[] parts = path.split("/");
            if (parts.length >= 4) {
                return "/api/containers/{id}" + (parts.length >= 5 ? "/" + parts[4] : "");
            }
        }
        return path;
    }

    private String maskOrCleanIp(String ip) {
        if (ip == null || ip.isEmpty()) return "unknown";
        int comma = ip.indexOf(',');
        return (comma > 0 ? ip.substring(0, comma) : ip).trim();
    }
}
