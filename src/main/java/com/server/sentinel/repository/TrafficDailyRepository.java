package com.server.sentinel.repository;

import com.server.sentinel.entity.TrafficDailyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TrafficDailyRepository extends JpaRepository<TrafficDailyEntity, String> {
    List<TrafficDailyEntity> findTop14ByOrderByDateDesc();
}
