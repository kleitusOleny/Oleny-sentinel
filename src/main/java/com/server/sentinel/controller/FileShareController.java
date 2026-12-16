package com.server.sentinel.controller;

import com.server.sentinel.entity.SharedLinkEntity;
import com.server.sentinel.model.FileItemDto;
import com.server.sentinel.service.FileShareService;
import com.server.sentinel.service.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.*;

@RestController
@RequestMapping("/api/share")
@CrossOrigin(origins = "*")
public class FileShareController {

    private final FileShareService fileShareService;
    private final FileStorageService fileStorageService;

    public FileShareController(FileShareService fileShareService, FileStorageService fileStorageService) {
        this.fileShareService = fileShareService;
        this.fileStorageService = fileStorageService;
    }

    /**
     * Lấy danh sách tất cả các đường dẫn đã chia sẻ (hoặc lọc theo path)
     * GET /api/share/links?path=...
     */
    @GetMapping("/links")
    public ResponseEntity<?> listLinks(@RequestParam(value = "path", required = false) String path) {
        List<SharedLinkEntity> links = (path != null)
                ? fileShareService.getLinksForPath(path)
                : fileShareService.getAllLinks();
        return ResponseEntity.ok(Map.of(
                "status", "success",
                "links", links
        ));
    }

    /**
     * Lấy hoặc khởi tạo link thư mục upload công khai mặc định (Public-Uploads)
     * GET /api/share/public-upload/config
     */
    @GetMapping("/public-upload/config")
    public ResponseEntity<?> getPublicUploadLink() {
        try {
            SharedLinkEntity link = fileShareService.getOrCreatePublicUploadLink();
            return ResponseEntity.ok(Map.of(
                    "status", "success",
                    "link", link
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * Tạo đường dẫn chia sẻ mới cho tệp tin hoặc thư mục
     * POST /api/share/links
     */
    @PostMapping("/links")
    public ResponseEntity<?> createLink(@RequestBody Map<String, Object> payload) {
        String path = payload.get("path") != null ? String.valueOf(payload.get("path")) : "";
        boolean allowUpload = Boolean.TRUE.equals(payload.get("allowUpload"));
        String title = payload.get("title") != null ? String.valueOf(payload.get("title")) : null;
        Long expiresInHours = null;
        if (payload.get("expiresInHours") instanceof Number n) {
            expiresInHours = n.longValue();
        }

        try {
            SharedLinkEntity created = fileShareService.createShareLink(path, allowUpload, title, expiresInHours);
            return ResponseEntity.ok(Map.of(
                    "status", "success",
                    "message", "Đã tạo đường dẫn chia sẻ thành công.",
                    "link", created
            ));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (NoSuchFileException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * Thu hồi / xóa đường dẫn chia sẻ
     * DELETE /api/share/links/{token}
     */
    @DeleteMapping("/links/{token}")
    public ResponseEntity<?> deleteLink(@PathVariable String token) {
        boolean deleted = fileShareService.deleteLink(token);
        if (!deleted) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", "Không tìm thấy đường dẫn chia sẻ cần xóa."));
        }
        return ResponseEntity.ok(Map.of("status", "success", "message", "Đã thu hồi đường dẫn chia sẻ."));
    }

    /**
     * Endpoint công khai: lấy thông tin file hoặc danh sách file trong thư mục chia sẻ
     * GET /api/share/{token}
     */
    @GetMapping("/{token}")
    public ResponseEntity<?> getPublicShare(@PathVariable String token) {
        try {
            return ResponseEntity.ok(fileShareService.getPublicShareInfo(token));
        } catch (NoSuchElementException | NoSuchFileException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(410).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * Endpoint công khai: tải xuống hoặc xem inline file được chia sẻ
     * GET /api/share/{token}/download?file=...&inline=false
     */
    @GetMapping("/{token}/download")
    public ResponseEntity<?> downloadPublicSharedFile(
            @PathVariable String token,
            @RequestParam(value = "file", required = false) String childFileName,
            @RequestParam(value = "inline", defaultValue = "false") boolean inline) {
        try {
            Resource resource = fileShareService.loadSharedFile(token, childFileName);
            String filename = resource.getFilename() != null ? resource.getFilename() : "file";
            String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8).replaceAll("\\+", "%20");
            String mimeType = fileStorageService.guessMimeType(filename);
            String dispositionType = inline ? "inline" : "attachment";

            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(mimeType))
                    .header(HttpHeaders.CONTENT_DISPOSITION, dispositionType + "; filename*=UTF-8''" + encodedFilename);
            try {
                long len = resource.contentLength();
                if (len >= 0) {
                    builder.contentLength(len);
                }
            } catch (Exception ignored) {}
            return builder.body(resource);
        } catch (NoSuchElementException | NoSuchFileException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(410).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * Endpoint công khai: xem trước nội dung file text
     * GET /api/share/{token}/preview?file=...
     */
    @GetMapping("/{token}/preview")
    public ResponseEntity<?> previewPublicSharedFile(
            @PathVariable String token,
            @RequestParam(value = "file", required = false) String childFileName) {
        try {
            String content = fileShareService.previewSharedTextFile(token, childFileName);
            return ResponseEntity.ok(Map.of(
                    "status", "success",
                    "content", content
            ));
        } catch (NoSuchElementException | NoSuchFileException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(410).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * Endpoint công khai: cho phép mọi người tải tệp lên thư mục được chia sẻ quyền upload
     * POST /api/share/{token}/upload
     */
    @PostMapping(value = "/{token}/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadToSharedFolder(
            @PathVariable String token,
            @RequestParam(value = "file", required = false) MultipartFile[] files,
            @RequestParam(value = "files", required = false) MultipartFile[] filesAlt,
            MultipartHttpServletRequest request) {
        try {
            List<MultipartFile> allFiles = new ArrayList<>();
            if (files != null) {
                for (MultipartFile f : files) {
                    if (f != null && !f.isEmpty()) allFiles.add(f);
                }
            }
            if (filesAlt != null) {
                for (MultipartFile f : filesAlt) {
                    if (f != null && !f.isEmpty()) {
                        boolean duplicate = allFiles.stream().anyMatch(existing ->
                                Objects.equals(existing.getOriginalFilename(), f.getOriginalFilename()) && existing.getSize() == f.getSize());
                        if (!duplicate) allFiles.add(f);
                    }
                }
            }
            if (allFiles.isEmpty() && request != null) {
                for (List<MultipartFile> partList : request.getMultiFileMap().values()) {
                    for (MultipartFile f : partList) {
                        if (f != null && !f.isEmpty()) allFiles.add(f);
                    }
                }
            }

            List<FileItemDto> uploaded = fileShareService.uploadToSharedFolder(token, allFiles);
            return ResponseEntity.ok(Map.of(
                    "status", "success",
                    "message", "Đã tải lên thành công " + uploaded.size() + " tệp tin.",
                    "items", uploaded
            ));
        } catch (NoSuchElementException | NoSuchFileException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(410).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }
}
