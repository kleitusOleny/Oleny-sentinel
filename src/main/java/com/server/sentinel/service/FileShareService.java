package com.server.sentinel.service;

import com.server.sentinel.entity.SharedLinkEntity;
import com.server.sentinel.model.FileItemDto;
import com.server.sentinel.repository.SharedLinkRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.*;

@Service
public class FileShareService {

    private static final Logger log = LoggerFactory.getLogger(FileShareService.class);

    public static final String PUBLIC_UPLOAD_FOLDER = "Public-Uploads";
    public static final String PUBLIC_UPLOAD_TOKEN = "public-upload";

    private static final String TOKEN_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SharedLinkRepository sharedLinkRepository;
    private final FileStorageService fileStorageService;

    public FileShareService(SharedLinkRepository sharedLinkRepository, FileStorageService fileStorageService) {
        this.sharedLinkRepository = sharedLinkRepository;
        this.fileStorageService = fileStorageService;
    }

    @PostConstruct
    public void initPublicUploadFolder() {
        try {
            ensurePublicUploadFolderAndLink();
        } catch (Exception e) {
            log.warn("Khong the khoi tao thu muc Public-Uploads khi khoi dong: {}", e.getMessage());
        }
    }

    @Transactional
    public SharedLinkEntity getOrCreatePublicUploadLink() throws IOException {
        return ensurePublicUploadFolderAndLink();
    }

    private SharedLinkEntity ensurePublicUploadFolderAndLink() throws IOException {
        Path publicDir = fileStorageService.resolveAndVerify(PUBLIC_UPLOAD_FOLDER);
        if (!Files.exists(publicDir)) {
            fileStorageService.createDirectory("", PUBLIC_UPLOAD_FOLDER);
            log.info("Da tao thu muc upload cong khai tai: {}", publicDir);
        }

        Optional<SharedLinkEntity> existing = sharedLinkRepository.findById(PUBLIC_UPLOAD_TOKEN);
        if (existing.isPresent()) {
            SharedLinkEntity link = existing.get();
            boolean changed = false;
            if (!link.isDirectory()) {
                link.setDirectory(true);
                changed = true;
            }
            if (!link.isAllowUpload()) {
                link.setAllowUpload(true);
                changed = true;
            }
            if (!PUBLIC_UPLOAD_FOLDER.equals(link.getTargetPath())) {
                link.setTargetPath(PUBLIC_UPLOAD_FOLDER);
                changed = true;
            }
            if (link.getExpiresAt() != null) {
                link.setExpiresAt(null);
                changed = true;
            }
            return changed ? sharedLinkRepository.save(link) : link;
        }

        SharedLinkEntity link = new SharedLinkEntity();
        link.setToken(PUBLIC_UPLOAD_TOKEN);
        link.setTargetPath(PUBLIC_UPLOAD_FOLDER);
        link.setDirectory(true);
        link.setAllowUpload(true);
        link.setTitle("Thư mục tải lên công khai");
        link.setExpiresAt(null);
        link.setDownloadCount(0);
        link.setUploadCount(0);
        link.setCreatedAt(System.currentTimeMillis());
        return sharedLinkRepository.save(link);
    }

    @Transactional
    public SharedLinkEntity createShareLink(String targetPath, boolean allowUpload, String title, Long expiresInHours) throws IOException {
        String cleanPath = normalizeRelativePath(targetPath);
        Path target = fileStorageService.resolveAndVerify(cleanPath);
        if (!Files.exists(target)) {
            throw new NoSuchFileException("Không tìm thấy tệp tin hoặc thư mục cần chia sẻ: " + cleanPath);
        }

        boolean isDir = Files.isDirectory(target);
        if (!isDir) {
            allowUpload = false;
        }

        String token = generateUniqueToken();
        Long expiresAt = (expiresInHours != null && expiresInHours > 0)
                ? System.currentTimeMillis() + expiresInHours * 3600_000L
                : null;

        String effectiveTitle = (title != null && !title.trim().isEmpty())
                ? title.trim()
                : (cleanPath.isEmpty() ? "Thư mục gốc" : target.getFileName().toString());

        SharedLinkEntity entity = new SharedLinkEntity();
        entity.setToken(token);
        entity.setTargetPath(cleanPath);
        entity.setDirectory(isDir);
        entity.setAllowUpload(allowUpload);
        entity.setTitle(effectiveTitle);
        entity.setExpiresAt(expiresAt);
        entity.setDownloadCount(0);
        entity.setUploadCount(0);
        entity.setCreatedAt(System.currentTimeMillis());

        return sharedLinkRepository.save(entity);
    }

