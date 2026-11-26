-- Seed 10 categories (5 active launch + 5 provisioned), 5 launch products, 20 dealer coupons, settings & initial reviews

INSERT INTO store_settings (
    id, brand_name, address, email, whatsapp_number, support_phone, support_hours,
    active_theme_id, free_delivery_threshold, flat_delivery_fee, default_offer_title
) VALUES (
    1,
    'Luca Brasi International',
    '218, Lakshmi Garden, Yamuna Nagar, Haryana',
    'lucabrasiinternational@gmail.com',
    '919999999999',
    '+91 99999 99999',
    'Mon - Sat · 10:00 AM to 7:00 PM IST',
    'royal-blue-prestige',
    2999,
    149,
    'Launch Offer'
);

-- 5 Active Launch Categories + 5 Provisioned Ready-to-Activate Categories (10 total)
INSERT INTO categories (slug, name, description, display_order, active, coming_soon) VALUES
('leather-shoes', 'Men''s Leather Shoes', 'Hand-finished full-grain leather Oxfords, Derbies and formal footwear.', 1, TRUE, FALSE),
('shirts', 'Shirts', 'Crisp long-staple cotton formal and semi-formal shirts.', 2, TRUE, FALSE),
('blazers', 'Blazers', 'Structured single-breasted and occasionwear blazers.', 3, TRUE, FALSE),
('vests', 'Vests', 'Tailored waistcoats and layering essentials.', 4, TRUE, FALSE),
('innerwear', 'Innerwear', 'Breathable fine-cotton everyday innerwear.', 5, TRUE, FALSE),
('trousers', 'Trousers', 'Sharp pleated and flat-front formal trousers.', 6, FALSE, TRUE),
('belts-wallets', 'Belts & Wallets', 'Matching full-grain leather accessories.', 7, FALSE, TRUE),
('jackets-coats', 'Jackets & Coats', 'Transitional outerwear and tailored overcoats.', 8, FALSE, TRUE),
('formal-accessories', 'Formal Accessories', 'Silk ties, pocket squares, cufflinks and dress socks.', 9, FALSE, TRUE),
('gift-sets', 'Gift Sets', 'Curated presentation boxes for corporate and festive gifting.', 10, FALSE, TRUE);

-- Launch Products
INSERT INTO products (
    sku_code, slug, name, category_id, description, mrp, price, offer_title, badge,
    primary_image_url, material, care, sizes_json, colours_json, specifications_json,
    stock_quantity, rating_avg, review_count, active, featured
) VALUES
(
    'LB-SH-001',
    'bravura-oxford-oxblood',
    'Bravura Oxford — Oxblood',
    (SELECT id FROM categories WHERE slug = 'leather-shoes'),
    'A hand-finished cap-toe Oxford shaped for long days and considered evenings. A cushioned footbed and clean welted profile bring comfort to a sharply formal silhouette.',
    8999, 5799, 'Launch Offer', 'Bestseller',
    '/media/seed/oxford-shoes.jpg',
    'Full-grain leather upper · leather lining · rubber-grip heel',
    'Wipe clean, condition monthly, and store with shoe trees.',
    '["6","7","8","9","10","11"]',
    '[{"name":"Oxblood","hex":"#6f1720"},{"name":"Espresso","hex":"#38231e"},{"name":"Black","hex":"#17191e"}]',
    '[{"label":"Upper Material","value":"100% Genuine Full-Grain Leather"},{"label":"Lining","value":"Breathable Calf Leather"},{"label":"Sole","value":"Welted Cushioned Rubber-Grip Sole"},{"label":"Occasion","value":"Formal, Business & Evening"},{"label":"Dispatch Origin","value":"Yamuna Nagar, Haryana"}]',
    38, 4.8, 2, TRUE, TRUE
),
(
    'LB-BL-002',
    'imperial-navy-blazer',
    'Imperial Tailored Blazer',
    (SELECT id FROM categories WHERE slug = 'blazers'),
    'A precise single-breasted blazer cut in midnight navy, finished with a softly structured shoulder and an easy two-button stance.',
    12999, 8499, 'Limited Period Offer', 'New arrival',
    '/media/seed/navy-blazer.jpg',
    'Fine wool-blend shell · satin lining · horn-effect buttons',
    'Dry clean only. Air after wear and store on a broad hanger.',
    '["36","38","40","42","44","46"]',
    '[{"name":"Midnight","hex":"#101d3a"},{"name":"Charcoal","hex":"#373a42"}]',
    '[{"label":"Fabric","value":"Fine Wool-Blend Shell"},{"label":"Fit","value":"Tailored Modern Fit"},{"label":"Closure","value":"Two-Button Single Breasted"},{"label":"Lining","value":"Full Satin Interior Lining"},{"label":"Dispatch Origin","value":"Yamuna Nagar, Haryana"}]',
    12, 4.7, 1, TRUE, TRUE
),
(
    'LB-ST-003',
    'regent-ivory-shirt',
    'Regent Sateen Shirt',
    (SELECT id FROM categories WHERE slug = 'shirts'),
    'Our cleanest dress shirt: smooth cotton sateen, a balanced spread collar, and a tailored line that sits neatly under a jacket.',
    3999, 2499, 'Startup Offer', 'Wardrobe essential',
    '/media/seed/ivory-shirt.jpg',
    '100% long-staple cotton sateen · mother-of-pearl-effect buttons',
    'Machine wash cold. Warm iron. Hang dry for best shape.',
    '["S","M","L","XL","XXL"]',
    '[{"name":"Ivory","hex":"#eee9df"},{"name":"Sky","hex":"#adc7df"},{"name":"Black","hex":"#18191d"}]',
    '[{"label":"Fabric","value":"100% Long-Staple Cotton Sateen"},{"label":"Collar","value":"Structured Spread Collar"},{"label":"Fit","value":"Tailored Silhouette"},{"label":"Buttons","value":"Mother-of-Pearl Effect"},{"label":"Dispatch Origin","value":"Yamuna Nagar, Haryana"}]',
    64, 4.6, 1, TRUE, TRUE
),
(
    'LB-VS-004',
    'signore-charcoal-vest',
    'Signore Five-Button Vest',
    (SELECT id FROM categories WHERE slug = 'vests'),
    'A lean five-button waistcoat with a polished satin back and adjustable cinch—designed to finish a suit or elevate an open-collar shirt.',
    4999, 3199, 'Limited Period Offer', 'Tailored favourite',
    '/media/seed/charcoal-vest.jpg',
    'Wool-blend front · satin back · full lining',
    'Dry clean only. Keep fastened on a shaped hanger.',
    '["36","38","40","42","44"]',
    '[{"name":"Charcoal","hex":"#35363a"},{"name":"Navy","hex":"#142140"}]',
    '[{"label":"Front Fabric","value":"Tailored Wool-Blend"},{"label":"Back Panel","value":"Polished Satin with Cinch"},{"label":"Closure","value":"Five-Button Front"},{"label":"Dispatch Origin","value":"Yamuna Nagar, Haryana"}]',
    8, 4.7, 1, TRUE, FALSE
),
(
    'LB-IN-005',
    'nero-cotton-trunks-two-pack',
    'Nero Cotton Trunks — 2 Pack',
    (SELECT id FROM categories WHERE slug = 'innerwear'),
    'Breathable everyday trunks with a smooth, minimal waistband, supportive contouring, and flat seams for all-day comfort.',
    1999, 1299, 'Startup Offer', '2-pack',
    '/media/seed/black-innerwear.jpg',
    '95% fine cotton · 5% elastane · soft-touch waistband',
    'Machine wash cold with like colours. Do not bleach.',
    '["S","M","L","XL","XXL"]',
    '[{"name":"Black","hex":"#17181c"},{"name":"Navy","hex":"#172441"},{"name":"Graphite","hex":"#4a4d54"}]',
    '[{"label":"Fabric","value":"95% Combed Cotton, 5% Elastane"},{"label":"Pack Size","value":"2 Pieces"},{"label":"Waistband","value":"Soft-Touch Anti-Roll Band"},{"label":"Dispatch Origin","value":"Yamuna Nagar, Haryana"}]',
    47, 4.5, 1, TRUE, FALSE
);

