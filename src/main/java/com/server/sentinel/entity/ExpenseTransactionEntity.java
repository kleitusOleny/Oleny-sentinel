package com.server.sentinel.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "expense_transactions", indexes = {
        @Index(name = "idx_tx_date", columnList = "date"),
        @Index(name = "idx_tx_category", columnList = "category_id"),
        @Index(name = "idx_tx_email_msg_id", columnList = "email_message_id")
})
public class ExpenseTransactionEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "amount", nullable = false)
    private double amount;

    @Column(name = "type", length = 16, nullable = false)
    private String type; // "EXPENSE" hoac "INCOME"

    @Column(name = "category_id", length = 64)
    private String categoryId;

    @Column(name = "category_name", length = 128)
    private String categoryName;

    @Column(name = "date", length = 32, nullable = false)
    private String date; // "yyyy-MM-dd HH:mm:ss"

    @Column(name = "description", length = 512, nullable = false)
    private String description;

    @Column(name = "source", length = 32)
    private String source; // "MANUAL", "MBBANK_EMAIL"

    @Column(name = "account_number", length = 64)
    private String accountNumber;

    @Column(name = "email_message_id", length = 256)
    private String emailMessageId;

    @Column(name = "created_at")
    private long createdAt;

    public ExpenseTransactionEntity() {}

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public double getAmount() {
        return amount;
    }

    public void setAmount(double amount) {
        this.amount = amount;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(String categoryId) {
        this.categoryId = categoryId;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public void setCategoryName(String categoryName) {
        this.categoryName = categoryName;
    }

    public String getDate() {
        return date;
    }

    public void setDate(String date) {
        this.date = date;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public void setAccountNumber(String accountNumber) {
        this.accountNumber = accountNumber;
    }

    public String getEmailMessageId() {
        return emailMessageId;
    }

    public void setEmailMessageId(String emailMessageId) {
        this.emailMessageId = emailMessageId;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