    public List<SharedLinkEntity> getAllLinks() {
        return sharedLinkRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<SharedLinkEntity> getLinksForPath(String path) {
        return sharedLinkRepository.findByTargetPathOrderByCreatedAtDesc(normalizeRelativePath(path));
    }

    @Transactional
    public boolean deleteLink(String token) {
        if (token == null || token.trim().isEmpty()) {
            return false;
        }
        String cleanToken = token.trim();
        if (sharedLinkRepository.existsById(cleanToken)) {
            sharedLinkRepository.deleteById(cleanToken);
            return true;
        }
        return false;
    }

    public SharedLinkEntity validateAndGetActiveLink(String token) throws IOException {
        if (token == null || token.trim().isEmpty()) {
            throw new NoSuchElementException("Đường dẫn chia sẻ không hợp lệ.");
        }

        SharedLinkEntity link = sharedLinkRepository.findById(token.trim())
                .orElseThrow(() -> new NoSuchElementException("Đường dẫn chia sẻ không tồn tại hoặc đã bị thu hồi."));

        if (link.getExpiresAt() != null && System.currentTimeMillis() > link.getExpiresAt()) {
            throw new IllegalStateException("Đường dẫn chia sẻ đã hết hạn.");
        }

        Path target = fileStorageService.resolveAndVerify(link.getTargetPath());
        if (!Files.exists(target)) {
            if (PUBLIC_UPLOAD_TOKEN.equals(link.getToken())) {
                fileStorageService.createDirectory("", PUBLIC_UPLOAD_FOLDER);
            } else {
                throw new NoSuchFileException("Tệp tin hoặc thư mục được chia sẻ không còn tồn tại.");
            }
        }

        return link;
    }

    public Map<String, Object> getPublicShareInfo(String token) throws IOException {
        SharedLinkEntity link = validateAndGetActiveLink(token);
        Path target = fileStorageService.resolveAndVerify(link.getTargetPath());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "success");
        response.put("token", link.getToken());
        response.put("title", link.getTitle());
        response.put("directory", link.isDirectory());
        response.put("allowUpload", link.isAllowUpload());
        response.put("expiresAt", link.getExpiresAt());
        response.put("downloadCount", link.getDownloadCount());
        response.put("uploadCount", link.getUploadCount());
        response.put("createdAt", link.getCreatedAt());

        if (!link.isDirectory()) {
            String filename = target.getFileName().toString();
            String ext = getExtension(filename);
            response.put("name", filename);
            response.put("size", Files.size(target));
            response.put("extension", ext);
            response.put("mimeType", fileStorageService.guessMimeType(filename));
            response.put("lastModified", Files.getLastModifiedTime(target).toMillis());
        } else {
            String folderName = link.getTargetPath().isEmpty() ? "Root" : target.getFileName().toString();
            response.put("name", folderName);
            List<FileItemDto> rawItems = fileStorageService.listFiles(link.getTargetPath());
            List<Map<String, Object>> publicItems = new ArrayList<>();
            for (FileItemDto item : rawItems) {
                if (item.isDirectory()) {
                    continue;
                }
                Map<String, Object> safeItem = new LinkedHashMap<>();
                safeItem.put("name", item.getName());
                safeItem.put("relativeName", item.getName());
                safeItem.put("size", item.getSize());
                safeItem.put("directory", false);
                safeItem.put("lastModified", item.getLastModified());
                safeItem.put("extension", item.getExtension());
                safeItem.put("mimeType", item.getMimeType());
                publicItems.add(safeItem);
            }
            response.put("items", publicItems);
        }

        return response;
    }

