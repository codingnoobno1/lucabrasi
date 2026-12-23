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
        return searchForAdmin(page, query, visibility, null);
    }

    /** visibility: ALL, AWAITING (not yet looked at), PUBLISHED, HIDDEN or REPORTED; rating 1-5 or null. */
    @Transactional(readOnly = true)
    public Page<ProductReview> searchForAdmin(int page, String query, String visibility, Integer rating) {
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
            if ("AWAITING".equals(visibility)) predicate = cb.and(predicate, cb.isNull(root.get("moderatedAt")));
            if ("REPORTED".equals(visibility)) predicate = cb.and(predicate, cb.gt(root.get("reportCount"), 0));
            if (rating != null && rating >= 1 && rating <= 5) predicate = cb.and(predicate, cb.equal(root.get("rating"), rating));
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

    public record TabCounts(long all, long awaiting, long published, long hidden, long reported) { }

    @Transactional(readOnly = true)
    public TabCounts tabCounts() {
        var all = reviewRepository.findAll();
        return new TabCounts(all.size(), all.stream().filter(x -> x.getModeratedAt() == null).count(),
                all.stream().filter(x -> Boolean.TRUE.equals(x.getApproved())).count(),
                all.stream().filter(x -> !Boolean.TRUE.equals(x.getApproved())).count(),
                all.stream().filter(x -> x.getReportCount() > 0).count());
    }

    /** Publishes or hides a review, marks it reviewed and clears its reports. */
    @Transactional
    public ProductReview moderate(Long reviewId, boolean publish, String note) {
        ProductReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("Review not found."));
        String clean = note == null || note.isBlank() ? null : note.strip().substring(0, Math.min(300, note.strip().length()));
        review.setApproved(publish);
        review.setModeratedAt(java.time.Instant.now());
        review.setModerationNote(clean);
        review.setReportCount(0);
        reviewRepository.save(review);
        recalculateRating(review.getProduct());
        if (activity != null) activity.record("REVIEW", String.valueOf(review.getId()), publish ? "Published" : "Hidden",
                review.getProduct().getName() + " · " + review.getRating() + "★" + (clean == null ? "" : " · " + clean));
        return review;
    }

    /** A shopper flags a published review. It stays visible until staff decide. */
    @Transactional
    public void report(String slug, Long reviewId, String reason) {
        ProductReview review = reviewRepository.findById(reviewId)
                .filter(x -> x.getProduct().getSlug().equalsIgnoreCase(slug) && Boolean.TRUE.equals(x.getApproved()))
                .orElseThrow(() -> new IllegalArgumentException("Review not found."));
        String clean = reason == null || reason.isBlank() ? "No reason given" : reason.strip().substring(0, Math.min(300, reason.strip().length()));
        review.setReportCount(Math.min(1000, review.getReportCount() + 1));
        review.setLastReportReason(clean);
        reviewRepository.save(review);
    }

    private ActivityService activity;

    @org.springframework.beans.factory.annotation.Autowired
    void setActivity(ActivityService activity) { this.activity = activity; }

    @Transactional
    public void toggleApproval(Long reviewId) {
        ProductReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("Review not found."));
        review.setApproved(!Boolean.TRUE.equals(review.getApproved()));
        review.setModeratedAt(java.time.Instant.now());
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
