package com.neora.auth.admin;

import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresMembershipTest {
    PostgresTestDatabase db;CustomerWorkspaceController api;AccountPolicyService policy;
    final AuthenticatedUser owner=new AuthenticatedUser("owner","owner@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("membership");db.context().register(CustomerWorkspaceController.class,AccountPolicyService.class);db.context().refresh();api=db.context().getBean(CustomerWorkspaceController.class);policy=db.context().getBean(AccountPolicyService.class);account("owner","ADMIN","OWNER");account("catalog","ADMIN","CATALOG");account("support","ADMIN","SUPPORT");account("customer","CUSTOMER","OWNER");}
    void account(String id,String role,String scope){db.jdbc().update("INSERT INTO account.users(id,email,password_hash,full_name,phone,role,admin_scope,created_at,updated_at) VALUES (?,?,?,'Đặng Ánh','0901234567',?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,id+"@example.test","unused",role,scope);}
    @AfterAll void close(){if(db!=null)db.close();}
    @SuppressWarnings("unchecked") @Test void retriesAndConcurrentGrantsAreExactlyOnceAndHaveAudit() throws Exception {
        UUID key=UUID.randomUUID();var input=new CustomerWorkspaceController.MembershipEdit(200,CustomerWorkspaceController.Tier.VIP,"Tri ân khách hàng");
        PostgresTestDatabase.concurrently(List.of(()->api.edit(owner,"customer",key,input),()->api.edit(owner,"customer",key,input)));
        assertThat(db.jdbc().queryForObject("SELECT points FROM admin.customer_memberships WHERE user_id='customer'",Integer.class)).isEqualTo(200);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM admin.customer_membership_events WHERE user_id='customer'",Long.class)).isEqualTo(1);
        assertThatThrownBy(()->api.edit(owner,"customer",key,new CustomerWorkspaceController.MembershipEdit(201,null,"Tri ân khách hàng"))).isInstanceOf(com.neora.shared.error.ConflictException.class);
        assertThat(((Map<?,?>)api.membershipReceipt(owner,key)).get("id")).isNotNull();
        assertThatThrownBy(()->api.membershipReceipt(owner,UUID.randomUUID())).isInstanceOf(com.neora.shared.error.NotFoundException.class);
        var directory=(Map<String,Object>)api.directory(owner,0,1,"dang anh",CustomerWorkspaceController.Group.VIP);assertThat(((com.neora.shared.admin.AdminOperations.Page<?>)directory.get("customers")).totalElements()).isEqualTo(1);
        var history=(Map<?,?>)api.membership(owner,"customer",0);assertThat(((Map<?,?>)history.get("membership")).get("points")).isEqualTo(200);
    }
    @Test void scopesAndLiteralPhoneSearchDoNotExposePrivateOrders(){
        var catalog=new AuthenticatedUser("catalog","catalog@example.test","ADMIN");var support=new AuthenticatedUser("support","support@example.test","ADMIN");
        policy.check(catalog,"/api/v1/admin/orders/product-sales","GET");
        for(String path:List.of("/api/v1/admin/orders","/api/v1/admin/orders/product-sales/customer","/api/v1/admin/orders/customer-summary"))assertThatThrownBy(()->policy.check(catalog,path,"GET")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(()->policy.check(catalog,"/api/v1/admin/orders/product-sales","POST")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(()->api.edit(support,"customer",UUID.randomUUID(),new CustomerWorkspaceController.MembershipEdit(200,null,"Tri ân khách hàng"))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(((Map<?,?>)api.directory(owner,0,20,"0901234567",CustomerWorkspaceController.Group.ALL)).get("searchScope")).isEqualTo("ALL");
    }

    @SuppressWarnings("unchecked") @Test void directoryScopeUsesExplicitIdsNotEmailOrNamePatterns(){
        String suffix=UUID.randomUUID().toString(),business="qa-real-"+suffix,qa="fixture-"+suffix;
        account(business,"CUSTOMER","OWNER");account(qa,"CUSTOMER","OWNER");
        db.jdbc().update("INSERT INTO reporting.test_accounts(user_id,reason,classified_by) VALUES (?,'Disposable fixture','test')",qa);
        for(var scope:com.neora.shared.admin.ReportDataScope.values()){
            var result=(Map<String,Object>)api.directory(owner,0,100,suffix,CustomerWorkspaceController.Group.ALL,scope);
            var page=(com.neora.shared.admin.AdminOperations.Page<Map<String,Object>>)result.get("customers");
            assertThat(page.totalElements()).isEqualTo(scope==com.neora.shared.admin.ReportDataScope.ALL?2:1);
            if(scope==com.neora.shared.admin.ReportDataScope.BUSINESS)assertThat(page.content().getFirst().get("id")).isEqualTo(business);
            assertThat(((Map<?,?>)result.get("summary")).get("total")).isEqualTo(page.totalElements());
        }
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM account.users WHERE id=?",Long.class,qa)).isEqualTo(1);
    }
}