    @Transactional
    public Resource loadSharedFile(String token, String childFileName) throws IOException {
        SharedLinkEntity link = validateAndGetActiveLink(token);
        Path targetFile;

        if (!link.isDirectory()) {
            targetFile = fileStorageService.resolveAndVerify(link.getTargetPath());
        } else {
            targetFile = resolveChildFileInSharedDir(link, childFileName);
        }

        if (!Files.exists(targetFile) || Files.isDirectory(targetFile)) {
            throw new NoSuchFileException("Không tìm thấy tệp tin được chia sẻ.");
        }

        Resource resource = new UrlResource(targetFile.toUri());
        if (!resource.exists() || !resource.isReadable()) {
            throw new IOException("Không thể đọc tệp tin được chia sẻ.");
        }

        link.setDownloadCount(link.getDownloadCount() + 1);
        sharedLinkRepository.save(link);
        return resource;
    }

    public String previewSharedTextFile(String token, String childFileName) throws IOException {
        SharedLinkEntity link = validateAndGetActiveLink(token);
        Path targetFile = !link.isDirectory()
                ? fileStorageService.resolveAndVerify(link.getTargetPath())
                : resolveChildFileInSharedDir(link, childFileName);

        if (!Files.exists(targetFile) || Files.isDirectory(targetFile)) {
            throw new NoSuchFileException("Không tìm thấy tệp tin.");
        }
        long size = Files.size(targetFile);
        if (size > 2 * 1024 * 1024) {
            throw new IllegalArgumentException("Tệp tin quá lớn để xem trước trực tiếp (tối đa 2MB). Vui lòng tải xuống.");
        }
        return Files.readString(targetFile);
    }

    @Transactional
    public List<FileItemDto> uploadToSharedFolder(String token, List<MultipartFile> files) throws IOException {
        SharedLinkEntity link = validateAndGetActiveLink(token);
        if (!link.isDirectory() || !link.isAllowUpload()) {
            throw new SecurityException("Đường dẫn này không cho phép tải tệp lên.");
        }

        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("Không có tệp tin nào được chọn để tải lên.");
        }

        List<FileItemDto> uploaded = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file != null && !file.isEmpty()) {
                FileItemDto stored = fileStorageService.storeFile(link.getTargetPath(), file);
                uploaded.add(stored);
            }
        }

        if (uploaded.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy tệp tin hợp lệ để tải lên.");
        }

        link.setUploadCount(link.getUploadCount() + uploaded.size());
        sharedLinkRepository.save(link);
        return uploaded;
    }

    private Path resolveChildFileInSharedDir(SharedLinkEntity link, String childFileName) {
        if (childFileName == null || childFileName.trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chỉ định tên tệp tin cần tải.");
        }
        String cleanChild = childFileName.trim();
        if (cleanChild.contains("..") || cleanChild.contains("/") || cleanChild.contains("\\")) {
            throw new SecurityException("Tên tệp tin không hợp lệ.");
        }
        Path sharedRoot = fileStorageService.resolveAndVerify(link.getTargetPath());
        Path childPath = sharedRoot.resolve(cleanChild).normalize();
        if (!childPath.startsWith(sharedRoot) || childPath.equals(sharedRoot)) {
            throw new SecurityException("Truy cập vượt phạm vi thư mục chia sẻ.");
        }
        return childPath;
    }

    private String generateUniqueToken() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder sb = new StringBuilder(10);
            for (int i = 0; i < 10; i++) {
                sb.append(TOKEN_CHARS.charAt(RANDOM.nextInt(TOKEN_CHARS.length())));
            }
            String candidate = sb.toString();
            if (!sharedLinkRepository.existsById(candidate)) {
                return candidate;
            }
        }
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String normalizeRelativePath(String path) {
        if (path == null) return "";
        String normalized = path.trim().replace("\\", "/");
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private String getExtension(String filename) {
        int idx = filename.lastIndexOf('.');
        return (idx > 0 && idx < filename.length() - 1) ? filename.substring(idx + 1).toLowerCase() : "";
    }
}
