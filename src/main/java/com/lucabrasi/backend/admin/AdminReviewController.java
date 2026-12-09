package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.ReviewService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/reviews")
public class AdminReviewController {

    private final ReviewService reviewService;
    private final AppProperties properties;

    public AdminReviewController(ReviewService reviewService, AppProperties properties) {
        this.reviewService = reviewService;
        this.properties = properties;
    }

    @GetMapping
    public String listReviews(@RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("activePage", "reviews");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        var reviewsPage = reviewService.listPageForAdmin(page);
        model.addAttribute("reviewsPage", reviewsPage);
        model.addAttribute("reviews", reviewsPage.getContent());
        return "admin/reviews";
    }

    @PostMapping("/{id}/toggle")
    public String toggleApproval(@PathVariable Long id, RedirectAttributes ra) {
        reviewService.toggleApproval(id);
        ra.addFlashAttribute("success", "Updated review visibility.");
        return "redirect:/admin/reviews";
    }

    @PostMapping("/{id}/delete")
    public String deleteReview(@PathVariable Long id, RedirectAttributes ra) {
        reviewService.deleteReview(id);
        ra.addFlashAttribute("success", "Deleted customer review.");
        return "redirect:/admin/reviews";
    }
}
