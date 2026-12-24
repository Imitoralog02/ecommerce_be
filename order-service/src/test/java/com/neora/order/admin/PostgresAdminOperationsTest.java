package com.neora.order.admin;
import com.neora.order.promotion.*;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresAdminOperationsTest {
    PostgresTestDatabase db;AdminPromotionController promos;OrderReportsController reports;AuthenticatedUser actor=new AuthenticatedUser("admin","admin@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("order");db.context().register(PromotionRepository.class,AdminPromotionController.class,OrderReportsController.class);db.context().refresh();promos=db.context().getBean(AdminPromotionController.class);reports=db.context().getBean(OrderReportsController.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    AdminPromotionController.Request input(String code,String title){return new AdminPromotionController.Request(code,title,Promotion.DiscountType.FIXED,BigDecimal.TEN,null,null,null,null,false,10,1);}
    String order(String coupon){String id=UUID.randomUUID().toString();db.jdbc().update("INSERT INTO ordering.orders(id,user_id,status,inventory_state,subtotal,shipping_fee,discount,total,payment_type,coupon_code,created_at,updated_at) VALUES (?,?,'PENDING','PENDING',0,0,0,0,'COD',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,"owner",coupon);return id;}
    @Test void usedVoucherCannotBeRewrittenAndArchivePreservesOrderHistory(){String code="A"+UUID.randomUUID().toString().replace("-","").substring(0,12);promos.create(actor,input(code,"Bản nháp"));assertThat(promos.edit(actor,code,input(code,"Tên mới")).title()).isEqualTo("Tên mới");String order=order(code);assertThatThrownBy(()->promos.edit(actor,code,input(code,"Không sửa"))).isInstanceOf(ConflictException.class);promos.archive(actor,code);assertThat(promos.list(actor)).noneMatch(p->p.code().equals(code));assertThat(db.jdbc().queryForObject("SELECT coupon_code FROM ordering.orders WHERE id=?",String.class,order)).isEqualTo(code);assertThatThrownBy(()->promos.active(actor,code,new AdminPromotionController.Active(true))).isInstanceOf(ConflictException.class);}
    @Test void reportCountsOnlyVerifiedCodReceiptsAndNotesPersist(){String valid=order(null),legacy=order(null);for(String id:List.of(valid,legacy))db.jdbc().update("UPDATE payment.cod_collections SET status='COLLECTED',amount_collected=amount_due,collection_reference=?,collected_by='admin',collected_at=CURRENT_TIMESTAMP,legacy_unverified=? WHERE order_id=?",UUID.randomUUID().toString(),id.equals(legacy),id);var report=(Map<?,?>)reports.report(actor,LocalDate.now(java.time.ZoneOffset.UTC),LocalDate.now(java.time.ZoneOffset.UTC));var rows=(List<?>)report.get("cod");assertThat(rows).hasSize(1);assertThat(((Number)((Map<?,?>)rows.getFirst()).get("receipts")).longValue()).isEqualTo(1);reports.note(actor,valid,new OrderReportsController.Note("Gọi trước khi giao"));assertThat(((Map<?,?>)reports.note(actor,valid)).get("note")).isEqualTo("Gọi trước khi giao");}
    @Test void reportDaysAreCalendarStringsInUtcForOrdersAndCod(){
        String id=order(null);var day=LocalDate.of(2026,2,3);
        var instant=java.sql.Timestamp.from(java.time.Instant.parse("2026-02-03T00:30:00Z"));
        db.jdbc().update("UPDATE ordering.orders SET created_at=? WHERE id=?",instant,id);
        db.jdbc().update("UPDATE payment.cod_collections SET status='COLLECTED',amount_collected=amount_due,collection_reference='QA-UTC',collected_by='admin',collected_at=?,legacy_unverified=false WHERE order_id=?",instant,id);
        var report=(Map<?,?>)reports.report(actor,day,day);
        assertThat((List<?>)report.get("orders")).singleElement().satisfies(row->assertThat(((Map<?,?>)row).get("day")).isEqualTo("2026-02-03"));
        assertThat((List<?>)report.get("cod")).singleElement().satisfies(row->assertThat(((Map<?,?>)row).get("day")).isEqualTo("2026-02-03"));
    }
    @Test void reportsRejectInvalidAndUnboundedRanges(){assertThatThrownBy(()->reports.report(actor,LocalDate.of(2026,1,2),LocalDate.of(2026,1,1))).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->reports.report(actor,LocalDate.of(2026,1,1),LocalDate.of(2028,1,1))).isInstanceOf(IllegalArgumentException.class);}
}
