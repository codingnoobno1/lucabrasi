package com.lucabrasi.backend.store;

import static org.springframework.http.HttpStatus.NOT_FOUND;

import com.lucabrasi.backend.api.dto.StorefrontDtos.ProductDto;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.CatalogService;
import jakarta.persistence.criteria.JoinType;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Store ownership, deal policy and the public listing boundary live in one application service. */
@Service
@Transactional(readOnly = true)
public class StoreCatalogService {

    public record StoreView(
        Long id,
        String slug,
        String name,
        String description
    ) {}

    public record ListingView(Long id, StoreView store, ProductDto product) {}

    public record ListingDetail(
        Long id,
        StoreView store,
        ProductDto product,
        java.util.List<com.lucabrasi.backend.api.dto.StorefrontDtos.ReviewDto> reviews,
        List<ListingView> related
    ) {}

    public record Results<T>(
        List<T> items,
        long total,
        int page,
        int size,
        int pages
    ) {}

    private final StoreRepository stores;
    private final StoreListingRepository listings;
    private final BrandPartnerRepository partners;
    private final ProductRepository products;
    private final CatalogService catalog;
    private final JdbcTemplate jdbc;
    private final com.lucabrasi.backend.service.ReviewService reviews;

    public StoreCatalogService(
        StoreRepository stores,
        StoreListingRepository listings,
        BrandPartnerRepository partners,
        ProductRepository products,
        CatalogService catalog,
        JdbcTemplate jdbc,
        com.lucabrasi.backend.service.ReviewService reviews
    ) {
        this.stores = stores;
        this.listings = listings;
        this.partners = partners;
        this.products = products;
        this.catalog = catalog;
        this.jdbc = jdbc;
        this.reviews = reviews;
    }

    public StoreView view(Store s) {
        return new StoreView(
            s.getId(),
            s.getSlug(),
            s.getName(),
            s.getDescription()
        );
    }

    public List<Store> adminStores() {
        return stores.findAll(Sort.by("id"));
    }

    public List<StoreListing> adminListings(Long id) {
        return listings.findByStoreIdOrderByIdAsc(id);
    }

    public Store adminStore(Long id) {
        return stores
            .findById(id)
            .orElseThrow(() ->
                new IllegalArgumentException("Store not found.")
            );
    }

    public List<com.lucabrasi.backend.api.dto.StorefrontDtos.CategoryDto> categories(
        String slug
    ) {
        publicStore(slug);
        return listings
            .visibleCategories(slug)
            .stream()
            .map(c ->
                new com.lucabrasi.backend.api.dto.StorefrontDtos.CategoryDto(
                    c.getId(),
                    c.getSlug(),
                    c.getName(),
                    c.getDescription(),
                    c.getDisplayOrder(),
                    true,
                    Boolean.TRUE.equals(c.getComingSoon())
                )
            )
            .toList();
    }

    public StoreView publicStore(String slug) {
        return view(
            stores
                .findBySlugIgnoreCase(slug)
                .filter(Store::isPublic)
                .orElseThrow(() ->
                    new ResponseStatusException(NOT_FOUND, "Store not found.")
                )
        );
    }

    public Results<StoreView> searchStores(String q, int page, int size) {
        var result = stores.findAll(
            (r, query, b) -> {
                var partner = r.join("partner", JoinType.LEFT);
                var visible = b.and(
                    b.equal(r.get("status"), "ACTIVE"),
                    b.or(
                        b.isNull(partner.get("id")),
                        b.equal(partner.get("status"), "APPROVED")
                    )
                );
                return b.and(
                    visible,
                    b.like(b.lower(r.get("name")), "%" + escaped(q) + "%", '\\')
                );
            },
            paging(page, size, Sort.by("name", "id"))
        );
        return new Results<>(
            result.getContent().stream().map(this::view).toList(),
            result.getTotalElements(),
            result.getNumber(),
            result.getSize(),
            result.getTotalPages()
        );
    }

