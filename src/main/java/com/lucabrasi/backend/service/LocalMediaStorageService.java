package com.lucabrasi.backend.service;

import com.lucabrasi.backend.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class LocalMediaStorageService implements MediaStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalMediaStorageService.class);

    private static final Map<String, String> ALLOWED_IMAGE_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/jpg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/avif", ".avif"
    );

    private static final Map<String, String> ALLOWED_VIDEO_TYPES = Map.of(
            "video/mp4", ".mp4",
            "video/webm", ".webm"
    );

    private static final Set<String> ALLOWED_FOLDERS = Set.of("products", "seed", "brand");

    private final Path rootDir;
    private final AppProperties.Media mediaProps;

    public LocalMediaStorageService(AppProperties properties) {
        this.mediaProps = properties.getMedia();
        this.rootDir = Path.of(mediaProps.getStorageDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootDir.resolve("products"));
        } catch (IOException e) {
            throw new IllegalStateException("Unable to create media storage directory: " + this.rootDir, e);
        }
    }

    @Override
    public StoredMedia store(MultipartFile file, String folder) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty.");
        }
        String cleanFolder = sanitizeFolder(folder);
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "";

        String ext;
        String mediaType;
        if (ALLOWED_IMAGE_TYPES.containsKey(contentType)) {
            if (file.getSize() > mediaProps.getMaxImageBytes()) {
                throw new IllegalArgumentException("Image exceeds maximum allowed size of 10 MB.");
            }
            ext = ALLOWED_IMAGE_TYPES.get(contentType);
            mediaType = "IMAGE";
        } else if (ALLOWED_VIDEO_TYPES.containsKey(contentType)) {
            if (file.getSize() > mediaProps.getMaxVideoBytes()) {
                throw new IllegalArgumentException("Video exceeds maximum allowed size of 50 MB.");
            }
            ext = ALLOWED_VIDEO_TYPES.get(contentType);
            mediaType = "VIDEO";
        } else {
            throw new IllegalArgumentException("Unsupported media type: " + contentType + ". Allowed: JPEG, PNG, WebP, AVIF, MP4, WebM.");
        }

        String filename = UUID.randomUUID().toString().replace("-", "") + ext;
        Path folderPath = rootDir.resolve(cleanFolder).normalize();
        Path destination = folderPath.resolve(filename).normalize();
        if (!destination.startsWith(rootDir)) {
            throw new IllegalArgumentException("Invalid storage path.");
        }

        try {
            Files.createDirectories(folderPath);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to persist uploaded file on VM storage.", e);
        }

        String relativeUrl = "/media/" + cleanFolder + "/" + filename;
        log.info("Stored {} ({} bytes) at {}", mediaType, file.getSize(), destination);
        return new StoredMedia(relativeUrl, mediaType, contentType, file.getSize());
    }

    @Override
    public Resource loadAsResource(String folder, String filename) {
        String cleanFolder = sanitizeFolder(folder);
        String cleanFile = sanitizeFilename(filename);

        if ("seed".equals(cleanFolder)) {
            ClassPathResource seedResource = new ClassPathResource("static/seed-media/" + cleanFile);
            if (seedResource.exists() && seedResource.isReadable()) {
                return seedResource;
            }
        }

        Path path = rootDir.resolve(cleanFolder).resolve(cleanFile).normalize();
        if (!path.startsWith(rootDir) || !Files.exists(path) || !Files.isRegularFile(path)) {
            return null;
        }
        try {
            Resource resource = new UrlResource(path.toUri());
            return resource.isReadable() ? resource : null;
        } catch (MalformedURLException e) {
            return null;
        }
    }

    @Override
    public void delete(String relativeMediaUrl) {
        if (relativeMediaUrl == null || !relativeMediaUrl.startsWith("/media/")) return;
        String tail = relativeMediaUrl.substring("/media/".length());
        int slash = tail.indexOf('/');
        if (slash <= 0) return;
        String folder = tail.substring(0, slash);
        String filename = tail.substring(slash + 1);
        if ("seed".equals(folder)) return;
        try {
            Path target = rootDir.resolve(sanitizeFolder(folder)).resolve(sanitizeFilename(filename)).normalize();
            if (target.startsWith(rootDir)) {
                Files.deleteIfExists(target);
            }
        } catch (Exception ex) {
            log.warn("Could not delete media file {}: {}", relativeMediaUrl, ex.getMessage());
        }
    }

    private String sanitizeFolder(String folder) {
        String clean = folder == null ? "products" : folder.trim().toLowerCase();
        if (!ALLOWED_FOLDERS.contains(clean)) {
            throw new IllegalArgumentException("Unsupported media folder: " + clean);
        }
        return clean;
    }

    private String sanitizeFilename(String filename) {
        if (filename == null || filename.isBlank() || filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            throw new IllegalArgumentException("Invalid filename.");
        }
        return filename.trim();
    }
}
