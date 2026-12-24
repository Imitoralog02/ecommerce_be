package com.neora.customer.admin;
import com.neora.customer.review.*;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.shared.admin.AdminOperations;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresModerationWorkspaceTest {
    PostgresTestDatabase db;ModerationWorkspaceController api;CustomerAdminRepository repo;ReviewRepository reviews;
    final AuthenticatedUser actor=new AuthenticatedUser("admin","admin@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("modworkspace");db.context().registerBean(ObjectMapper.class,()->new ObjectMapper());db.context().register(ModerationWorkspaceController.class,CustomerAdminRepository.class,ReviewRepository.class);db.context().refresh();api=db.context().getBean(ModerationWorkspaceController.class);repo=db.context().getBean(CustomerAdminRepository.class);reviews=db.context().getBean(ReviewRepository.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    @SuppressWarnings("unchecked") @Test void reviewsAndTicketsFilterBeforePaginationAndCountsIgnoreOnlyActiveStatus(){
        for(int i=0;i<23;i++)reviews.create("buyer",UUID.randomUUID().toString(),new ReviewRequest(UUID.randomUUID().toString(),"M","Đen",5,"Đầm đẹp %_!",ReviewRequest.Fit.TRUE_TO_SIZE,null,null,List.of(),true));
        var result=(Map<String,Object>)api.reviews(actor,1,20,"dam dep %_!","",5);assertThat(((AdminOperations.Page<?>)result.get("page")).content()).hasSize(3);assertThat(((Map<?,?>)result.get("summary")).get("total")).isEqualTo(23L);
        assertThat(((AdminOperations.Page<?>)((Map<?,?>)api.reviews(actor,0,20,"dam dep %_!","",1)).get("page")).totalElements()).isZero();
        for(int i=0;i<22;i++)repo.createTicket("buyer",UUID.randomUUID(),new CustomerAdminController.TicketCreate(null,"Đổi size %_!",CustomerAdminController.Topic.PRODUCT,"Xin kiểm tra",List.of()));
        var tickets=(Map<?,?>)api.tickets(actor,1,20,"doi size %_!","OPEN","MEDIUM");assertThat(((AdminOperations.Page<?>)tickets.get("page")).content()).hasSize(2);assertThat(((Map<?,?>)tickets.get("summary")).get("open")).isEqualTo(22L);
        assertThatThrownBy(()->api.reviews(actor,0,20,"","",6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->api.tickets(actor,0,20,"","","URGENT")).isInstanceOf(IllegalArgumentException.class);
    }
}