    public static boolean allowed(Store store, Product product) {
        return "SHARED_CATALOG".equals(store.getDealType())
            ? product.getOwnerPartnerId() == null
            : store.getPartner() != null &&
                  Objects.equals(
                      store.getPartner().getId(),
                      product.getOwnerPartnerId()
                  );
    }

    public static boolean visible(StoreListing l) {
        return (
            l.active &&
            l.store.isPublic() &&
            allowed(l.store, l.product) &&
            Boolean.TRUE.equals(l.product.getActive()) &&
            Boolean.TRUE.equals(l.product.getCategory().getActive())
        );
    }

    public StoreListing checkoutListing(Long listingId, Product product) {
        var listing =
            listingId == null
                ? listings.findByStoreIdAndProductId(1L, product.getId())
                : listings.findById(listingId);
        StoreListing l = listing
            .filter(
                x -> x.product.getId().equals(product.getId()) && visible(x)
            )
            .orElseThrow(() ->
                new IllegalArgumentException(
                    "This product is not available from the selected store."
                )
            );
        return l;
    }

    public ListingDetail listing(Long id) {
        var l = listings
            .findById(id)
            .filter(StoreCatalogService::visible)
            .orElseThrow(() ->
                new ResponseStatusException(NOT_FOUND, "Listing not found.")
            );
        var approved = reviews
            .approvedForProduct(l.product.getId())
            .stream()
            .map(r ->
                new com.lucabrasi.backend.api.dto.StorefrontDtos.ReviewDto(
                    r.getId(),
                    r.getReviewerName(),
                    r.getReviewerCity(),
                    r.getRating(),
                    r.getTitle(),
                    r.getComment(),
                    Boolean.TRUE.equals(r.getVerifiedPurchase()),
                    r.getCreatedAt().toString()
                )
            )
            .toList();
        var related = search(
            l.store.getSlug(),
            l.product.getCategory().getSlug(),
            null,
            "featured",
            null,
            null,
            null,
            null,
            null,
            0,
            5
        )
            .items()
            .stream()
            .filter(x -> !id.equals(x.id()))
            .limit(4)
            .toList();
        return new ListingDetail(
            l.id,
            view(l.store),
            catalog.toDto(l.product),
            approved,
            related
        );
    }

