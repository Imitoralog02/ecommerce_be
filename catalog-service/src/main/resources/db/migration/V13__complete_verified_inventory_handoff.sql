-- Contract only after the transfer tool has compared every source/target row.
-- A populated installation must use split-inventory-payment.ps1, not bootRun.
-- Canonical timestamptz JSON must match the UTC transfer fingerprints even when
-- the maintenance JVM uses the developer's local timezone.
SET LOCAL TIME ZONE 'UTC';
DO $handoff$
DECLARE t record; receipt ops.service_ownership%ROWTYPE; actual jsonb;
        source_count integer:=0; has_business_data boolean:=false;
BEGIN
 SELECT * INTO STRICT receipt FROM ops.service_ownership WHERE module='inventory' FOR UPDATE;
 FOR t IN SELECT schemaname,tablename FROM pg_tables WHERE schemaname='inventory'
     OR (schemaname='flash_sale' AND tablename IN('flash_sale_allocations','flash_sale_reservations'))
     ORDER BY schemaname,tablename LOOP
   EXECUTE format('LOCK TABLE %I.%I IN ACCESS EXCLUSIVE MODE',t.schemaname,t.tablename);
 END LOOP;
 FOR t IN SELECT schemaname,tablename FROM pg_tables WHERE schemaname='inventory'
     OR (schemaname='flash_sale' AND tablename IN('flash_sale_allocations','flash_sale_reservations'))
     ORDER BY schemaname,tablename LOOP
   source_count:=source_count+1;
   EXECUTE format('SELECT jsonb_build_object(''rows'',count(*),''digest'',md5(coalesce(string_agg(md5(to_jsonb(r)::text),'''' ORDER BY md5(to_jsonb(r)::text)),''''))) FROM %I.%I r',t.schemaname,t.tablename) INTO actual;
   IF receipt.owner_service='inventory' THEN
     IF receipt.expected_source->(t.schemaname||'.'||t.tablename) IS DISTINCT FROM actual THEN
       RAISE EXCEPTION 'Inventory handoff proof differs for %.%; no source data removed',t.schemaname,t.tablename;
     END IF;
   ELSIF t.tablename='warehouses' AND t.schemaname='inventory' THEN
     IF EXISTS(SELECT 1 FROM inventory.warehouses WHERE id<>'default' OR name<>'Kho mặc định' OR address<>'' OR position<>0 OR NOT active) THEN has_business_data:=true; END IF;
   ELSIF (actual->>'rows')::bigint>0 THEN has_business_data:=true;
   END IF;
 END LOOP;
 IF receipt.owner_service='inventory' THEN
   IF receipt.manifest_sha256 IS NULL OR receipt.manifest_sha256 !~ '^[a-f0-9]{64}$' OR receipt.verified_at IS NULL
       OR receipt.expected_source IS NULL OR (SELECT count(*) FROM jsonb_object_keys(receipt.expected_source))<>source_count THEN
     RAISE EXCEPTION 'Incomplete inventory handoff proof; source retained';
   END IF;
 ELSIF has_business_data THEN
   RAISE EXCEPTION 'Populated inventory requires verified transfer first. Run scripts/split-inventory-payment.ps1 during maintenance; source retained';
 END IF;
END $handoff$;
DROP TABLE flash_sale.flash_sale_reservations;
DROP TABLE flash_sale.flash_sale_allocations;
DROP SCHEMA inventory CASCADE;
DROP SCHEMA ops CASCADE;
