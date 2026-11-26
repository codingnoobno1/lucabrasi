package com.lucabrasi.backend.service;

import com.lucabrasi.backend.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.web.multipart.MultipartFile;

/**
 * Validates uploaded images and videos by content type, extension, size limit, and magic-byte file signature.
 */
public final class MediaValidationUtil {

    private static final Map<String, String> ALLOWED_IMAGES = Map.of(
            "image/jpeg", ".jpg",
            "image/jpg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/avif", ".avif"
    );

    private static final Map<String, String> ALLOWED_VIDEOS = Map.of(
            "video/mp4", ".mp4",
            "video/webm", ".webm"
    );

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp", ".avif", ".mp4", ".webm");
    private static final Set<String> ALLOWED_FOLDERS = Set.of("products", "banners", "seed", "brand");

    private MediaValidationUtil() {}

    public static ValidatedUpload validate(MultipartFile file, String folder, AppProperties.Media props) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty.");
        }
        String cleanFolder = sanitizeFolder(folder);
        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename().trim() : "";
        if (originalName.contains("..") || originalName.contains("/") || originalName.contains("\\")) {
            throw new IllegalArgumentException("Unsafe filename rejected.");
        }
        String lowerName = originalName.toLowerCase(Locale.ROOT);
        if (!lowerName.isEmpty()) {
            int dot = lowerName.lastIndexOf('.');
            String origExt = dot >= 0 ? lowerName.substring(dot) : "";
            if (!ALLOWED_EXTENSIONS.contains(origExt)) {
                throw new IllegalArgumentException("Disallowed file extension: " + origExt);
            }
        }

        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase(Locale.ROOT) : "";
        String ext;
        String mediaType;
        if (ALLOWED_IMAGES.containsKey(contentType)) {
            if (file.getSize() > props.getMaxImageBytes()) {
                throw new IllegalArgumentException("Image exceeds maximum allowed size of " + (props.getMaxImageBytes() / 1_048_576) + " MB.");
            }
            ext = ALLOWED_IMAGES.get(contentType);
            mediaType = "IMAGE";
        } else if (ALLOWED_VIDEOS.containsKey(contentType)) {
            if (file.getSize() > props.getMaxVideoBytes()) {
                throw new IllegalArgumentException("Video exceeds maximum allowed size of " + (props.getMaxVideoBytes() / 1_048_576) + " MB.");
            }
            ext = ALLOWED_VIDEOS.get(contentType);
            mediaType = "VIDEO";
        } else {
            throw new IllegalArgumentException("Unsupported media type: " + contentType + ". Allowed: JPEG, PNG, WebP, AVIF, MP4, WebM.");
        }

        verifyMagicBytes(file, contentType);
        return new ValidatedUpload(cleanFolder, ext, mediaType, contentType, file.getSize());
    }

    public static String sanitizeFolder(String folder) {
        String clean = folder == null ? "products" : folder.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_FOLDERS.contains(clean)) {
            throw new IllegalArgumentException("Unsupported media folder: " + clean);
        }
        return clean;
    }

    public static String sanitizeFilename(String filename) {
        if (filename == null || filename.isBlank() || filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            throw new IllegalArgumentException("Invalid filename.");
        }
        return filename.trim();
    }

    private static void verifyMagicBytes(MultipartFile file, String contentType) {
        byte[] header = new byte[12];
        int read;
        try (InputStream in = file.getInputStream()) {
            read = in.read(header);
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to inspect uploaded file bytes.");
        }
        if (read < 4) {
            throw new IllegalArgumentException("File too small to be valid media.");
        }

        boolean matches = switch (contentType) {
            case "image/jpeg", "image/jpg" ->
                    (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF;
            case "image/png" ->
                    read >= 8
                    && (header[0] & 0xFF) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G';
            case "image/webp" ->
                    read >= 12
                    && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                    && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P';
            case "image/avif", "video/mp4" ->
                    read >= 8 && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p';
            case "video/webm" ->
                    (header[0] & 0xFF) == 0x1A && (header[1] & 0xFF) == 0x45
                    && (header[2] & 0xFF) == 0xDF && (header[3] & 0xFF) == 0xA3;
            default -> false;
        };

        if (!matches) {
            throw new IllegalArgumentException("File content signature does not match declared type " + contentType + ".");
        }
    }

    public record ValidatedUpload(String folder, String extension, String mediaType, String contentType, long sizeBytes) {}
}
