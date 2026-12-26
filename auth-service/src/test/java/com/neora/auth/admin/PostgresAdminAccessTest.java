package com.neora.auth.admin;

import com.neora.auth.account.*;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.web.server.ResponseStatusException;
import java.net.*;
import java.net.http.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.http.rate-limit.enabled=false","management.health.mail.enabled=false","app.jwt.secret=admin-access-test-secret-of-more-than-32-characters","app.auth.reset-secret=admin-reset-test-secret-of-more-than-32-characters"})
@EnabledIfEnvironmentVariable(named="AUTH_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresAdminAccessTest {
    static PostgresTestDatabase db;
    @DynamicPropertySource static void database(DynamicPropertyRegistry props){db=new PostgresTestDatabase("auth",System.getenv("AUTH_TEST_DB_URL"),System.getenv("AUTH_TEST_DB_USERNAME"),System.getenv("AUTH_TEST_DB_PASSWORD"));props.add("spring.datasource.url",db::url);props.add("spring.datasource.username",()->System.getenv("AUTH_TEST_DB_USERNAME"));props.add("spring.datasource.password",()->System.getenv("AUTH_TEST_DB_PASSWORD"));}
    @Autowired AuthService auth;@Autowired JdbcTemplate jdbc;@Autowired AccountPolicyService policy;@Autowired AdminAccountsController admin;@Autowired Environment environment;
    @AfterAll void close(){if(db!=null)db.close();}
    String account(String role,String scope){String email=UUID.randomUUID()+"@example.test";var user=auth.register(new RegisterRequest(email,"Testing123!","Test account",null)).user();jdbc.update("UPDATE account.users SET role=?,admin_scope=? WHERE id=?",role,scope,user.id());return user.id();}
    AuthenticatedUser principal(String id){var row=jdbc.queryForMap("SELECT * FROM account.users WHERE id=?",id);return new AuthenticatedUser(id,(String)row.get("email"),(String)row.get("role"),((Number)row.get("security_version")).longValue());}
    String token(String id){return auth.login(new LoginRequest(principal(id).email(),"Testing123!")).accessToken();}
    HttpResponse<String> get(String path,String token)throws Exception{return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:"+environment.getProperty("local.server.port")+path)).header("Authorization","Bearer "+token).GET().build(),HttpResponse.BodyHandlers.ofString());}
    HttpResponse<String> write(String method,String path,String token,String body)throws Exception{
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:"+environment.getProperty("local.server.port")+path))
                .header("Authorization","Bearer "+token).header("Content-Type","application/json")
                .method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void staffLifecycleThroughHttpRevokesEveryPreviousSessionAndPreservesTheAccount()throws Exception{
        String owner=account("ADMIN","OWNER"),target=account("CUSTOMER","OWNER"),ownerToken=token(owner),customerToken=token(target);
        String path="/api/v1/admin/staff/"+target;
        assertThat(write("POST","/api/v1/admin/staff",ownerToken,"{\"email\":\""+principal(target).email()+"\",\"scope\":\"SUPPORT\"}").statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/me",customerToken).statusCode()).isEqualTo(401);
        String supportToken=token(target);
        assertThat(get("/api/v1/admin/access",supportToken).body()).contains("SUPPORT");
        assertThat(write("PUT",path,supportToken,"{\"scope\":\"OWNER\",\"enabled\":true}").statusCode()).isEqualTo(403);
        assertThat(write("PUT",path,ownerToken,"{\"scope\":\"CATALOG\",\"enabled\":true}").statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/admin/access",supportToken).statusCode()).isEqualTo(401);
        String catalogToken=token(target);
        assertThat(get("/api/v1/admin/access",catalogToken).body()).contains("CATALOG");
        assertThat(get("/api/v1/admin/customers",catalogToken).statusCode()).isEqualTo(403);
        assertThat(write("DELETE",path,ownerToken,"").statusCode()).isEqualTo(204);
        assertThat(get("/api/v1/admin/access",catalogToken).statusCode()).isEqualTo(401);
        String reverted=token(target);
        assertThat(get("/api/v1/admin/access",reverted).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/me",reverted).statusCode()).isEqualTo(200);
        assertThat(principal(target).role()).isEqualTo("CUSTOMER");
        assertThat(jdbc.queryForList("SELECT action FROM admin.audit_events WHERE resource_id=? ORDER BY created_at,id",String.class,target))
                .containsExactlyInAnyOrder("STAFF_GRANT_SUPPORT","STAFF_UPDATE_CATALOG","STAFF_REVOKE");
        assertThat(get("/api/v1/admin/access",ownerToken).statusCode()).isEqualTo(200);
    }
    @Test void actualHttpPolicyEnforcesStaffScopeAndCustomerRole()throws Exception{
        String id=account("ADMIN","CATALOG"),token=token(id);
        assertThat(get("/api/v1/admin/access",token).statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/admin/customers",token).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/admin/staff",token).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/admin/access",token(account("CUSTOMER","OWNER"))).statusCode()).isEqualTo(403);
    }
    @Test void lockingAndRoleChangeRevokeExistingAccessAndRefreshSessions()throws Exception{
        String owner=account("ADMIN","OWNER"),customer=account("CUSTOMER","OWNER"),old=token(customer);
        assertThat(get("/api/v1/me",old).statusCode()).isEqualTo(200);
        admin.enabled(principal(owner),customer,new AdminAccountsController.Enabled(false));
        assertThat(get("/api/v1/me",old).statusCode()).isEqualTo(401);
        assertThatThrownBy(()->token(customer)).isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        admin.enabled(principal(owner),customer,new AdminAccountsController.Enabled(true));
        assertThat(get("/api/v1/me",old).statusCode()).isEqualTo(401);
        assertThat(get("/api/v1/me",token(customer)).statusCode()).isEqualTo(200);
        String next=token(customer);admin.grant(principal(owner),new AdminAccountsController.StaffGrant(principal(customer).email(),AdminAccountsController.Scope.SUPPORT));
        assertThat(get("/api/v1/me",next).statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM session.refresh_sessions WHERE user_id=? AND revoked_at IS NULL",Long.class,customer)).isZero();
    }
    @Test void ownerControlsKeepAccountsAndOmitCredentials(){String owner=account("ADMIN","OWNER"),target=account("ADMIN","SUPPORT");var actor=principal(owner);
        assertThatThrownBy(()->admin.revoke(actor,owner)).isInstanceOf(com.neora.shared.error.ConflictException.class);
        admin.revoke(actor,target);assertThat(principal(target).role()).isEqualTo("CUSTOMER");
        assertThat(admin.customer(actor,target)).doesNotContainKeys("password_hash","security_version");
        assertThat(admin.staff(actor)).allSatisfy(row->assertThat(row).doesNotContainKey("password_hash"));
    }
    @Test void scopedPolicyAllowsOnlyRelevantWorkflows(){String ops=account("ADMIN","OPERATIONS"),support=account("ADMIN","SUPPORT");policy.check(principal(ops),"/api/v1/admin/reports/refunds","GET");policy.check(principal(ops),"/api/v1/admin/order-notes/id","PUT");policy.check(principal(support),"/api/v1/admin/tickets/id","PATCH");assertThatThrownBy(()->policy.check(principal(support),"/api/v1/admin/staff","POST")).isInstanceOf(ResponseStatusException.class);}
    @Test void orderHistoryAndWarehouseRoutesRespectStaffScopes(){
        var catalog=principal(account("ADMIN","CATALOG"));var ops=principal(account("ADMIN","OPERATIONS"));var support=principal(account("ADMIN","SUPPORT"));
        for(String path:List.of("/api/v1/orders/id/events","/api/v1/orders/id/payment")){
            policy.check(ops,path,"GET");policy.check(support,path,"GET");
            assertThatThrownBy(()->policy.check(catalog,path,"GET")).isInstanceOf(ResponseStatusException.class);
        }
        policy.check(catalog,"/api/v1/admin/warehouses/transfers","POST");policy.check(ops,"/api/v1/admin/orders","POST");
        assertThatThrownBy(()->policy.check(support,"/api/v1/admin/orders","POST")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->policy.check(ops,"/api/v1/admin/warehouses","POST")).isInstanceOf(ResponseStatusException.class);
    }
    @Test void campaignRecipientResolutionAcceptsOnlyEnabledCustomers(){
        String owner=account("ADMIN","OWNER"),customer=account("CUSTOMER","OWNER"),disabled=account("CUSTOMER","OWNER");var actor=principal(owner);
        assertThat(admin.recipients(actor,new AdminAccountsController.RecipientIds(List.of(customer,customer)))).containsExactly(customer);
        admin.enabled(actor,disabled,new AdminAccountsController.Enabled(false));
        assertThatThrownBy(()->admin.recipients(actor,new AdminAccountsController.RecipientIds(List.of(customer,disabled)))).isInstanceOf(com.neora.shared.error.ConflictException.class);
        assertThatThrownBy(()->admin.recipients(actor,new AdminAccountsController.RecipientIds(List.of(owner)))).isInstanceOf(com.neora.shared.error.ConflictException.class);
        policy.check(principal(account("ADMIN","SUPPORT")),"/api/v1/admin/customers/recipients","POST");
        assertThatThrownBy(()->policy.check(principal(account("ADMIN","OPERATIONS")),"/api/v1/admin/customers/recipients","POST")).isInstanceOf(ResponseStatusException.class);
    }
}
