package com.neora.order.admin;

import com.neora.order.ordering.*;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresWorkspaceReportTest {
    PostgresTestDatabase db;WorkspaceReportsController api;OrderRepository orders;
    final AuthenticatedUser actor=new AuthenticatedUser("admin","admin@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("workspace");db.context().register(WorkspaceReportsController.class,OrderRepository.class);db.context().refresh();api=db.context().getBean(WorkspaceReportsController.class);orders=db.context().getBean(OrderRepository.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    void order(String id,String user,String status,String date,int total){
        new org.springframework.transaction.support.TransactionTemplate(db.context().getBean(org.springframework.transaction.PlatformTransactionManager.class)).executeWithoutResult(tx->{
        db.jdbc().update("INSERT INTO ordering.orders(id,user_id,status,inventory_state,subtotal,shipping_fee,discount,total,payment_type,recipient_name,phone,address_line,created_at,updated_at) VALUES (?,?,?,'PENDING',?,0,0,?,'COD','Khách thử','0901234567','Phường 1, Hà Nội',?,?)",id,user,status,total,total,Timestamp.from(Instant.parse(date)),Timestamp.from(Instant.parse(date)));
        db.jdbc().update("INSERT INTO ordering.order_items(order_id,position,user_id,active,product_id,title,quantity,unit_price,subtotal) VALUES (?,0,?,true,'p','Sản phẩm',1,?,?)",id,user,total,total);
        });
    }
    @SuppressWarnings("unchecked") @Test void reportUsesRealCodEvidenceAndZeroFillsDays(){
        order("delivered","buyer","DELIVERED","2026-12-01T23:30:00Z",1000);
        order("pending","buyer","PENDING","2026-12-02T23:59:59Z",2000);
        order("outside","buyer","PENDING","2026-12-03T00:00:00Z",9000);
        order("abandoned","buyer","ABANDONED","2026-12-01T00:00:00Z",5000);
        db.jdbc().update("UPDATE payment.cod_collections SET status='COLLECTED',amount_collected=amount_due,collection_reference='receipt',collected_by='admin',collected_at='2026-12-02T03:00:00Z' WHERE order_id='delivered'");
        db.jdbc().update("INSERT INTO admin.manual_orders(order_id,created_by) VALUES ('pending','admin')");
        var report=(Map<String,Object>)api.report(actor,LocalDate.parse("2026-12-01"),LocalDate.parse("2026-12-02"));
        var summary=(Map<String,Object>)report.get("current");assertThat(summary.get("orders")).isEqualTo(2L);assertThat(((Number)summary.get("collected")).intValue()).isEqualTo(1000);assertThat(summary.get("customers")).isEqualTo(1L);
        var daily=(List<Map<String,Object>>)report.get("daily");assertThat(daily).hasSize(2);assertThat(((Number)daily.getFirst().get("collected")).intValue()).isZero();assertThat(((Number)daily.getLast().get("collected")).intValue()).isEqualTo(1000);
        var previous=(List<Map<String,Object>>)report.get("previousDaily");assertThat(previous).hasSize(2).allSatisfy(row->assertThat(((Number)row.get("orders")).intValue()).isZero());
        assertThat((List<?>)report.get("channels")).hasSize(2);
        var customer=(List<Map<String,Object>>)api.customers(actor,"buyer,no-orders");assertThat(customer).filteredOn(row->row.get("user_id").equals("no-orders")).singleElement().satisfies(row->assertThat(row.get("order_count")).isEqualTo(0L));
        assertThat((List<?>)api.productSales(actor)).hasSize(1);
        var search=orders.searchVisible(0,20,"",OrderStatus.PENDING,"buyer","COD",LocalDate.parse("2026-12-01"),LocalDate.parse("2026-12-02"));
        assertThat(search.content()).singleElement().satisfies(row->assertThat(row.id()).isEqualTo("pending"));assertThat(search.summary().statusCounts()).containsEntry("DELIVERED",1L).containsEntry("PENDING",1L);
    }
    @Test void rejectsReversedOrExcessiveRangesAndCustomerIds(){
        assertThatThrownBy(()->api.report(actor,LocalDate.parse("2026-12-02"),LocalDate.parse("2026-12-01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->api.report(actor,LocalDate.parse("2025-01-01"),LocalDate.parse("2026-12-01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->api.customers(actor,",")).isInstanceOf(IllegalArgumentException.class);
    }

    @SuppressWarnings("unchecked") @Test void explicitQaScopeFiltersReportsCodCrmSearchAndKeepsOrderHistory(){
        String suffix=UUID.randomUUID().toString(),real="qa-looking-business-"+suffix,qa="fixture-"+suffix;
        String realOrder="real-"+suffix,qaOrder="qa-"+suffix;
        order(realOrder,real,"DELIVERED","2034-02-01T12:00:00Z",100);
        order(qaOrder,qa,"DELIVERED","2034-02-01T13:00:00Z",900);
        db.jdbc().update("INSERT INTO reporting.test_accounts(user_id,reason,classified_by) VALUES (?,'Disposable fixture','test')",qa);
        for(String id:List.of(realOrder,qaOrder))db.jdbc().update("UPDATE payment.cod_collections SET status='COLLECTED',amount_collected=amount_due,collection_reference=?,collected_by='test',collected_at='2034-02-01T15:00:00Z' WHERE order_id=?",id,id);
        var from=LocalDate.of(2034,2,1);var to=from.plusDays(1);
        for(var scope:com.neora.shared.admin.ReportDataScope.values()){
            var report=(Map<String,Object>)api.report(actor,from,to,scope);
            var current=(Map<String,Object>)report.get("current");
            long count=scope==com.neora.shared.admin.ReportDataScope.ALL?2:1;
            int money=switch(scope){case BUSINESS->100;case QA->900;case ALL->1000;};
            assertThat(current.get("orders")).isEqualTo(count);assertThat(((Number)current.get("collected")).intValue()).isEqualTo(money);
            assertThat((List<?>)report.get("recentOrders")).hasSize((int)count);
            assertThat(((List<Map<String,Object>>)report.get("daily")).getLast().get("orders")).isEqualTo(0L);
            assertThat(orders.searchVisible(0,100,"",null,null,null,from,to,scope).summary().total()).isEqualTo(count);
            var legacy=(Map<?,?>)new OrderReportsController(db.jdbc()).report(actor,from,to,scope);
            assertThat(((List<Map<String,Object>>)legacy.get("cod")).getFirst().get("receipts")).isEqualTo(count);
        }
        var business=(List<Map<String,Object>>)api.customers(actor,qa,com.neora.shared.admin.ReportDataScope.BUSINESS);
        var qaOnly=(List<Map<String,Object>>)api.customers(actor,qa,com.neora.shared.admin.ReportDataScope.QA);
        assertThat(business.getFirst().get("order_count")).isEqualTo(0L);assertThat(qaOnly.getFirst().get("order_count")).isEqualTo(1L);
        assertThat(orders.findById(qaOrder)).isPresent();
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM ordering.order_events WHERE order_id=?",Long.class,qaOrder)).isPositive();
    }
}
