package com.lucabrasi.backend.service;

import com.lucabrasi.backend.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
@ConditionalOnProperty(name = "app.media.provider", havingValue = "local", matchIfMissing = true)
public class LocalMediaStorageService implements MediaStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalMediaStorageService.class);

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
        MediaValidationUtil.ValidatedUpload valid = MediaValidationUtil.validate(file, folder, mediaProps);

        String filename = UUID.randomUUID().toString().replace("-", "") + valid.extension();
        Path folderPath = rootDir.resolve(valid.folder()).normalize();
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
            throw new IllegalStateException("Failed to persist uploaded file on local storage.", e);
        }

        String blobName = valid.folder() + "/" + filename;
        String relativeUrl = "/media/" + blobName;
        log.info("Stored {} ({} bytes) locally at {}", valid.mediaType(), valid.sizeBytes(), destination);
        return new StoredMedia(relativeUrl, blobName, valid.mediaType(), valid.contentType(), valid.sizeBytes());
    }

    @Override
    public Resource loadAsResource(String folder, String filename) {
        String cleanFolder = MediaValidationUtil.sanitizeFolder(folder);
        String cleanFile = MediaValidationUtil.sanitizeFilename(filename);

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
    public void delete(String relativeMediaUrl, String blobName) {
        if (relativeMediaUrl == null || !relativeMediaUrl.startsWith("/media/")) return;
        String tail = relativeMediaUrl.substring("/media/".length());
        int slash = tail.indexOf('/');
        if (slash <= 0) return;
        String folder = tail.substring(0, slash);
        String filename = tail.substring(slash + 1);
        if ("seed".equals(folder)) return;
        try {
            Path target = rootDir
                    .resolve(MediaValidationUtil.sanitizeFolder(folder))
                    .resolve(MediaValidationUtil.sanitizeFilename(filename))
                    .normalize();
            if (target.startsWith(rootDir)) {
                Files.deleteIfExists(target);
            }
        } catch (Exception ex) {
            log.warn("Could not delete media file {}: {}", relativeMediaUrl, ex.getMessage());
        }
    }
}
