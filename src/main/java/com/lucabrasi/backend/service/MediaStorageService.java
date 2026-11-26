package com.lucabrasi.backend.service;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Storage abstraction for product images and videos.
 * Switch between local VM disk (MEDIA_STORAGE_PROVIDER=local) and Azure Blob Storage (MEDIA_STORAGE_PROVIDER=azure).
 */
public interface MediaStorageService {

    StoredMedia store(MultipartFile file, String folder);

    Resource loadAsResource(String folder, String filename);

    void delete(String relativeMediaUrl, String blobName);

    record StoredMedia(String deliveryUrl, String blobName, String mediaType, String contentType, long sizeBytes) {}
}
