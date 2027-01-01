package com.neora.payment;

import com.neora.shared.testing.PostgresTestDatabase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
class PaymentEnvironmentMigrationTest {
    @Test void upgradingV1PreservesEveryOldColumnAndMarksHistoricRowsAsSandbox(){
        try(var database=new PostgresTestDatabase("payupgrade","1")){
            var jdbc=database.jdbc();UUID id=UUID.randomUUID();
            jdbc.update("INSERT INTO payment.order_context(order_id,user_id,amount,method,order_status) VALUES('old-order','old-user',199000,'SEPAY_SANDBOX','CANCELLED')");
            jdbc.update("INSERT INTO payment.attempts(id,order_id,request_key,invoice,checkout_token,amount,status,provider_transaction_id,expires_at) VALUES(?,'old-order',?,'old-invoice','old-token',199000,'SUCCEEDED','transaction',CURRENT_TIMESTAMP)",id,UUID.randomUUID());
            jdbc.update("INSERT INTO payment.webhook_receipts(event_key,attempt_id,notification_type,provider_transaction_id,amount,currency) VALUES('ORDER_PAID:transaction',?,'ORDER_PAID','transaction',199000,'VND')",id);
            String attempts=jdbc.queryForObject("SELECT to_jsonb(t)::text FROM payment.attempts t",String.class);
            String receipts=jdbc.queryForObject("SELECT to_jsonb(t)::text FROM payment.webhook_receipts t",String.class);
            var flyway=Flyway.configure().dataSource(database.url(),System.getenv("BUSINESS_TEST_DB_USERNAME"),System.getenv("BUSINESS_TEST_DB_PASSWORD")).schemas("public").locations("classpath:db/migration").load();
            flyway.migrate();flyway.validate();
            assertThat(jdbc.queryForObject("SELECT (to_jsonb(t)-'environment')::text FROM payment.attempts t",String.class)).isEqualTo(attempts);
            assertThat(jdbc.queryForObject("SELECT (to_jsonb(t)-'environment')::text FROM payment.webhook_receipts t",String.class)).isEqualTo(receipts);
            assertThat(jdbc.queryForObject("SELECT environment FROM payment.attempts",String.class)).isEqualTo("SANDBOX");
        }
    }
}
