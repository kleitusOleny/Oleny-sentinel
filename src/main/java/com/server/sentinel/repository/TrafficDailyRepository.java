package com.server.sentinel.repository;

import com.server.sentinel.entity.TrafficDailyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface TrafficDailyRepository extends JpaRepository<TrafficDailyEntity, String> {
    List<TrafficDailyEntity> findTop14ByOrderByDateDesc();

    @Modifying
    @Transactional
    @Query("DELETE FROM TrafficDailyEntity t WHERE t.date < :cutoffDate")
    int deleteOlderThan(@Param("cutoffDate") String cutoffDate);
}
