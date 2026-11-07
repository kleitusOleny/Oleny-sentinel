package com.server.sentinel.repository;

import com.server.sentinel.entity.ExpenseSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ExpenseSettingsRepository extends JpaRepository<ExpenseSettingsEntity, Long> {
}
