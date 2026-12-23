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
    public String listReviews(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "ALL") String visibility,
            @RequestParam(required = false) Integer rating, Model model) {
        model.addAttribute("activePage", "reviews");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        var reviewsPage = reviewService.searchForAdmin(page, q, visibility, rating);
        model.addAttribute("rating", rating);
        model.addAttribute("counts", reviewService.tabCounts());
        model.addAttribute("q", q);
        model.addAttribute("visibility", visibility);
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

    @PostMapping("/{id}/moderate")
    public String moderate(@PathVariable Long id, @RequestParam boolean publish,
            @RequestParam(required = false) String note, RedirectAttributes ra) {
        var r = reviewService.moderate(id, publish, note);
        ra.addFlashAttribute("success", (publish ? "Published" : "Hid") + " the review by " + r.getReviewerName() + ".");
        return "redirect:/admin/reviews";
    }

    @PostMapping("/{id}/delete")
    public String deleteReview(@PathVariable Long id, RedirectAttributes ra) {
        reviewService.deleteReview(id);
        ra.addFlashAttribute("success", "Deleted customer review.");
        return "redirect:/admin/reviews";
    }
}
