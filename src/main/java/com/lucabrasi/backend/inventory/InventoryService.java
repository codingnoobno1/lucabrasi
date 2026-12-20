package com.lucabrasi.backend.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.OrderItem;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** One shared stock pool per real variant, with order-scoped holds and an auditable stocktake. */
@Service
@Transactional(readOnly=true)
public class InventoryService {
    public record Variant(Long id,Long productId,String sku,String size,String colour,int onHand,int reserved,boolean active,long version) {
        public int available() {return active?onHand-reserved:0;}
    }
    public record PublicVariant(Long id,String sku,String size,String colour,int available) {}
    private record Hold(Long id,Long itemId,Long variantId,int quantity,String state,Instant expiresAt) {}
    private final JdbcTemplate jdbc;
    private final CustomerOrderRepository orders;
    private final ObjectMapper json;
    private final int holdMinutes;
    private final boolean allowDemo;
    public InventoryService(JdbcTemplate jdbc,CustomerOrderRepository orders,ObjectMapper json,
            @Value("${app.inventory.reservation-minutes:15}") int holdMinutes,
            @Value("${app.inventory.allow-synthetic-checkout:false}") boolean allowDemo) {
        this.jdbc=jdbc;this.orders=orders;this.json=json;this.holdMinutes=holdMinutes;this.allowDemo=allowDemo;
    }
    private Variant map(java.sql.ResultSet r,int row) throws java.sql.SQLException {
        return new Variant(r.getLong("id"),r.getLong("product_id"),r.getString("sku"),r.getString("size"),r.getString("colour"),r.getInt("on_hand"),r.getInt("reserved"),r.getBoolean("active"),r.getLong("version"));
    }
    public List<Variant> variants(Long productId) { return jdbc.query("SELECT * FROM product_variants WHERE product_id=? ORDER BY size,colour,id",this::map,productId); }
    public Map<Long,List<PublicVariant>> publicVariants(List<Long> productIds) {
        if(productIds.isEmpty()) return Map.of();
        String parameters=String.join(",",Collections.nCopies(productIds.size(),"?"));
        var result=new HashMap<Long,List<PublicVariant>>();
        for(var v:jdbc.query("SELECT * FROM product_variants WHERE active=TRUE AND product_id IN ("+parameters+") ORDER BY id",this::map,productIds.toArray()))
            result.computeIfAbsent(v.productId(),key->new ArrayList<>()).add(new PublicVariant(v.id(),v.sku(),v.size(),v.colour(),v.available()));
        return result;
    }
    private void lockProducts(CustomerOrder order) {
        order.getItems().stream().map(OrderItem::getProductId).distinct().sorted().forEach(id->jdbc.queryForObject("SELECT id FROM products WHERE id=? FOR UPDATE",Long.class,id));
    }
    private List<Hold> holds(Long id) {
        return jdbc.query("SELECT * FROM inventory_reservations WHERE order_id=? ORDER BY variant_id,id",(r,n)->new Hold(r.getLong("id"),r.getLong("order_item_id"),r.getLong("variant_id"),r.getInt("quantity"),r.getString("state"),r.getTimestamp("expires_at").toInstant()),id);
    }
    public boolean purchasable(Long productId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT (inventory_status='VERIFIED' AND demo=FALSE) FROM products WHERE id=?",Boolean.class,productId));
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void admit(String email,String ip) {
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            String client=java.util.HexFormat.of().formatHex(digest.digest(("ip:"+ip).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            String customer=java.util.HexFormat.of().formatHex(digest.digest(("email:"+email.toLowerCase(Locale.ROOT)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            Instant now=Instant.now();
            for(String key:java.util.stream.Stream.of(client,customer).sorted().toList()) {
                jdbc.update("INSERT INTO checkout_admission_limits(client_key,window_start,attempts) VALUES(?,?,0) ON CONFLICT DO NOTHING",key,Timestamp.from(now));
                jdbc.queryForObject("SELECT attempts FROM checkout_admission_limits WHERE client_key=? FOR UPDATE",Integer.class,key);
            }
            var bucket=jdbc.queryForMap("SELECT window_start,attempts FROM checkout_admission_limits WHERE client_key=?",client);
            Timestamp window=jdbc.queryForObject("SELECT window_start FROM checkout_admission_limits WHERE client_key=?",Timestamp.class,client);
            boolean reset=window.toInstant().isBefore(now.minusSeconds(900));
            if(!reset&&((Number)bucket.get("attempts")).intValue()>=8) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"Too many new checkouts. Retry an existing checkout or wait a few minutes.");
            int active=jdbc.queryForObject("SELECT COUNT(*) FROM customer_orders WHERE inventory_state='HELD' AND reservation_expires_at>? AND LOWER(customer_email)=?",Integer.class,Timestamp.from(now),email.toLowerCase(Locale.ROOT));
            if(active>=3) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"You already have active checkouts. Complete or let them expire before starting another.");
            jdbc.update("UPDATE checkout_admission_limits SET window_start=?,attempts=? WHERE client_key=?",reset?Timestamp.from(now):window,reset?1:((Number)bucket.get("attempts")).intValue()+1,client);
            jdbc.update("DELETE FROM checkout_admission_limits WHERE window_start<?",Timestamp.from(now.minusSeconds(86400)));
        } catch(java.security.NoSuchAlgorithmException impossible) {throw new IllegalStateException("Checkout limiter is unavailable.");}
    }
    private Variant resolve(OrderItem item) {
        var candidates=jdbc.query("SELECT * FROM product_variants WHERE product_id=? AND size=? AND colour=? AND active=TRUE FOR UPDATE",this::map,item.getProductId(),item.getSize(),item.getColour());
        if(candidates.isEmpty()) throw new IllegalArgumentException("This size and colour is not stocked: "+item.getProductName());
        Variant v=candidates.getFirst();
        if(item.getVariantId()!=null&&!item.getVariantId().equals(v.id())) throw new IllegalArgumentException("The variant does not match this product and options.");
        return v;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void reserve(CustomerOrder order) {
        lockProducts(order);
        if("HELD".equals(order.getInventoryState())) {
            if(order.getReservationExpiresAt()!=null&&order.getReservationExpiresAt().isAfter(Instant.now())) return;
            release(order,"EXPIRED");
        }
        var selected=new LinkedHashMap<OrderItem,Variant>();
        var wanted=new TreeMap<Long,Integer>();
        for(var item:order.getItems().stream().sorted(Comparator.comparing(OrderItem::getProductId).thenComparing(OrderItem::getSize).thenComparing(OrderItem::getColour)).toList()) {
            var product=jdbc.queryForMap("SELECT inventory_status,demo FROM products WHERE id=?",item.getProductId());
            if((Boolean.TRUE.equals(product.get("demo"))&&!allowDemo)||"UNASSIGNED".equals(product.get("inventory_status")))
                throw new IllegalArgumentException("Stock must be verified before this product can be purchased.");
            Variant v=resolve(item); selected.put(item,v); wanted.merge(v.id(),item.getQuantity(),Integer::sum);
        }
        for(var v:selected.values()) if(wanted.get(v.id())>v.available()) throw new IllegalArgumentException("Not enough stock for variant "+v.sku()+".");
        Instant expiry=Instant.now().plusSeconds(holdMinutes*60L);
        for(var entry:selected.entrySet()) {
            var item=entry.getKey();var v=entry.getValue();
            item.setVariantId(v.id());item.setVariantSku(v.sku());
            int updated=jdbc.update("UPDATE product_variants SET reserved=reserved+?,version=version+1 WHERE id=? AND on_hand-reserved>=?",item.getQuantity(),v.id(),item.getQuantity());
            if(updated!=1) throw new IllegalArgumentException("Stock changed; please try checkout again.");
            int changed=jdbc.update("UPDATE inventory_reservations SET variant_id=?,quantity=?,state='HELD',expires_at=?,updated_at=CURRENT_TIMESTAMP WHERE order_item_id=?",v.id(),item.getQuantity(),Timestamp.from(expiry),item.getId());
            if(changed==0) jdbc.update("INSERT INTO inventory_reservations(order_id,order_item_id,variant_id,quantity,state,expires_at) VALUES(?,?,?,?,'HELD',?)",order.getId(),item.getId(),v.id(),item.getQuantity(),Timestamp.from(expiry));
            movement(item.getProductId(),v.id(),order.getId(),"HOLD",item.getQuantity(),"checkout","Checkout reservation");
        }
        order.setInventoryState("HELD");order.setReservationExpiresAt(expiry); refresh(order);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void sync(CustomerOrder order) {
        if("NOT_TRACKED".equals(order.getStockState())) return;
        if("CANCELLED".equals(order.getFulfillmentStatus())||"REJECTED".equals(order.getAcceptanceStatus())) {
            boolean late="PAID".equals(order.getPaymentStatus())&&Set.of("RELEASED","EXPIRED","RECOVERY_REQUIRED").contains(order.getInventoryState());
            boolean cancelledPaid="PAID".equals(order.getPaymentStatus())&&!late;
            release(order,"RELEASED");if(late) order.setInventoryState("RECOVERY_REQUIRED");else if(cancelledPaid) order.setInventoryState("CANCELLED_PAID");return;
        }
        if(!"PAID".equals(order.getPaymentStatus())&&!Set.of("PACKED","SHIPPED","IN_TRANSIT","DELIVERED").contains(order.getFulfillmentStatus())) return;
        if("CONSUMED".equals(order.getInventoryState())) return;
        // Historical allocations have no verified variant identity. Preserve them until a real return/count.
        if("LEGACY".equals(order.getInventoryState())&&order.getItems().stream().allMatch(i->i.getAllocatedQuantity()>=i.getQuantity())) return;
        lockProducts(order);
        if("HELD".equals(order.getInventoryState())&&order.getReservationExpiresAt()!=null&&!order.getReservationExpiresAt().isAfter(Instant.now())) release(order,"EXPIRED");
        if(!"HELD".equals(order.getInventoryState())) {
            try {reserve(order);} catch(IllegalArgumentException ex) {order.setInventoryState("RECOVERY_REQUIRED");return;}
        }
        var byId=new HashMap<Long,OrderItem>();order.getItems().forEach(i->byId.put(i.getId(),i));
        for(var hold:holds(order.getId())) if("HELD".equals(hold.state())) {
            if(jdbc.update("UPDATE product_variants SET on_hand=on_hand-?,reserved=reserved-?,version=version+1 WHERE id=? AND reserved>=? AND on_hand>=?",hold.quantity(),hold.quantity(),hold.variantId(),hold.quantity(),hold.quantity())!=1)
                throw new IllegalStateException("Inventory reservation is inconsistent; operations review required.");
            jdbc.update("UPDATE inventory_reservations SET state='CONSUMED',updated_at=CURRENT_TIMESTAMP WHERE id=?",hold.id());
            var item=byId.get(hold.itemId());item.setAllocatedQuantity(hold.quantity());
            movement(item.getProductId(),hold.variantId(),order.getId(),"CONSUME",-hold.quantity(),"payment","Reservation consumed once");
        }
        orders.claimStockDeduction(order.getId());order.setInventoryState("CONSUMED");refresh(order);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void release(CustomerOrder order,String state) {
        lockProducts(order);
        var byId=new HashMap<Long,OrderItem>();order.getItems().forEach(i->byId.put(i.getId(),i));
        var reservations=holds(order.getId());
        for(var hold:reservations) {
            var item=byId.get(hold.itemId());
            if("HELD".equals(hold.state())) {
                jdbc.update("UPDATE product_variants SET reserved=reserved-?,version=version+1 WHERE id=?",hold.quantity(),hold.variantId());
                movement(item.getProductId(),hold.variantId(),order.getId(),state,-hold.quantity(),"system","Reservation released");
            } else if("CONSUMED".equals(hold.state())&&"RELEASED".equals(state)) {
                jdbc.update("UPDATE product_variants SET on_hand=on_hand+?,version=version+1 WHERE id=?",hold.quantity(),hold.variantId());
                item.setAllocatedQuantity(0);
                movement(item.getProductId(),hold.variantId(),order.getId(),"RESTOCK",hold.quantity(),"operations","Undispatched order cancelled");
            } else continue;
            jdbc.update("UPDATE inventory_reservations SET state=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",state,hold.id());
        }
        if(reservations.isEmpty()&&"RELEASED".equals(state)&&orders.releaseStockDeduction(order.getId())==1) {
            for(var item:order.getItems()) if(item.getAllocatedQuantity()>0) {
                jdbc.update("UPDATE products SET unassigned_quantity=unassigned_quantity+? WHERE id=?",item.getAllocatedQuantity(),item.getProductId());
                movement(item.getProductId(),null,order.getId(),"LEGACY_RETURN",item.getAllocatedQuantity(),"operations","Returned to unassigned stock; count required");item.setAllocatedQuantity(0);
            }
        } else if("RELEASED".equals(state)) orders.releaseStockDeduction(order.getId());
        order.setInventoryState(state);refresh(order);
    }
    @Transactional
    public void expire(Long orderId) {
        var order=orders.findForPaymentUpdate(orderId).orElse(null);
        if(order==null||"PAID".equals(order.getPaymentStatus())) return;
        if("HELD".equals(order.getInventoryState())&&order.getReservationExpiresAt()!=null&&!order.getReservationExpiresAt().isAfter(Instant.now())) release(order,"EXPIRED");
    }
    public List<Long> expiredOrders() {return jdbc.queryForList("SELECT DISTINCT order_id FROM inventory_reservations WHERE state='HELD' AND expires_at<=CURRENT_TIMESTAMP ORDER BY order_id LIMIT 50",Long.class);}
    @Transactional
    public void count(Long productId,Long variantId,String sku,String size,String colour,int onHand,boolean active,long expectedVersion,String actor,String reason) {
        var product=jdbc.queryForMap("SELECT id,sizes_json,colours_json,unassigned_quantity,demo FROM products WHERE id=? FOR UPDATE",productId);
        if(onHand<0||onHand>1000000||reason==null||reason.isBlank()||reason.length()>300||sku==null||!sku.matches("[A-Za-z0-9_-]{1,80}")) throw new IllegalArgumentException("Enter a valid SKU, nonnegative count and stocktake reason.");
        try {
            boolean validSize=false,validColour=false;
            for(var s:json.readTree((String)product.get("sizes_json"))) if(s.asText().equals(size)) validSize=true;
            for(var c:json.readTree((String)product.get("colours_json"))) if(c.path("name").asText().equals(colour)) validColour=true;
            if(!validSize||!validColour) throw new IllegalArgumentException("Choose a size and colour declared on this product.");
        } catch(com.fasterxml.jackson.core.JsonProcessingException ex) {throw new IllegalArgumentException("Correct the product's size and colour options first.");}
        int delta=onHand;
        if(variantId==null) {
            if(!jdbc.queryForList("SELECT id FROM product_variants WHERE sku=? OR (product_id=? AND size=? AND colour=?)",Long.class,sku,productId,size,colour).isEmpty()) throw new IllegalArgumentException("This SKU or variant already exists.");
            jdbc.update("INSERT INTO product_variants(product_id,sku,size,colour,on_hand,active) VALUES(?,?,?,?,?,?)",productId,sku,size,colour,onHand,active);
            variantId=jdbc.queryForObject("SELECT id FROM product_variants WHERE sku=?",Long.class,sku);
        } else {
            var existing=jdbc.query("SELECT * FROM product_variants WHERE id=? AND product_id=? FOR UPDATE",this::map,variantId,productId);
            if(existing.isEmpty()) throw new IllegalArgumentException("Variant not found for this product.");
            var old=existing.getFirst();
            if(old.version()!=expectedVersion) throw new IllegalArgumentException("Stock changed since this form loaded. Reload before counting.");
            if(!old.sku().equals(sku)||!old.size().equals(size)||!old.colour().equals(colour)) throw new IllegalArgumentException("Variant identity cannot be changed; create a new SKU.");
            if(onHand<old.reserved()||(!active&&old.reserved()>0)) throw new IllegalArgumentException("Reserved stock cannot be removed or disabled.");
            delta=onHand-old.onHand();
            jdbc.update("UPDATE product_variants SET on_hand=?,active=?,version=version+1 WHERE id=?",onHand,active,variantId);
        }
        int transferred=Math.min(Math.max(delta,0),((Number)product.get("unassigned_quantity")).intValue());
        jdbc.update("UPDATE products SET unassigned_quantity=unassigned_quantity-?,inventory_status=? WHERE id=?",transferred,Boolean.TRUE.equals(product.get("demo"))?"SYNTHETIC":"VERIFIED",productId);
        movement(productId,variantId,null,"STOCKTAKE",delta,actor,reason);refresh(productId);
    }
    public List<Map<String,Object>> movements(Long productId) {return jdbc.queryForList("SELECT operation,quantity,actor,reason,created_at FROM inventory_movements WHERE product_id=? ORDER BY id DESC LIMIT 20",productId);}
    private void refresh(CustomerOrder order) {order.getItems().stream().map(OrderItem::getProductId).distinct().forEach(this::refresh);}
    private void refresh(Long productId) {jdbc.update("UPDATE products SET stock_quantity=(SELECT COALESCE(SUM(on_hand-reserved),0) FROM product_variants WHERE product_id=? AND active=TRUE) WHERE id=?",productId,productId);}
    private void movement(Long product,Long variant,Long order,String operation,int quantity,String actor,String reason) {
        jdbc.update("INSERT INTO inventory_movements(product_id,variant_id,order_id,operation,quantity,actor,reason) VALUES(?,?,?,?,?,?,?)",product,variant,order,operation,quantity,actor,reason);
    }
}
