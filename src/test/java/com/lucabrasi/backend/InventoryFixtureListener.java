package com.lucabrasi.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/** Synthetic counts confined to explicitly named test databases; never an application seed. */
public class InventoryFixtureListener extends AbstractTestExecutionListener {
    @Override public int getOrder() {return 4500;}
    @Override public void beforeTestMethod(TestContext context) throws Exception {
        JdbcTemplate jdbc=context.getApplicationContext().getBean(JdbcTemplate.class);
        try(var connection=Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            String url=connection.getMetaData().getURL();
            if(!url.contains("lucabrasi_test")&&!url.contains("inventory_ci")&&!url.contains("customer_account_ci")&&!url.contains("customer_account_test")) throw new IllegalStateException("Inventory fixtures require a disposable test database.");
        }
        jdbc.update("DELETE FROM inventory_reservations");
        jdbc.update("DELETE FROM inventory_movements");
        jdbc.update("DELETE FROM checkout_admission_limits");
        jdbc.update("UPDATE customer_orders SET inventory_state='EXPIRED',reservation_expires_at=CURRENT_TIMESTAMP WHERE inventory_state='HELD'");
        ObjectMapper json=context.getApplicationContext().getBean(ObjectMapper.class);
        for(var p:jdbc.queryForList("SELECT id,sku_code,sizes_json,colours_json FROM products WHERE owner_partner_id IS NULL AND demo=FALSE")) {
            Long id=((Number)p.get("id")).longValue();int n=0;
            var existing=new java.util.HashSet<String>();for(var v:jdbc.queryForList("SELECT size,colour FROM product_variants WHERE product_id=?",id)) existing.add(v.get("size")+"/"+v.get("colour"));
            for(var size:json.readTree((String)p.get("sizes_json"))) for(var colour:json.readTree((String)p.get("colours_json"))) {
                n++;
                if(!existing.contains(size.asText()+"/"+colour.path("name").asText()))
                    jdbc.update("INSERT INTO product_variants(product_id,sku,size,colour,on_hand) VALUES(?,?,?,?,1000)",id,"TEST-"+p.get("sku_code")+"-"+n,size.asText(),colour.path("name").asText());
            }
            jdbc.update("UPDATE product_variants SET on_hand=1000,reserved=0,active=TRUE,version=version+1 WHERE product_id=?",id);
            jdbc.update("UPDATE products SET inventory_status='VERIFIED',unassigned_quantity=0,stock_quantity=(SELECT SUM(on_hand) FROM product_variants WHERE product_id=?) WHERE id=?",id,id);
        }
    }
    public static void stock(JdbcTemplate jdbc,String slug,int quantity) {
        Long id=jdbc.queryForObject("SELECT id FROM products WHERE slug=?",Long.class,slug);
        jdbc.update("UPDATE customer_orders SET inventory_state='EXPIRED',reservation_expires_at=CURRENT_TIMESTAMP WHERE id IN(SELECT order_id FROM inventory_reservations WHERE variant_id IN(SELECT id FROM product_variants WHERE product_id=?) AND state='HELD')",id);
        jdbc.update("DELETE FROM inventory_reservations WHERE variant_id IN(SELECT id FROM product_variants WHERE product_id=?) AND state='HELD'",id);
        jdbc.update("UPDATE product_variants SET on_hand=0,reserved=0,version=version+1 WHERE product_id=?",id);
        jdbc.update("UPDATE product_variants SET on_hand=? WHERE product_id=? AND size='9' AND colour='Oxblood'",quantity,id);
        jdbc.update("UPDATE products SET stock_quantity=?,inventory_status='VERIFIED' WHERE id=?",quantity,id);
    }
}
