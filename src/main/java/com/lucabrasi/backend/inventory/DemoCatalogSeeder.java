package com.lucabrasi.backend.inventory;

import com.lucabrasi.backend.domain.*;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.CatalogService;
import com.lucabrasi.backend.store.*;
import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Optional, idempotent demo data. Never resets real stock, credentials, orders or payments. */
@Component
@ConditionalOnProperty(name="app.demo-catalog.enabled",havingValue="true")
public class DemoCatalogSeeder implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final BrandPartnerRepository partners;
    private final StoreRepository storeRepo;
    private final ProductRepository products;
    private final CategoryRepository categories;
    private final StoreCatalogService stores;
    private final CatalogService catalog;
    private final InventoryService inventory;
    public DemoCatalogSeeder(JdbcTemplate jdbc,BrandPartnerRepository partners,StoreRepository storeRepo,ProductRepository products,CategoryRepository categories,StoreCatalogService stores,CatalogService catalog,InventoryService inventory) {
        this.jdbc=jdbc;this.partners=partners;this.storeRepo=storeRepo;this.products=products;this.categories=categories;this.stores=stores;this.catalog=catalog;this.inventory=inventory;
    }
    @Override @Transactional public void run(ApplicationArguments args) {
        if(categories.findBySlugIgnoreCase("jeans").isEmpty()) catalog.createCategory("Jeans","jeans");
        String[] brands={"Northline","Harbour","Urban Loom"};String[] types={"shirts","jeans","leather-shoes"};
        Random random=new Random(20261220);
        for(int i=0;i<brands.length;i++) {
            String slug="demo-"+brands[i].toLowerCase(Locale.ROOT).replace(' ','-');
            var store=storeRepo.findBySlugIgnoreCase(slug).orElse(null);
            if(store==null) {
                BrandPartner partner=new BrandPartner();partner.setPartnerCode("DEMO-P-"+i);partner.setBusinessName("Demo · "+brands[i]);partner.setContactName("Synthetic sample owner");partner.setEmail(slug+"@example.invalid");partner.setPhone("0000000000");partner.setCity("Sample city");partner.setNotes("SYNTHETIC DEMO: no portal login and no real merchant.");partners.saveAndFlush(partner);
                store=stores.save(null,partner.getId(),"Demo · "+brands[i],slug,"Synthetic sample store for exploring the catalog. Products are not available for purchase.","ACTIVE","PARTNER_CATALOG",10,"*","demo-seeder");
            }
            for(int j=0;j<types.length;j++) {
                String sku="DEMO-"+i+"-"+j;
                if(products.findBySkuCodeIgnoreCase(sku).isPresent()) continue;
                String[] sizes=j==2?new String[]{"7","8","9","10"}:new String[]{"S","M","L"};
                String[] colours=j==0?new String[]{"Ivory","Navy"}:j==1?new String[]{"Indigo","Black"}:new String[]{"Black","Espresso"};
                Product p=new Product();p.setSkuCode(sku);p.setSlug(slug+"-"+types[j]);p.setName(brands[i]+(j==0?" Oxford Shirt":j==1?" Straight Jeans":" Leather Derby")+" · Sample");p.setDescription("Synthetic structured catalog example. Browse options and store filters; this sample cannot be purchased.");
                p.setPrice(1499+random.nextInt(5)*500);p.setMrp(p.getPrice()+500);p.setBadge("Sample product");p.setSizesJson("[\""+String.join("\",\"",sizes)+"\"]");p.setColoursJson("[{\"name\":\""+colours[0]+"\",\"hex\":\"#142d50\"},{\"name\":\""+colours[1]+"\",\"hex\":\"#232323\"}]");
                String template=j==0?"regent-ivory-shirt":j==1?"signore-charcoal-vest":"bravura-oxford-oxblood";
                var source=products.findBySlugIgnoreCase(template).orElse(null);if(source!=null) p.setPrimaryImageUrl(source.getPrimaryImageUrl());
                p=stores.saveProductForStore(p,categories.findBySlugIgnoreCase(types[j]).orElseThrow().getId(),store.id);
                jdbc.update("UPDATE products SET demo=TRUE,inventory_status='SYNTHETIC' WHERE id=?",p.getId());
                int n=0;for(String size:sizes) for(String colour:colours) inventory.count(p.getId(),null,sku+"-"+(++n),size,colour,2+random.nextInt(7),true,0,"demo-seeder","Synthetic demonstration count");
            }
        }
    }
}
