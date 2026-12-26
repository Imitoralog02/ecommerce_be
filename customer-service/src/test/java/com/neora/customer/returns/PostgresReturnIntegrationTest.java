package com.neora.customer.returns;

import com.neora.customer.media.*;
import com.neora.shared.error.*;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import static com.neora.customer.returns.ReturnResponse.Status.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresReturnIntegrationTest {
    private PostgresTestDatabase db;
    private ReturnRepository requests;
    private MediaImageRepository media;
    private final byte[] payload={(byte)255,(byte)216,1,2};
    @BeforeAll void connect() {
        db=new PostgresTestDatabase("customer");
        db.context().registerBean(ObjectMapper.class,()->new ObjectMapper());
        db.context().register(ReturnRepository.class);
        db.context().registerBean(MediaImageRepository.class,()->new MediaImageRepository(db.jdbc(),50,50*1024*1024));
        db.context().refresh();requests=db.context().getBean(ReturnRepository.class);media=db.context().getBean(MediaImageRepository.class);
    }
    @AfterAll void cleanup() { if(db!=null) db.close(); }
    String unique() { return UUID.randomUUID().toString(); }
    ReturnRequest input(String order,ReturnRequest.Solution solution,int quantity,List<UUID> photos) {
        return new ReturnRequest(order,List.of(new ReturnRequest.Item("p","M","Đen",quantity,solution==ReturnRequest.Solution.EXCHANGE?"L":null)),ReturnRequest.Reason.SIZE,solution,"Cần kiểm tra đường may",photos);
    }
    ReturnResponse create(String user,UUID key,ReturnRequest input) {
        return requests.create(user,key,input,List.of(new OrderReturnClient.Item("p","Váy","M","Đen",2,BigDecimal.valueOf(100000))),
                input.items().stream().map(i->new ReturnResponse.Item(i.productId(),"Váy",i.selectedSize(),i.selectedColor(),i.quantity(),i.targetSize())).toList(),BigDecimal.valueOf(90000L*input.items().getFirst().quantity()));
    }
    UUID photo(String user,MediaPurpose purpose) { return UUID.fromString(media.create(user,purpose,new ImageNormalizer.Image(payload,1,1)).id()); }
    ReturnController.StatusUpdate update(ReturnResponse.Status next) { return new ReturnController.StatusUpdate(next,"Đã kiểm tra bước xử lý",null,null); }

    @SuppressWarnings("unchecked") @Test void qaRefundIsExcludedByDefaultButOwnedCaseAndAuditRemainVisible(){
        String user=unique();var created=create(user,UUID.randomUUID(),input(unique(),ReturnRequest.Solution.REFUND,1,List.of()));
        UUID id=UUID.fromString(created.id());
        for(var status:List.of(APPROVED,RETURN_IN_TRANSIT,RECEIVED))requests.advance(id,"admin",update(status));
        requests.advance(id,"admin",new ReturnController.StatusUpdate(REFUND_RECORDED,"Kiểm thử hoàn tiền","QA-"+id,BigDecimal.valueOf(1000)));
        db.jdbc().update("INSERT INTO reporting.test_accounts(user_id,reason,classified_by) VALUES (?,'Disposable fixture','test')",user);
        var api=new com.neora.customer.admin.RefundReportController(db.jdbc());
        var actor=new com.neora.shared.security.AuthenticatedUser("admin","admin@example.test","ADMIN");
        var day=java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        java.util.function.ToLongFunction<com.neora.shared.admin.ReportDataScope> total=scope->{var report=(Map<String,Object>)api.report(actor,day,day,scope);return ((List<Map<String,Object>>)report.get("refunds")).stream().mapToLong(row->((Number)row.get("refunded")).longValue()).sum();};
        assertThat(total.applyAsLong(com.neora.shared.admin.ReportDataScope.ALL)-total.applyAsLong(com.neora.shared.admin.ReportDataScope.BUSINESS)).isEqualTo(total.applyAsLong(com.neora.shared.admin.ReportDataScope.QA));
        assertThat(total.applyAsLong(com.neora.shared.admin.ReportDataScope.QA)).isEqualTo(1000);
        assertThat(requests.list(user,null,0,20).totalElements()).isEqualTo(1);
        assertThat(requests.list(user,null,0,20,com.neora.shared.admin.ReportDataScope.BUSINESS).totalElements()).isZero();
        assertThat(requests.get(user,id).events()).hasSize(5);
    }

    @Test void evidenceIsPrivateAndSurvivesDeletingOriginal() {
        String user=unique(),other=unique();UUID original=photo(user,MediaPurpose.RETURN_EVIDENCE);
        var receipt=create(user,UUID.randomUUID(),input(unique(),ReturnRequest.Solution.EXCHANGE,1,List.of(original)));
        UUID id=UUID.fromString(receipt.id()),image=UUID.fromString(receipt.imageIds().getFirst());
        assertThat(requests.image(user,id,image)).isEqualTo(payload);
        assertThatThrownBy(()->requests.image(other,id,image)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(()->requests.get(other,id)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(()->requests.cancel(other,id)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(()->requests.image(user,UUID.randomUUID(),image)).isInstanceOf(NotFoundException.class);
        assertThat(requests.list(other,null,0,20).content()).isEmpty();
        media.delete(user,original);assertThat(requests.image(user,id,image)).isEqualTo(payload);
        assertThat(receipt.events()).hasSize(1);assertThat(receipt.status()).isEqualTo(SUBMITTED);
    }
    @Test void foreignMissingOrReviewImagesRollBackAllRows() {
        String user=unique();UUID own=photo(user,MediaPurpose.RETURN_EVIDENCE),foreign=photo(unique(),MediaPurpose.RETURN_EVIDENCE),review=photo(user,MediaPurpose.REVIEW);
        for(UUID invalid:List.of(foreign,review,UUID.randomUUID())) {
            assertThatThrownBy(()->create(user,UUID.randomUUID(),input(unique(),ReturnRequest.Solution.REFUND,1,List.of(own,invalid)))).isInstanceOf(NotFoundException.class);
        }
        assertThat(requests.list(user,null,0,20).totalElements()).isZero();
    }
    @Test void concurrentRetriesReturnOneRequestAndChangedKeyConflicts() throws Exception {
        String user=unique(),order=unique();UUID key=UUID.randomUUID();var body=input(order,ReturnRequest.Solution.REFUND,1,List.of(photo(user,MediaPurpose.ATTACHMENT)));
        var ids=PostgresTestDatabase.concurrently(IntStream.range(0,6).mapToObj(i->(Callable<String>)()->create(user,key,body).id()).toList());
        assertThat(new HashSet<>(ids)).hasSize(1);assertThat(requests.list(user,order,0,20).totalElements()).isEqualTo(1);
        assertThatThrownBy(()->create(user,key,input(order,ReturnRequest.Solution.REFUND,2,List.of()))).isInstanceOf(ConflictException.class);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM aftersale.evidence WHERE request_id=?",Long.class,UUID.fromString(ids.getFirst()))).isEqualTo(1);
    }
    @Test void concurrentIndependentKeysCannotReturnMoreThanPurchasedAndCancellationReleasesQuantity() throws Exception {
        String user=unique(),order=unique();var body=input(order,ReturnRequest.Solution.EXCHANGE,2,List.of());
        var outcomes=PostgresTestDatabase.concurrently(IntStream.range(0,6).mapToObj(i->(Callable<Boolean>)()-> {
            try { create(user,UUID.randomUUID(),body);return true; } catch(ConflictException expected) { return false; }
        }).toList());
        assertThat(outcomes.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
        var receipt=requests.list(user,order,0,20).content().getFirst(); UUID id=UUID.fromString(receipt.id());
        assertThat(requests.used(user,order,"p","M","Đen")).isEqualTo(2);
        assertThat(requests.cancel(user,id).status()).isEqualTo(CANCELLED);
        assertThat(requests.cancel(user,id).events()).hasSize(2);
        assertThat(requests.used(user,order,"p","M","Đen")).isZero();
        assertThat(create(user,UUID.randomUUID(),body).status()).isEqualTo(SUBMITTED);
    }
    @Test void refundRequiresReceivedGoodsRealReferenceAndBoundedAmountWithIdempotentAudit() {
        String user=unique();var receipt=create(user,UUID.randomUUID(),input(unique(),ReturnRequest.Solution.REFUND,1,List.of()));UUID id=UUID.fromString(receipt.id());
        var settled=new ReturnController.StatusUpdate(REFUND_RECORDED,"Đã đối soát giao dịch ngân hàng","BANK-TEST-REFERENCE",BigDecimal.valueOf(80000));
        assertThatThrownBy(()->requests.advance(id,"admin",settled)).isInstanceOf(ConflictException.class);
        requests.advance(id,"admin",update(APPROVED));
        assertThatThrownBy(()->requests.cancel(user,id)).isInstanceOf(ConflictException.class);
        requests.advance(id,"admin",update(RETURN_IN_TRANSIT));requests.advance(id,"admin",update(RECEIVED));
        assertThatThrownBy(()->requests.advance(id,"admin",update(REFUND_RECORDED))).isInstanceOf(ReturnException.class);
        assertThatThrownBy(()->requests.advance(id,"admin",new ReturnController.StatusUpdate(REFUND_RECORDED,"Đã xử lý","bank",BigDecimal.valueOf(90001)))).isInstanceOf(ReturnException.class);
        var result=requests.advance(id,"admin",settled);assertThat(result.refundAmount()).isEqualByComparingTo("80000");
        assertThat(requests.advance(id,"admin",settled).events()).hasSize(5);
        assertThatThrownBy(()->requests.advance(id,"admin",new ReturnController.StatusUpdate(REFUND_RECORDED,"Đã đối soát giao dịch ngân hàng","OTHER",BigDecimal.valueOf(80000)))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->requests.advance(id,"admin",update(COMPLETED))).isInstanceOf(ConflictException.class);
    }
    @Test void refundReportUsesTheUtcCalendarDayWithoutJdbcTimezoneSerialization(){
        String user=unique();var receipt=create(user,UUID.randomUUID(),input(unique(),ReturnRequest.Solution.REFUND,1,List.of()));
        UUID id=UUID.fromString(receipt.id());
        for(var status:List.of(APPROVED,RETURN_IN_TRANSIT,RECEIVED))requests.advance(id,"admin",update(status));
        requests.advance(id,"admin",new ReturnController.StatusUpdate(REFUND_RECORDED,"QA refund record","QA-UTC",BigDecimal.valueOf(80000)));
        // Only event metadata is adjusted in this disposable DB, to exercise the UTC boundary.
        db.jdbc().update("ALTER TABLE aftersale.events DISABLE TRIGGER USER");
        try {db.jdbc().update("UPDATE aftersale.events SET created_at=? WHERE request_id=? AND status='REFUND_RECORDED'",java.sql.Timestamp.from(java.time.Instant.parse("2026-02-03T00:30:00Z")),id);}
        finally {db.jdbc().update("ALTER TABLE aftersale.events ENABLE TRIGGER USER");}
        var controller=new com.neora.customer.admin.RefundReportController(db.jdbc());
        var actor=new com.neora.shared.security.AuthenticatedUser("admin","qa@example.test","ADMIN");
        var report=(Map<?,?>)controller.report(actor,java.time.LocalDate.of(2026,2,3),java.time.LocalDate.of(2026,2,3));
        assertThat((List<?>)report.get("refunds")).singleElement().satisfies(row->{
            assertThat(((Map<?,?>)row).get("day")).isEqualTo("2026-02-03");
            assertThat((BigDecimal)((Map<?,?>)row).get("refunded")).isEqualByComparingTo("80000");
        });
    }
    @Test void exchangeHasItsOwnTransitionsAndRejectionAllowsNewRequest() {
        String user=unique(),order=unique();var body=input(order,ReturnRequest.Solution.EXCHANGE,1,List.of());
        UUID rejected=UUID.fromString(create(user,UUID.randomUUID(),body).id()); requests.advance(rejected,"admin",update(REJECTED));
        assertThat(requests.used(user,order,"p","M","Đen")).isZero();
        UUID id=UUID.fromString(create(user,UUID.randomUUID(),body).id());
        requests.advance(id,"admin",update(APPROVED));requests.advance(id,"admin",update(RETURN_IN_TRANSIT));requests.advance(id,"admin",update(RECEIVED));
        assertThatThrownBy(()->requests.advance(id,"admin",update(EXCHANGE_SHIPPED))).isInstanceOf(ReturnException.class);
        requests.advance(id,"admin",new ReturnController.StatusUpdate(EXCHANGE_SHIPPED,"Đã gửi hàng đổi","TRACK-TEST",null));
        var done=requests.advance(id,"admin",update(COMPLETED));assertThat(done.events()).hasSize(6);
        assertThat(done.resolutionReference()).isEqualTo("TRACK-TEST");
        assertThat(requests.list(user,order,0,1).totalPages()).isEqualTo(2);
        assertThat(requests.list(user,order,1,1).content()).hasSize(1);
    }
}