    public Results<ListingView> search(
        String store,
        String category,
        String q,
        String sort,
        String sizeOption,
        String colour,
        String stock,
        Integer minPrice,
        Integer maxPrice,
        int page,
        int size
    ) {
        Sort order = switch (sort == null ? "featured" : sort) {
            case "price_asc" -> Sort.by("product.price").ascending();
            case "price_desc" -> Sort.by("product.price").descending();
            case "featured" -> Sort.by("product.featured").descending();
            default -> throw new IllegalArgumentException(
                "Unsupported sort order."
            );
        };
        Specification<StoreListing> spec = (r, query, b) -> {
            var s = r.join("store");
            var p = r.join("product");
            var c = p.join("category");
            var owner = s.join("partner", JoinType.LEFT);
            var predicates =
                new ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(b.isTrue(r.get("active")));
            predicates.add(b.equal(s.get("status"), "ACTIVE"));
            predicates.add(
                b.or(
                    b.isNull(owner.get("id")),
                    b.equal(owner.get("status"), "APPROVED")
                )
            );
            predicates.add(b.isTrue(p.get("active")));
            predicates.add(b.isTrue(c.get("active")));
            predicates.add(
                b.or(
                    b.and(
                        b.equal(s.get("dealType"), "SHARED_CATALOG"),
                        b.isNull(p.get("ownerPartnerId"))
                    ),
                    b.and(
                        b.equal(s.get("dealType"), "PARTNER_CATALOG"),
                        b.equal(p.get("ownerPartnerId"), owner.get("id"))
                    )
                )
            );
            if (store != null && !store.isBlank()) predicates.add(
                b.equal(s.get("slug"), store)
            );
            if (category != null && !category.isBlank()) predicates.add(
                b.equal(c.get("slug"), category)
            );
            for (String term : bounded(q)
                .toLowerCase(Locale.ROOT)
                .split("\\s+"))
                if (!term.isBlank()) {
                    String pattern = "%" + escaped(term) + "%";
                    predicates.add(
                        b.or(
                            b.like(b.lower(p.get("name")), pattern, '\\'),
                            b.like(
                                b.lower(p.get("description")),
                                pattern,
                                '\\'
                            ),
                            b.like(b.lower(c.get("name")), pattern, '\\'),
                            b.like(b.lower(p.get("skuCode")), pattern, '\\'),
                            b.like(b.lower(s.get("name")), pattern, '\\')
                        )
                    );
                }
            if (sizeOption != null && !sizeOption.isBlank()) predicates.add(
                b.like(
                    p.get("sizesJson"),
                    "%\"" + escaped(sizeOption) + "\"%",
                    '\\'
                )
            );
            if (colour != null && !colour.isBlank()) predicates.add(
                b.like(
                    b.lower(p.get("coloursJson")),
                    "%\"" + escaped(colour.toLowerCase(Locale.ROOT)) + "\"%",
                    '\\'
                )
            );
            if ("in".equals(stock)) predicates.add(
                b.greaterThan(p.get("stockQuantity"), 0)
            );
            if (minPrice != null) predicates.add(
                b.ge(p.get("price"), minPrice)
            );
            if (maxPrice != null) predicates.add(
                b.le(p.get("price"), maxPrice)
            );
            return b.and(
                predicates.toArray(
                    jakarta.persistence.criteria.Predicate[]::new
                )
            );
        };
        var result = listings.findAll(
            spec,
            paging(page, size, order.and(Sort.by("id")))
        );
        var dtos = catalog.toDtos(
            result
                .getContent()
                .stream()
                .map(l -> l.product)
                .toList()
        );
        return new Results<>(
            result
                .getContent()
                .stream()
                .map(l ->
                    new ListingView(
                        l.id,
                        view(l.store),
                        dtos.get(l.product.getId())
                    )
                )
                .toList(),
            result.getTotalElements(),
            result.getNumber(),
            result.getSize(),
            result.getTotalPages()
        );
    }

    public boolean serves(Store s, String pin) {
        if (pin == null || !pin.matches("[1-9][0-9]{5}")) return false;
        for (String rule : s.getDeliveryPincodes().split("[,\\s]+")) {
            if (
                "*".equals(rule) ||
                rule.equals(pin) ||
                (rule.endsWith("*") &&
                    pin.startsWith(rule.substring(0, rule.length() - 1)))
            ) return true;
        }
        return false;
    }

