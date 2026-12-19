-- V8: one-time stock deduction per order, and a limit on delivery code guesses.
ALTER TABLE customer_orders ADD COLUMN stock_state VARCHAR(16) NOT NULL DEFAULT 'PENDING';
ALTER TABLE customer_orders ADD COLUMN delivery_otp_attempts INTEGER NOT NULL DEFAULT 0;

-- Orders already paid or moved on never deducted stock, so leave their stock alone for good.
UPDATE customer_orders SET stock_state = 'NOT_TRACKED'
 WHERE payment_status <> 'PENDING' OR fulfillment_status <> 'CONFIRMED';
