package com.lucabrasi.backend.store;

import com.lucabrasi.backend.domain.Product;
import jakarta.persistence.*;

@Entity
@Table(
    name = "store_listings",
    uniqueConstraints = @UniqueConstraint(
        columnNames = { "store_id", "product_id" }
    )
)
public class StoreListing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "store_id")
    public Store store;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    public Product product;

    @Column(nullable = false)
    public boolean active = true;
}
