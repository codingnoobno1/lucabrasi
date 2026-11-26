package com.lucabrasi.backend.service;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Storage abstraction for product images and videos.
 * Currently backed by local on-VM disk storage; swap to Azure Blob Storage later without touching controllers.
 */
public interface MediaStorageService {

    StoredMedia store(MultipartFile file, String folder);

    Resource loadAsResource(String folder, String filename);

    void delete(String relativeMediaUrl);

    record StoredMedia(String relativeUrl, String mediaType, String contentType, long sizeBytes) {}
}