    @Transactional
    public Store save(
        Long id,
        Long partnerId,
        String name,
        String slug,
        String description,
        String status,
        String deal,
        int commission,
        String pins,
        String actor
    ) {
        if (
            name == null ||
            name.isBlank() ||
            name.length() > 160 ||
            slug == null ||
            !slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*") ||
            slug.length() > 100
        ) throw new IllegalArgumentException(
            "Enter a store name and a lowercase URL slug."
        );
        if (
            !Set.of("DRAFT", "ACTIVE", "SUSPENDED").contains(status) ||
            !Set.of("SHARED_CATALOG", "PARTNER_CATALOG").contains(deal) ||
            commission < 0 ||
            commission > 100
        ) throw new IllegalArgumentException("Invalid status or deal terms.");
        if (
            description == null ||
            description.length() > 1000 ||
            pins == null ||
            pins.length() > 1000
        ) throw new IllegalArgumentException("Store details are too long.");
        for (String pin : pins.split("[,\\s]+"))
            if (
                !pin.isEmpty() &&
                !pin.matches("\\*|[1-9][0-9]{0,4}\\*|[1-9][0-9]{5}")
            ) throw new IllegalArgumentException(
                "Use six-digit PINs or explicit prefixes such as 135*."
            );
        Store s =
            id == null
                ? new Store()
                : stores
                      .findLockedById(id)
                      .orElseThrow(() ->
                          new IllegalArgumentException("Store not found.")
                      );
        var duplicate = stores.findBySlugIgnoreCase(slug);
        if (
            duplicate.isPresent() && !Objects.equals(duplicate.get().id, id)
        ) throw new IllegalArgumentException(
            "That store URL is already in use."
        );
        if (id == null && partnerId == null) throw new IllegalArgumentException(
            "Choose the owning brand partner."
        );
        if (
            id != null &&
            !Objects.equals(
                partnerId,
                s.partner == null ? null : s.partner.getId()
            )
        ) throw new IllegalArgumentException(
            "Store ownership cannot be reassigned."
        );
        if (id == null) s.partner = partners
            .findById(partnerId)
            .orElseThrow(() ->
                new IllegalArgumentException("Partner not found.")
            );
        if (
            s.partner == null && "PARTNER_CATALOG".equals(deal)
        ) throw new IllegalArgumentException(
            "The platform store must use the shared catalog."
        );
        if (
            "ACTIVE".equals(status) &&
            (pins.isBlank() ||
                (s.partner != null &&
                    !"APPROVED".equals(s.partner.getStatus())))
        ) throw new IllegalArgumentException(
            "Approve the partner and enter delivery coverage before publishing."
        );
        if (
            !deal.equals(s.dealType)
        ) for (var l : listings.findByStoreIdOrderByIdAsc(
            s.id == null ? -1L : s.id
        )) {
            Store proposed = new Store();
            proposed.partner = s.partner;
            proposed.dealType = deal;
            if (
                l.active && !allowed(proposed, l.product)
            ) throw new IllegalArgumentException(
                "Remove incompatible listings before changing this deal."
            );
        }
        boolean changed =
            id == null ||
            !deal.equals(s.dealType) ||
            commission != s.commissionPercent;
        if (changed && id != null) s.dealVersion++;
        s.name = name.strip();
        s.slug = slug;
        s.description = description.strip();
        s.status = status;
        s.dealType = deal;
        s.commissionPercent = commission;
        s.deliveryPincodes = pins.strip();
        stores.saveAndFlush(s);
        if (changed) jdbc.update(
            "INSERT INTO store_deal_history(store_id,version,deal_type,commission_percent,changed_by) VALUES(?,?,?,?,?)",
            s.id,
            s.dealVersion,
            deal,
            commission,
            actor
        );
        return s;
    }

    @Transactional
    public Product saveProductForStore(
        Product product,
        Long categoryId,
        Long storeId
    ) {
        Store s = adminStore(storeId);
        Long expected = "PARTNER_CATALOG".equals(s.dealType)
            ? s.partner.getId()
            : null;
        if (
            product.getId() != null &&
            !Objects.equals(expected, product.getOwnerPartnerId())
        ) throw new IllegalArgumentException(
            "A product's catalog owner cannot be changed."
        );
        product.setOwnerPartnerId(expected);
        Product saved = catalog.saveProduct(product, categoryId);
        publish(s.id, saved.getId(), true);
        return saved;
    }

    @Transactional
    public void publish(Long storeId, Long productId, boolean active) {
        Store s = adminStore(storeId);
        Product p = products
            .findById(productId)
            .orElseThrow(() ->
                new IllegalArgumentException("Product not found.")
            );
        if (active && !allowed(s, p)) throw new IllegalArgumentException(
            "This product's owner is not permitted by the store deal."
        );
        StoreListing l = listings
            .findByStoreIdAndProductId(storeId, productId)
            .orElseGet(StoreListing::new);
        l.store = s;
        l.product = p;
        l.active = active;
        listings.save(l);
    }

    private static Pageable paging(int page, int size, Sort sort) {
        if (
            page < 0 || page > 10000 || size < 1 || size > 48
        ) throw new IllegalArgumentException(
            "Invalid page; page size must be 1 to 48."
        );
        return PageRequest.of(page, size, sort);
    }

    private static String bounded(String value) {
        if (
            value != null && value.length() > 100
        ) throw new IllegalArgumentException(
            "Search must be at most 100 characters."
        );
        return value == null ? "" : value.strip();
    }

    private static String escaped(String value) {
        return bounded(value)
            .toLowerCase(Locale.ROOT)
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_");
    }
}
