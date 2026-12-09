package com.lucabrasi.backend.service;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.domain.ProductReview;
import com.lucabrasi.backend.repository.ProductRepository;
import com.lucabrasi.backend.repository.ProductReviewRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@Service
public class ReviewService {

    private final ProductReviewRepository reviewRepository;
    private final ProductRepository productRepository;

    public ReviewService(ProductReviewRepository reviewRepository, ProductRepository productRepository) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
    }

    @Transactional(readOnly = true)
    public List<ProductReview> approvedForProduct(Long productId) {
        return reviewRepository.findByProductIdAndApprovedTrueOrderByCreatedAtDesc(productId);
    }

    @Transactional(readOnly = true)
    public List<ProductReview> listAllForAdmin() {
        return reviewRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public Page<ProductReview> listPageForAdmin(int page) {
        return reviewRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(Math.max(0, page), 25));
    }

    @Transactional(readOnly = true)
    public Page<ProductReview> searchForAdmin(int page, String query, String visibility) {
        String text = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        return reviewRepository.findAll((root, cq, cb) -> {
            var predicate = cb.conjunction();
            if (!text.isEmpty()) {
                predicate = cb.and(predicate, cb.or(
                        cb.gt(cb.locate(cb.lower(root.get("reviewerName")), text), 0),
                        cb.gt(cb.locate(cb.lower(root.get("title")), text), 0),
                        cb.gt(cb.locate(cb.lower(root.get("comment")), text), 0),
                        cb.gt(cb.locate(cb.lower(root.get("product").get("name")), text), 0)));
            }
            if ("PUBLISHED".equals(visibility)) predicate = cb.and(predicate, cb.isTrue(root.get("approved")));
            if ("HIDDEN".equals(visibility)) predicate = cb.and(predicate, cb.isFalse(root.get("approved")));
            return predicate;
        }, PageRequest.of(Math.max(0, page), 25,
                org.springframework.data.domain.Sort.by("createdAt", "id").descending()));
    }

    @Transactional
    public ProductReview submitReview(String slug, StorefrontDtos.CreateReviewRequest req) {
        Product product = productRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + slug));

        ProductReview review = new ProductReview();
        review.setProduct(product);
        review.setReviewerName(req.reviewerName().trim());
        review.setReviewerCity(req.reviewerCity() != null ? req.reviewerCity().trim() : "");
        review.setRating(Math.max(1, Math.min(5, req.rating())));
        review.setTitle(req.title() != null ? req.title().trim() : "");
        review.setComment(req.comment().trim());
        review.setVerifiedPurchase(false);
        review.setApproved(true);
        ProductReview saved = reviewRepository.save(review);
        recalculateRating(product);
        return saved;
    }

    @Transactional
    public void toggleApproval(Long reviewId) {
        ProductReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("Review not found."));
        review.setApproved(!Boolean.TRUE.equals(review.getApproved()));
        reviewRepository.save(review);
        recalculateRating(review.getProduct());
    }

    @Transactional
    public void deleteReview(Long reviewId) {
        ProductReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("Review not found."));
        Product product = review.getProduct();
        reviewRepository.delete(review);
        recalculateRating(product);
    }

    private void recalculateRating(Product product) {
        List<ProductReview> approved = reviewRepository.findByProductIdAndApprovedTrueOrderByCreatedAtDesc(product.getId());
        product.setReviewCount(approved.size());
        if (!approved.isEmpty()) {
            double avg = approved.stream().mapToInt(ProductReview::getRating).average().orElse(4.7);
            product.setRatingAvg(Math.round(avg * 10.0) / 10.0);
        }
        productRepository.save(product);
    }
}
