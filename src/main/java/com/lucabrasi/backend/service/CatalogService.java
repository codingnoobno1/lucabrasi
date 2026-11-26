package com.lucabrasi.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.Category;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.domain.ProductMedia;
import com.lucabrasi.backend.repository.CategoryRepository;
import com.lucabrasi.backend.repository.ProductMediaRepository;
import com.lucabrasi.backend.repository.ProductRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class CatalogService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final ProductMediaRepository mediaRepository;
    private final MediaStorageService mediaStorageService;
    private final ObjectMapper objectMapper;

    public CatalogService(
            CategoryRepository categoryRepository,
            ProductRepository productRepository,
            ProductMediaRepository mediaRepository,
            MediaStorageService mediaStorageService,
            ObjectMapper objectMapper) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.mediaRepository = mediaRepository;
        this.mediaStorageService = mediaStorageService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<Category> listCategories(boolean includeInactive) {
        return includeInactive
                ? categoryRepository.findAllByOrderByDisplayOrderAscIdAsc()
                : categoryRepository.findByActiveTrueOrderByDisplayOrderAscIdAsc();
    }

    @Transactional(readOnly = true)
    public List<Product> listAllProductsForAdmin() {
        return productRepository.findAllByOrderByFeaturedDescIdAsc();
    }

    @Transactional(readOnly = true)
    public List<Product> listStorefrontProducts(String categorySlugOrName, String query, String sort) {
        List<Product> items = new ArrayList<>(productRepository.findByActiveTrueOrderByFeaturedDescIdAsc());
        if (categorySlugOrName != null && !categorySlugOrName.isBlank() && !"all".equalsIgnoreCase(categorySlugOrName)) {
            String filter = categorySlugOrName.trim().toLowerCase(Locale.ROOT);
            items = new ArrayList<>(items.stream()
                    .filter(p -> p.getCategory().getSlug().equalsIgnoreCase(filter)
                            || p.getCategory().getName().equalsIgnoreCase(filter)
                            || p.getCategory().getName().toLowerCase(Locale.ROOT).contains(filter))
                    .toList());
        }
        if (query != null && !query.isBlank()) {
            String q = query.trim().toLowerCase(Locale.ROOT);
            items = new ArrayList<>(items.stream()
                    .filter(p -> (p.getName() + " " + p.getCategory().getName() + " " + p.getDescription() + " " + p.getSkuCode())
                            .toLowerCase(Locale.ROOT)
                            .contains(q))
                    .toList());
        }
        if (sort != null) {
            switch (sort.toLowerCase(Locale.ROOT)) {
                case "price_asc" -> items.sort(Comparator.comparingInt(Product::getPrice));
                case "price_desc" -> items.sort(Comparator.comparingInt(Product::getPrice).reversed());
                case "discount_desc" -> items.sort(Comparator.comparingInt(Product::getDiscountPercent).reversed());
                default -> { }
            }
        }
        return items;
    }

    @Transactional(readOnly = true)
    public Product getBySlug(String slug) {
        return productRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + slug));
    }

    @Transactional(readOnly = true)
    public Product getById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<Product> relatedProducts(Product product) {
        return productRepository.findByActiveTrueOrderByFeaturedDescIdAsc().stream()
                .filter(p -> !p.getId().equals(product.getId()))
                .limit(4)
                .toList();
    }

    @Transactional
    public Product saveProduct(Product product, Long categoryId) {
        if (product.getPrice() == null || product.getMrp() == null || product.getPrice() <= 0 || product.getPrice() > product.getMrp()) {
            throw new IllegalArgumentException("Selling price must be > 0 and <= MRP.");
        }
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new IllegalArgumentException("Category not found: " + categoryId));
        product.setCategory(category);
        if (product.getSlug() == null || product.getSlug().isBlank()) {
            product.setSlug(slugify(product.getName()));
        } else {
            product.setSlug(slugify(product.getSlug()));
        }
        if (product.getPrimaryImageUrl() == null || product.getPrimaryImageUrl().isBlank()) {
            product.setPrimaryImageUrl("/media/seed/oxford-shoes.jpg");
        }
        return productRepository.save(product);
    }

    @Transactional
    public ProductMedia uploadProductMedia(Long productId, MultipartFile file, String altText, boolean makePrimary) {
        Product product = getById(productId);
        MediaStorageService.StoredMedia stored = mediaStorageService.store(file, "products");

        if ("VIDEO".equals(stored.mediaType())) {
            product.setVideoUrl(stored.deliveryUrl());
            productRepository.save(product);
        } else if (makePrimary) {
            product.setPrimaryImageUrl(stored.deliveryUrl());
            productRepository.save(product);
        }

        List<ProductMedia> existing = mediaRepository.findByProductIdOrderBySortOrderAscIdAsc(productId);
        ProductMedia media = new ProductMedia();
        media.setProduct(product);
        media.setUrl(stored.deliveryUrl());
        media.setBlobName(stored.blobName());
        media.setContentType(stored.contentType());
        media.setFileSizeBytes(stored.sizeBytes());
        media.setAltText(altText != null && !altText.isBlank() ? altText.trim() : product.getName());
        media.setMediaType(stored.mediaType());
        media.setSortOrder(existing.size());
        return mediaRepository.save(media);
    }

    @Transactional
    public void deleteProductMedia(Long productId, Long mediaId) {
        ProductMedia media = mediaRepository.findById(mediaId)
                .orElseThrow(() -> new IllegalArgumentException("Media not found."));
        if (!media.getProduct().getId().equals(productId)) {
            throw new IllegalArgumentException("Media does not belong to this product.");
        }
        String url = media.getUrl();
        String blobName = media.getBlobName();
        mediaRepository.delete(media);
        mediaStorageService.delete(url, blobName);
    }

    @Transactional
    public Category toggleCategory(Long categoryId) {
        Category cat = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new IllegalArgumentException("Category not found."));
        boolean next = !Boolean.TRUE.equals(cat.getActive());
        cat.setActive(next);
        cat.setComingSoon(!next);
        return categoryRepository.save(cat);
    }

    @Transactional(readOnly = true)
    public StorefrontDtos.ProductDto toDto(Product product) {
        List<ProductMedia> mediaItems = mediaRepository.findByProductIdOrderBySortOrderAscIdAsc(product.getId());
        List<String> gallery = new ArrayList<>();
        if (product.getPrimaryImageUrl() != null && !product.getPrimaryImageUrl().isBlank()) {
            gallery.add(product.getPrimaryImageUrl());
        }
        for (ProductMedia item : mediaItems) {
            if ("IMAGE".equalsIgnoreCase(item.getMediaType()) && !gallery.contains(item.getUrl())) {
                gallery.add(item.getUrl());
            }
        }
        while (gallery.size() < 5 && !gallery.isEmpty()) {
            gallery.add(gallery.get(0));
        }

        return new StorefrontDtos.ProductDto(
                product.getId(),
                product.getSkuCode(),
                product.getSlug(),
                product.getName(),
                product.getCategory().getName(),
                product.getCategory().getSlug(),
                product.getDescription(),
                product.getMrp(),
                product.getPrice(),
                product.getDiscountPercent(),
                product.getOfferTitle(),
                product.getBadge(),
                product.getPrimaryImageUrl(),
                gallery,
                product.getVideoUrl(),
                parseSizes(product.getSizesJson()),
                parseColours(product.getColoursJson()),
                parseSpecs(product.getSpecificationsJson()),
                product.getMaterial(),
                product.getCare(),
                product.getStockQuantity(),
                product.getRatingAvg(),
                product.getReviewCount(),
                Boolean.TRUE.equals(product.getFeatured())
        );
    }

    public List<String> parseSizes(String json) {
        try {
            return objectMapper.readValue(json == null ? "[]" : json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of("M", "L", "XL");
        }
    }

    public List<StorefrontDtos.ColourDto> parseColours(String json) {
        try {
            return objectMapper.readValue(json == null ? "[]" : json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of(new StorefrontDtos.ColourDto("Midnight", "#07162F"));
        }
    }

    public List<StorefrontDtos.SpecDto> parseSpecs(String json) {
        try {
            return objectMapper.readValue(json == null ? "[]" : json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private String slugify(String value) {
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
    }
}
