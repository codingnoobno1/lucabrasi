-- V3: Production hardening — Blob Storage metadata, payment/order uniqueness & idempotency, targeted query indexes

ALTER TABLE product_media ADD COLUMN blob_name VARCHAR(300);
ALTER TABLE product_media ADD COLUMN content_type VARCHAR(100);
ALTER TABLE product_media ADD COLUMN file_size_bytes BIGINT;

ALTER TABLE customer_orders ADD COLUMN idempotency_key VARCHAR(80);
ALTER TABLE customer_orders ADD COLUMN currency VARCHAR(10) NOT NULL DEFAULT 'INR';

CREATE UNIQUE INDEX ux_orders_idempotency_key ON customer_orders(idempotency_key);
CREATE UNIQUE INDEX ux_orders_razorpay_order_id ON customer_orders(razorpay_order_id);
CREATE UNIQUE INDEX ux_orders_razorpay_payment_id ON customer_orders(razorpay_payment_id);

-- Targeted operational & storefront query indexes
CREATE INDEX idx_products_active_cat_price ON products(active, category_id, price);
CREATE INDEX idx_coupons_active_code ON dealer_coupons(active, code);
CREATE INDEX idx_orders_pay_fulfill ON customer_orders(payment_status, fulfillment_status, created_at);
CREATE INDEX idx_orders_tracking ON customer_orders(tracking_number);
CREATE INDEX idx_reviews_product_approved ON product_reviews(product_id, approved, created_at);
CREATE INDEX idx_enquiries_type_status ON enquiries(enquiry_type, status, created_at);
