package com.server.sentinel.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "expense_settings")
public class ExpenseSettingsEntity {

    @Id
    @Column(name = "id")
    private Long id = 1L; // Singleton settings record

    @Column(name = "email_account", length = 256)
    private String emailAccount;

    @Column(name = "email_password", length = 256)
    private String emailPassword;

    @Column(name = "imap_host", length = 128)
    private String imapHost;

    @Column(name = "imap_port")
    private int imapPort;

    @Column(name = "imap_ssl")
    private boolean imapSsl;

    @Column(name = "sender_filter", length = 128)
    private String senderFilter;

    @Column(name = "subject_filter", length = 256)
    private String subjectFilter;

    @Column(name = "auto_sync_enabled")
    private boolean autoSyncEnabled;

    @Column(name = "sync_interval_minutes")
    private int syncIntervalMinutes;

    @Column(name = "last_sync_time", length = 32)
    private String lastSyncTime;

    @Column(name = "last_sync_status", length = 32)
    private String lastSyncStatus;

    @Column(name = "last_sync_error", length = 512)
    private String lastSyncError;

    @Column(name = "total_synced_count")
    private int totalSyncedCount;

    public ExpenseSettingsEntity() {
        this.id = 1L;
        this.imapHost = "imap.gmail.com";
        this.imapPort = 993;
        this.imapSsl = true;
        this.senderFilter = "mbbank.com.vn";
        this.subjectFilter = "";
        this.autoSyncEnabled = false;
        this.syncIntervalMinutes = 15;
        this.lastSyncStatus = "NONE";
        this.totalSyncedCount = 0;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getEmailAccount() {
        return emailAccount;
    }

    public void setEmailAccount(String emailAccount) {
        this.emailAccount = emailAccount;
    }

    public String getEmailPassword() {
        return emailPassword;
    }

    public void setEmailPassword(String emailPassword) {
        this.emailPassword = emailPassword;
    }

    public String getImapHost() {
        return imapHost;
    }

    public void setImapHost(String imapHost) {
        this.imapHost = imapHost;
    }

    public int getImapPort() {
        return imapPort;
    }

    public void setImapPort(int imapPort) {
        this.imapPort = imapPort;
    }

    public boolean isImapSsl() {
        return imapSsl;
    }

    public void setImapSsl(boolean imapSsl) {
        this.imapSsl = imapSsl;
    }

    public String getSenderFilter() {
        return senderFilter;
    }

    public void setSenderFilter(String senderFilter) {
        this.senderFilter = senderFilter;
    }

    public String getSubjectFilter() {
        return subjectFilter;
    }

    public void setSubjectFilter(String subjectFilter) {
        this.subjectFilter = subjectFilter;
    }

    public boolean isAutoSyncEnabled() {
        return autoSyncEnabled;
    }

    public void setAutoSyncEnabled(boolean autoSyncEnabled) {
        this.autoSyncEnabled = autoSyncEnabled;
    }

    public int getSyncIntervalMinutes() {
        return syncIntervalMinutes;
    }

    public void setSyncIntervalMinutes(int syncIntervalMinutes) {
        this.syncIntervalMinutes = syncIntervalMinutes;
    }

    public String getLastSyncTime() {
        return lastSyncTime;
    }

    public void setLastSyncTime(String lastSyncTime) {
        this.lastSyncTime = lastSyncTime;
    }

    public String getLastSyncStatus() {
        return lastSyncStatus;
    }

    public void setLastSyncStatus(String lastSyncStatus) {
        this.lastSyncStatus = lastSyncStatus;
    }

    public String getLastSyncError() {
        return lastSyncError;
    }

    public void setLastSyncError(String lastSyncError) {
        this.lastSyncError = lastSyncError;
    }

    public int getTotalSyncedCount() {
        return totalSyncedCount;
    }

    public void setTotalSyncedCount(int totalSyncedCount) {
        this.totalSyncedCount = totalSyncedCount;
    }
}
