package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.repository.ProductMediaRepository;
import com.lucabrasi.backend.service.CatalogService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/products")
public class AdminProductController {

    private final CatalogService catalogService;
    private final ProductMediaRepository mediaRepository;
    private final AppProperties properties;
    private final com.lucabrasi.backend.store.StoreCatalogService stores;
    private final com.lucabrasi.backend.inventory.InventoryService inventory;

    public AdminProductController(
            CatalogService catalogService,
            ProductMediaRepository mediaRepository,
            AppProperties properties,com.lucabrasi.backend.store.StoreCatalogService stores,com.lucabrasi.backend.inventory.InventoryService inventory) {
        this.catalogService = catalogService;
        this.mediaRepository = mediaRepository;
        this.properties = properties;
        this.stores = stores;
        this.inventory=inventory;
    }

    @GetMapping
    public String listProducts(Model model) {
        model.addAttribute("activePage", "products");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("products", catalogService.listAllProductsForAdmin());
        model.addAttribute("categories", catalogService.listCategories(true));
        return "admin/products";
    }

    @PostMapping("/categories/create")
    public String createCategory(@RequestParam String name,@RequestParam String slug,RedirectAttributes ra) {
        try {catalogService.createCategory(name,slug);ra.addFlashAttribute("success","Product type created.");}
        catch(IllegalArgumentException ex) {ra.addFlashAttribute("error",ex.getMessage());}
        return "redirect:/admin/products";
    }

    @GetMapping("/new")
    public String newProductForm(@RequestParam(defaultValue="1") Long catalogStoreId,Model model) {
        model.addAttribute("stores",stores.adminStores());
        model.addAttribute("selectedStoreId",catalogStoreId);
        Product product = new Product();
        product.setSizesJson("[\"S\",\"M\",\"L\",\"XL\"]");
        product.setColoursJson("[{\"name\":\"Midnight\",\"hex\":\"#07162F\"}]");
        product.setSpecificationsJson("[{\"label\":\"Dispatch Origin\",\"value\":\"Yamuna Nagar, Haryana\"}]");
        product.setOfferTitle("Launch Offer");
        model.addAttribute("activePage", "products");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("product", product);
        model.addAttribute("categories", catalogService.listCategories(true));
        model.addAttribute("mediaItems", java.util.List.of());
        return "admin/product-form";
    }

    @GetMapping("/{id}/edit")
    public String editProductForm(@PathVariable Long id, Model model) {
        Product product = catalogService.getById(id);
        model.addAttribute("variants",inventory.variants(id));
        model.addAttribute("inventoryMovements",inventory.movements(id));
        model.addAttribute("inventorySizes",catalogService.parseSizes(product.getSizesJson()));
        model.addAttribute("inventoryColours",catalogService.parseColours(product.getColoursJson()));
        model.addAttribute("stores",stores.adminStores());
        model.addAttribute("selectedStoreId",product.getOwnerPartnerId()==null?1L:stores.adminStores().stream()
                .filter(s->s.partner!=null&&s.partner.getId().equals(product.getOwnerPartnerId())&&"PARTNER_CATALOG".equals(s.dealType))
                .map(s->s.id).findFirst().orElse(-1L));
        model.addAttribute("activePage", "products");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("product", product);
        model.addAttribute("categories", catalogService.listCategories(true));
        model.addAttribute("mediaItems", mediaRepository.findByProductIdOrderBySortOrderAscIdAsc(id));
        return "admin/product-form";
    }

    @PostMapping("/save")
    public String saveProduct(
            @RequestParam(required = false) Long id,
            @RequestParam String skuCode,
            @RequestParam String name,
            @RequestParam(required = false) String slug,
            @RequestParam Long categoryId,
            @RequestParam(defaultValue="1") Long catalogStoreId,
            @RequestParam String description,
            @RequestParam Integer mrp,
            @RequestParam Integer price,
            @RequestParam(defaultValue = "Launch Offer") String offerTitle,
            @RequestParam(required = false) String badge,
            @RequestParam(required = false) String primaryImageUrl,
            @RequestParam(required = false) String videoUrl,
            @RequestParam(required = false) String material,
            @RequestParam(required = false) String care,
            @RequestParam(defaultValue = "[]") String sizesJson,
            @RequestParam(defaultValue = "[]") String coloursJson,
            @RequestParam(defaultValue = "[]") String specificationsJson,
            @RequestParam(defaultValue = "25") Integer stockQuantity,
            @RequestParam(defaultValue = "false") boolean active,
            @RequestParam(defaultValue = "false") boolean featured,
            RedirectAttributes ra) {
        try {
            Product product = id != null ? catalogService.getById(id) : new Product();
            product.setSkuCode(skuCode.trim().toUpperCase());
            product.setName(name.trim());
            product.setSlug(slug);
            product.setDescription(description.trim());
            product.setMrp(mrp);
            product.setPrice(price);
            product.setOfferTitle(offerTitle.trim());
            product.setBadge(badge != null ? badge.trim() : null);
            if (primaryImageUrl != null && !primaryImageUrl.isBlank()) {
                product.setPrimaryImageUrl(primaryImageUrl.trim());
            }
            product.setVideoUrl(videoUrl != null && !videoUrl.isBlank() ? videoUrl.trim() : null);
            product.setMaterial(material != null ? material.trim() : null);
            product.setCare(care != null ? care.trim() : null);
            product.setSizesJson(sizesJson);
            product.setColoursJson(coloursJson);
            product.setSpecificationsJson(specificationsJson);
            product.setStockQuantity(Math.max(0, stockQuantity));
            product.setActive(active);
            product.setFeatured(featured);
            Product saved = stores.saveProductForStore(product, categoryId,catalogStoreId);
            ra.addFlashAttribute("success", "Saved product " + saved.getName() + " (" + saved.getSkuCode() + ").");
            return "redirect:/admin/products/" + saved.getId() + "/edit";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return id != null ? "redirect:/admin/products/" + id + "/edit" : "redirect:/admin/products/new";
        }
    }

    @PostMapping("/{id}/media")
    public String uploadMedia(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String altText,
            @RequestParam(defaultValue = "false") boolean makePrimary,
            RedirectAttributes ra) {
        try {
            catalogService.uploadProductMedia(id, file, altText, makePrimary);
            ra.addFlashAttribute("success", "Uploaded media successfully to configured storage backend.");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "Media upload failed: " + ex.getMessage());
        }
        return "redirect:/admin/products/" + id + "/edit";
    }

    @PostMapping("/{productId}/media/{mediaId}/delete")
    public String deleteMedia(@PathVariable Long productId, @PathVariable Long mediaId, RedirectAttributes ra) {
        catalogService.deleteProductMedia(productId, mediaId);
        ra.addFlashAttribute("success", "Removed media file from product and VM storage.");
        return "redirect:/admin/products/" + productId + "/edit";
    }

    @PostMapping("/categories/{categoryId}/toggle")
    public String toggleCategory(@PathVariable Long categoryId, RedirectAttributes ra) {
        var cat = catalogService.toggleCategory(categoryId);
        ra.addFlashAttribute("success", "Category '" + cat.getName() + "' is now " + (Boolean.TRUE.equals(cat.getActive()) ? "ACTIVE" : "COMING SOON") + ".");
        return "redirect:/admin/products";
    }
}
