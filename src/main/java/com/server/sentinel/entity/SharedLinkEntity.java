package com.server.sentinel.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "shared_links", indexes = {
        @Index(name = "idx_shared_target_path", columnList = "target_path")
})
public class SharedLinkEntity {

    @Id
    @Column(name = "token", length = 64, nullable = false)
    private String token;

    @Column(name = "target_path", length = 1024, nullable = false)
    private String targetPath;

    @Column(name = "is_directory", nullable = false)
    private boolean directory;

    @Column(name = "allow_upload", nullable = false)
    private boolean allowUpload;

    @Column(name = "title", length = 256)
    private String title;

    @Column(name = "expires_at")
    private Long expiresAt;

    @Column(name = "download_count", nullable = false)
    private int downloadCount = 0;

    @Column(name = "upload_count", nullable = false)
    private int uploadCount = 0;

    @Column(name = "created_at", nullable = false)
    private long createdAt;

    public SharedLinkEntity() {}

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getTargetPath() {
        return targetPath;
    }

    public void setTargetPath(String targetPath) {
        this.targetPath = targetPath;
    }

    public boolean isDirectory() {
        return directory;
    }

    public void setDirectory(boolean directory) {
        this.directory = directory;
    }

    public boolean isAllowUpload() {
        return allowUpload;
    }

    public void setAllowUpload(boolean allowUpload) {
        this.allowUpload = allowUpload;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Long getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Long expiresAt) {
        this.expiresAt = expiresAt;
    }

    public int getDownloadCount() {
        return downloadCount;
    }

    public void setDownloadCount(int downloadCount) {
        this.downloadCount = downloadCount;
    }

    public int getUploadCount() {
        return uploadCount;
    }

    public void setUploadCount(int uploadCount) {
        this.uploadCount = uploadCount;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
