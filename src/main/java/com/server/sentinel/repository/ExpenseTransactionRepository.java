package com.server.sentinel.repository;

import com.server.sentinel.entity.ExpenseTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExpenseTransactionRepository extends JpaRepository<ExpenseTransactionEntity, String> {

    List<ExpenseTransactionEntity> findByDateStartingWithOrderByDateDesc(String month);

    Optional<ExpenseTransactionEntity> findByEmailMessageId(String emailMessageId);

    @Query("SELECT t FROM ExpenseTransactionEntity t WHERE " +
           "(:month IS NULL OR t.date LIKE CONCAT(:month, '%')) AND " +
           "(:categoryId IS NULL OR t.categoryId = :categoryId) AND " +
           "(:search IS NULL OR LOWER(t.description) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(t.categoryName) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(t.accountNumber) LIKE LOWER(CONCAT('%', :search, '%'))) " +
           "ORDER BY t.date DESC")
    List<ExpenseTransactionEntity> findFiltered(
            @Param("month") String month,
            @Param("categoryId") String categoryId,
            @Param("search") String search);
}
