package com.server.sentinel.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ExpenseSettingsDto {
    private String emailAccount;
    private String emailPassword;
    private String imapHost;
    private int imapPort;
    private Boolean imapSsl = true;
    private String senderFilter;
    private String subjectFilter;
    private Boolean autoSyncEnabled = false;
    private int syncIntervalMinutes;
    private String lastSyncTime;
    private String lastSyncStatus; // "SUCCESS", "ERROR", "NONE"
    private String lastSyncError;
    private int totalSyncedCount;

    public ExpenseSettingsDto() {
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

    public Boolean isImapSsl() {
        return imapSsl != null ? imapSsl : true;
    }

    public void setImapSsl(Boolean imapSsl) {
        this.imapSsl = (imapSsl != null) ? imapSsl : true;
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

    public Boolean isAutoSyncEnabled() {
        return autoSyncEnabled != null ? autoSyncEnabled : false;
    }

    public void setAutoSyncEnabled(Boolean autoSyncEnabled) {
        this.autoSyncEnabled = (autoSyncEnabled != null) ? autoSyncEnabled : false;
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
