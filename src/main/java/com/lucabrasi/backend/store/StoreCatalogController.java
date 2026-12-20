package com.lucabrasi.backend.store;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({ "/api/v2", "/api/v1" })
public class StoreCatalogController {

    private final StoreCatalogService catalog;

    @GetMapping("/stores/{slug}/categories")
    public Object categories(@PathVariable String slug) {
        return catalog.categories(slug);
    }

    public StoreCatalogController(StoreCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/stores")
    public Object stores(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "12") int size
    ) {
        return catalog.searchStores(q, page, size);
    }

    @GetMapping("/stores/{slug}")
    public Object store(@PathVariable String slug) {
        return catalog.publicStore(slug);
    }

    @GetMapping("/catalog/listings/{id}")
    public Object listing(@PathVariable Long id) {
        return catalog.listing(id);
    }

    @GetMapping("/catalog/listings")
    public Object search(
        @RequestParam(required = false) String store,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "featured") String sort,
        @RequestParam(required = false) String sizeOption,
        @RequestParam(required = false) String colour,
        @RequestParam(required = false) String stock,
        @RequestParam(required = false) Integer minPrice,
        @RequestParam(required = false) Integer maxPrice,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "12") int size
    ) {
        return catalog.search(
            store,
            category,
            q,
            sort,
            sizeOption,
            colour,
            stock,
            minPrice,
            maxPrice,
            page,
            size
        );
    }
}
