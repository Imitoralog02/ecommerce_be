package com.neora.notification.admin;
import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.Callable;
import static org.assertj.core.api.Assertions.*;
@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresCampaignTest {
    PostgresTestDatabase db;CampaignRepository repo;
    @BeforeAll void start(){db=new PostgresTestDatabase("notification");db.context().registerBean(ObjectMapper.class,()->new ObjectMapper());db.context().register(CampaignRepository.class);db.context().refresh();repo=db.context().getBean(CampaignRepository.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    @Test void parallelSendsCreateExactlyOneInboxEntryPerRecipient()throws Exception{var input=new CampaignController.Draft("NÉORA","Bộ sưu tập mới",false,List.of("a","b"));var key=UUID.randomUUID();String id=repo.create("admin",key,input,input.customerIds()).get("id").toString();assertThat(repo.create("admin",key,input,List.of("different")).get("id")).isEqualTo(id);PostgresTestDatabase.concurrently(java.util.stream.IntStream.range(0,4).mapToObj(i->(Callable<Object>)()->repo.send("admin",id,List.of("a","b"))).toList());assertThat(db.jdbc().queryForObject("SELECT count(*) FROM inbox.notifications",Long.class)).isEqualTo(2);db.jdbc().update("UPDATE inbox.notifications SET is_read=true WHERE user_id='a'");repo.send("admin",id,List.of("a","b"));assertThat(((Number)repo.list(0).stream().filter(row->row.get("id").equals(id)).findFirst().orElseThrow().get("read_count")).longValue()).isEqualTo(1);assertThatThrownBy(()->repo.cancel("admin",id)).isInstanceOf(ConflictException.class);}
    @Test void cancellationAndRecipientChangesDoNotPartiallySend(){var input=new CampaignController.Draft("Test","Thông báo",false,List.of("c"));String id=repo.create("admin",UUID.randomUUID(),input,List.of("c")).get("id").toString();assertThatThrownBy(()->repo.send("admin",id,List.of("other"))).isInstanceOf(ConflictException.class);repo.cancel("admin",id);assertThatThrownBy(()->repo.send("admin",id,List.of("c"))).isInstanceOf(ConflictException.class);assertThat(db.jdbc().queryForObject("SELECT count(*) FROM inbox.notifications WHERE user_id='c'",Long.class)).isZero();}
}
