package com.lucabrasi.backend.api;

import com.lucabrasi.backend.service.MediaStorageService;
import java.time.Duration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/media")
public class MediaController {

    private final MediaStorageService mediaStorageService;

    public MediaController(MediaStorageService mediaStorageService) {
        this.mediaStorageService = mediaStorageService;
    }

    @GetMapping("/{folder}/{filename}")
    public ResponseEntity<Resource> serveMedia(@PathVariable String folder, @PathVariable String filename) {
        if ("database-backups".equalsIgnoreCase(folder) || folder.contains("backup")) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = mediaStorageService.loadAsResource(folder, filename);
        if (resource == null) {
            return ResponseEntity.notFound().build();
        }
        MediaType contentType = MediaTypeFactory.getMediaType(filename).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok()
                .contentType(contentType)
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                .body(resource);
    }
}