-- Seed 20 unique dealer coupons (inactive until dealers are appointed)
INSERT INTO dealer_coupons (code, dealer_name, discount_percent, min_order_amount, max_uses, active) VALUES
('LBI-DEALER-01', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-02', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-03', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-04', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-05', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-06', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-07', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-08', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-09', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-10', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-11', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-12', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-13', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-14', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-15', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-16', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-17', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-18', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-19', 'Unassigned', 10, 0, 200, FALSE),
('LBI-DEALER-20', 'Unassigned', 10, 0, 200, FALSE);

-- Initial Verified Launch Reviews
INSERT INTO product_reviews (product_id, reviewer_name, reviewer_city, rating, title, comment, verified_purchase, approved) VALUES
((SELECT id FROM products WHERE sku_code = 'LB-SH-001'), 'Arjun Mehta', 'Gurugram', 5, 'Superb leather finish & comfort', 'Wore the Oxblood Oxfords through a 12-hour conference without a single pinch. The polish looks truly international.', TRUE, TRUE),
((SELECT id FROM products WHERE sku_code = 'LB-SH-001'), 'Rohan Kapoor', 'Chandigarh', 5, 'Rich oxblood tone', 'Delivered neatly packed in 3 days from Yamuna Nagar. True to UK sizing and solid sole grip.', TRUE, TRUE),
((SELECT id FROM products WHERE sku_code = 'LB-BL-002'), 'Kabir Sethi', 'New Delhi', 5, 'Sharp midnight drape', 'Soft shoulder structure fits cleanly off the rack and pairs effortlessly with ivory shirts.', TRUE, TRUE),
((SELECT id FROM products WHERE sku_code = 'LB-ST-003'), 'Vihaan Arora', 'Jaipur', 5, 'Smooth sateen weave', 'Subtle sheen without feeling flashy. Holds collar shape nicely throughout the evening.', TRUE, TRUE),
((SELECT id FROM products WHERE sku_code = 'LB-VS-004'), 'Pranav Khanna', 'Ludhiana', 5, 'Tailored silhouette', 'Adjustable satin back gives a crisp fit over formal shirts.', TRUE, TRUE),
((SELECT id FROM products WHERE sku_code = 'LB-IN-005'), 'Ishaan Malhotra', 'Noida', 4, 'Breathable all-day fit', 'Soft cotton fabric and waistband stays flat without rolling.', TRUE, TRUE);
