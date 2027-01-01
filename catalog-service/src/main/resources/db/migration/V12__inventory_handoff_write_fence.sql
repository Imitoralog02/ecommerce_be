-- Expand/contract handoff: source rows are retained as a verified rollback snapshot.
-- Runtime writes go to Inventory. The transfer tool activates this fence only
-- after every copied row/ID has been verified in ecommerce_inventory.
CREATE SCHEMA ops;
CREATE TABLE ops.service_ownership(
 module text PRIMARY KEY,owner_service text NOT NULL,manifest_sha256 text,verified_at timestamptz,expected_source jsonb
);
INSERT INTO ops.service_ownership(module,owner_service) VALUES('inventory','catalog');
CREATE FUNCTION ops.guard_inventory_ownership() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM ops.service_ownership WHERE module='inventory' AND owner_service='inventory') THEN
  RAISE EXCEPTION 'Inventory has moved to inventory-service; legacy source is read-only' USING ERRCODE='23514';
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 RETURN NEW;
END; $$;
DO $$ DECLARE item record; BEGIN
 FOR item IN SELECT schemaname,tablename FROM pg_tables WHERE schemaname='inventory'
  OR (schemaname='flash_sale' AND tablename IN('flash_sale_allocations','flash_sale_reservations')) LOOP
  EXECUTE format('CREATE TRIGGER retired_inventory_writer BEFORE INSERT OR UPDATE OR DELETE ON %I.%I FOR EACH ROW EXECUTE FUNCTION ops.guard_inventory_ownership()',item.schemaname,item.tablename);
 END LOOP;
END; $$;
COMMENT ON TABLE ops.service_ownership IS 'Verified data handoff receipts; no user/payment secrets';
