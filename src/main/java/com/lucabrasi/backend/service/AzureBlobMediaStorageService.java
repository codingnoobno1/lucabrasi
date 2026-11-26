package com.lucabrasi.backend.service;

import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.lucabrasi.backend.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Production Azure Blob Storage implementation using Azure VM Managed Identity (DefaultAzureCredential).
 * Never exposes private database-backups container; serves public product images/videos via direct Blob URL
 * or compatibility /media/{folder}/{filename} streaming.
 */
@Service
@ConditionalOnProperty(name = "app.media.provider", havingValue = "azure")
public class AzureBlobMediaStorageService implements MediaStorageService {

    private static final Logger log = LoggerFactory.getLogger(AzureBlobMediaStorageService.class);

    private final AppProperties.Media mediaProps;
    private final AppProperties.AzureBlob azureProps;
    private final BlobServiceClient blobServiceClient;

    public AzureBlobMediaStorageService(AppProperties properties) {
        this.mediaProps = properties.getMedia();
        this.azureProps = properties.getMedia().getAzure();
        String endpoint = azureProps.resolvedEndpoint();
        if (endpoint.isBlank()) {
            throw new IllegalStateException("AZURE_STORAGE_ACCOUNT_NAME or AZURE_STORAGE_ENDPOINT must be set when MEDIA_STORAGE_PROVIDER=azure.");
        }
        this.blobServiceClient = new BlobServiceClientBuilder()
                .endpoint(endpoint)
                .credential(new DefaultAzureCredentialBuilder().build())
                .buildClient();
        log.info("Initialized AzureBlobMediaStorageService targeting {}", endpoint);
    }

    @Override
    public StoredMedia store(MultipartFile file, String folder) {
        MediaValidationUtil.ValidatedUpload valid = MediaValidationUtil.validate(file, folder, mediaProps);
        String containerName = resolveContainer(valid.folder(), valid.mediaType());
        String blobName = valid.folder() + "/" + UUID.randomUUID().toString().replace("-", "") + valid.extension();

        BlobContainerClient container = blobServiceClient.getBlobContainerClient(containerName);
        BlobClient blobClient = container.getBlobClient(blobName);
        try (InputStream in = file.getInputStream()) {
            blobClient.upload(in, valid.sizeBytes(), true);
            blobClient.setHttpHeaders(new BlobHttpHeaders()
                    .setContentType(valid.contentType())
                    .setCacheControl("public, max-age=31536000, immutable"));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to upload media to Azure Blob Storage.", e);
        }

        String deliveryUrl = buildDeliveryUrl(containerName, blobName, valid.folder());
        log.info("Uploaded {} ({} bytes) to Azure Blob container={} blob={}", valid.mediaType(), valid.sizeBytes(), containerName, blobName);
        return new StoredMedia(deliveryUrl, blobName, valid.mediaType(), valid.contentType(), valid.sizeBytes());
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

        boolean isVideo = cleanFile.endsWith(".mp4") || cleanFile.endsWith(".webm");
        String containerName = resolveContainer(cleanFolder, isVideo ? "VIDEO" : "IMAGE");
        BlobClient blob = blobServiceClient.getBlobContainerClient(containerName).getBlobClient(cleanFolder + "/" + cleanFile);
        if (!blob.exists()) {
            return null;
        }
        return new InputStreamResource(blob.openInputStream());
    }

    @Override
    public void delete(String relativeMediaUrl, String blobName) {
        if (blobName == null || blobName.isBlank()) return;
        boolean isVideo = blobName.endsWith(".mp4") || blobName.endsWith(".webm");
        String folder = blobName.contains("/") ? blobName.substring(0, blobName.indexOf('/')) : "products";
        if ("seed".equals(folder)) return;
        try {
            String containerName = resolveContainer(folder, isVideo ? "VIDEO" : "IMAGE");
            blobServiceClient.getBlobContainerClient(containerName).getBlobClient(blobName).deleteIfExists();
        } catch (Exception ex) {
            log.warn("Could not delete blob {}: {}", blobName, ex.getMessage());
        }
    }

    private String resolveContainer(String folder, String mediaType) {
        if ("banners".equals(folder)) return azureProps.getContainerBanners();
        if ("VIDEO".equalsIgnoreCase(mediaType)) return azureProps.getContainerVideos();
        return azureProps.getContainerImages();
    }

    private String buildDeliveryUrl(String containerName, String blobName, String folder) {
        if (azureProps.getPublicBaseUrl() != null && !azureProps.getPublicBaseUrl().isBlank()) {
            String base = azureProps.getPublicBaseUrl().replaceAll("/+$", "");
            return base + "/" + containerName + "/" + blobName;
        }
        // Compatibility streaming endpoint through Spring Boot / Caddy when public blob access is disabled
        String filename = blobName.substring(blobName.lastIndexOf('/') + 1);
        return "/media/" + folder + "/" + filename;
    }
}
