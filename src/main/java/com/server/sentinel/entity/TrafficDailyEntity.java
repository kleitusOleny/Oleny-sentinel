package com.server.sentinel.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "traffic_daily_stats")
public class TrafficDailyEntity {

    @Id
    @Column(name = "date", length = 16, nullable = false)
    private String date; // YYYY-MM-DD

    @Column(name = "page_visits", nullable = false)
    private long pageVisits = 0;

    @Column(name = "total_requests", nullable = false)
    private long totalRequests = 0;

    @Column(name = "unique_visitors", nullable = false)
    private long uniqueVisitors = 0;

    @Column(name = "success_2xx", nullable = false)
    private long success2xx = 0;

    @Column(name = "error_4xx", nullable = false)
    private long error4xx = 0;

    @Column(name = "error_5xx", nullable = false)
    private long error5xx = 0;

    @Column(name = "total_latency_ms", nullable = false)
    private long totalLatencyMs = 0;

    public TrafficDailyEntity() {}

    public TrafficDailyEntity(String date) {
        this.date = date;
    }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }

    public long getPageVisits() { return pageVisits; }
    public void setPageVisits(long pageVisits) { this.pageVisits = pageVisits; }

    public long getTotalRequests() { return totalRequests; }
    public void setTotalRequests(long totalRequests) { this.totalRequests = totalRequests; }

    public long getUniqueVisitors() { return uniqueVisitors; }
    public void setUniqueVisitors(long uniqueVisitors) { this.uniqueVisitors = uniqueVisitors; }

    public long getSuccess2xx() { return success2xx; }
    public void setSuccess2xx(long success2xx) { this.success2xx = success2xx; }

    public long getError4xx() { return error4xx; }
    public void setError4xx(long error4xx) { this.error4xx = error4xx; }

    public long getError5xx() { return error5xx; }
    public void setError5xx(long error5xx) { this.error5xx = error5xx; }

    public long getTotalLatencyMs() { return totalLatencyMs; }
    public void setTotalLatencyMs(long totalLatencyMs) { this.totalLatencyMs = totalLatencyMs; }
}
