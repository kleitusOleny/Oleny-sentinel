package com.server.sentinel.repository;

import com.server.sentinel.entity.SharedLinkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SharedLinkRepository extends JpaRepository<SharedLinkEntity, String> {
    List<SharedLinkEntity> findAllByOrderByCreatedAtDesc();
    List<SharedLinkEntity> findByTargetPathOrderByCreatedAtDesc(String targetPath);
}
