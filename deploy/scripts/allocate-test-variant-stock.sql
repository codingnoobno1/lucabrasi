-- One-time, user-authorized TEST allocation. These are not physical stock counts.
-- Refuses to run if the original unassigned pool or variant state has changed.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';
DO $$
DECLARE
    product_row RECORD;
    variant_row RECORD;
    new_variant_id BIGINT;
    expected_units INTEGER := 169;
BEGIN
    PERFORM id FROM products WHERE NOT demo ORDER BY id FOR UPDATE;
    IF (SELECT COUNT(*) FROM products WHERE NOT demo) <> 5
       OR (SELECT COALESCE(SUM(unassigned_quantity),0) FROM products WHERE NOT demo) <> expected_units
       OR EXISTS (SELECT 1 FROM product_variants v JOIN products p ON p.id=v.product_id WHERE NOT p.demo)
       OR EXISTS (SELECT 1 FROM products WHERE NOT demo AND (inventory_status <> 'UNASSIGNED' OR stock_quantity <> 0)) THEN
        RAISE EXCEPTION 'Original unassigned inventory changed; inspect before allocating test stock';
    END IF;
    FOR product_row IN SELECT id,sku_code,unassigned_quantity,sizes_json,colours_json FROM products WHERE NOT demo ORDER BY id LOOP
        FOR variant_row IN
            WITH options AS (
                SELECT s.value AS size,c.value->>'name' AS colour,s.ordinality AS size_index,c.ordinality AS colour_index
                FROM jsonb_array_elements_text(product_row.sizes_json::jsonb) WITH ORDINALITY s(value,ordinality)
                CROSS JOIN jsonb_array_elements(product_row.colours_json::jsonb) WITH ORDINALITY c(value,ordinality)
            ), shuffled AS (
                SELECT *,ROW_NUMBER() OVER (ORDER BY random()) AS allocation_order,COUNT(*) OVER () AS option_count FROM options
            )
            SELECT *, (product_row.unassigned_quantity / option_count + CASE WHEN allocation_order <= product_row.unassigned_quantity % option_count THEN 1 ELSE 0 END)::INTEGER AS units
            FROM shuffled ORDER BY size_index,colour_index
        LOOP
            INSERT INTO product_variants(product_id,sku,size,colour,on_hand,reserved,active,version)
            VALUES(product_row.id,product_row.sku_code||'-S'||variant_row.size_index||'-C'||variant_row.colour_index,variant_row.size,variant_row.colour,variant_row.units,0,TRUE,0)
            RETURNING id INTO new_variant_id;
            INSERT INTO inventory_movements(product_id,variant_id,operation,quantity,actor,reason)
            VALUES(product_row.id,new_variant_id,'STOCKTAKE',variant_row.units,'authorized-test-allocation',
                'Synthetic size/colour allocation for Azure buying tests, authorized by owner. Replace with physical counts before fulfilment.');
        END LOOP;
        UPDATE products SET unassigned_quantity=0,inventory_status='VERIFIED',
            stock_quantity=(SELECT SUM(on_hand-reserved) FROM product_variants WHERE product_id=product_row.id AND active)
        WHERE id=product_row.id;
    END LOOP;
    IF (SELECT SUM(on_hand) FROM product_variants v JOIN products p ON p.id=v.product_id WHERE NOT p.demo) <> expected_units THEN
        RAISE EXCEPTION 'Allocation did not preserve total stock';
    END IF;
END $$;
SELECT p.id,p.name,p.stock_quantity,p.unassigned_quantity,COUNT(v.id) AS variants
FROM products p JOIN product_variants v ON v.product_id=p.id WHERE NOT p.demo GROUP BY p.id ORDER BY p.id;
COMMIT;
