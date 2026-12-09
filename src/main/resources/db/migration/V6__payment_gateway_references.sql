ALTER TABLE customer_orders ADD COLUMN payment_provider VARCHAR(16) NOT NULL DEFAULT 'RAZORPAY';
ALTER TABLE customer_orders ADD COLUMN provider_order_id VARCHAR(80);
ALTER TABLE customer_orders ADD COLUMN provider_payment_id VARCHAR(80);
UPDATE customer_orders SET provider_order_id = razorpay_order_id, provider_payment_id = razorpay_payment_id;
CREATE UNIQUE INDEX uq_order_gateway_reference ON customer_orders(payment_provider, provider_order_id);

ALTER TABLE payment_events ADD COLUMN payment_provider VARCHAR(16) NOT NULL DEFAULT 'RAZORPAY';
ALTER TABLE payment_events ADD COLUMN provider_order_id VARCHAR(80);
ALTER TABLE payment_events ADD COLUMN provider_payment_id VARCHAR(80);
UPDATE payment_events SET provider_order_id = razorpay_order_id, provider_payment_id = razorpay_payment_id;
