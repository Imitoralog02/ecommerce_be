package com.neora.inventory;

import com.neora.inventory.admin.*;
import com.neora.inventory.inventory.*;
import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresWorkspaceTest {
    PostgresTestDatabase db; InventoryWorkspaceController api; InventoryRepository stock;
    final AuthenticatedUser actor=new AuthenticatedUser("admin","admin@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("invworkspace");db.context().register(InventoryWorkspaceController.class,ProductRepository.class,InventoryRepository.class);db.context().refresh();api=db.context().getBean(InventoryWorkspaceController.class);stock=db.context().getBean(InventoryRepository.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    @SuppressWarnings("unchecked") @Test void matrixFiltersGloballyAndDoesNotMultiplyHeldStock(){
        var products=db.context().getBean(ProductRepository.class);
        for(int i=0;i<23;i++){String id="matrix-"+i;products.save(ProductTestData.product(id));db.jdbc().update("UPDATE catalog_ref.products SET title='Đầm phân bổ '||?::text,piece_number='MATRIX%_!'||?::text WHERE id=?",i,i,id);stock.seed(new InventoryVariant("v-"+id,id,"M","Black",i==22?6:0,Map.of()));}
        stock.reserve("v-matrix-22","hold-a",1);stock.reserve("v-matrix-22","hold-b",1);
        var result=(Map<String,Object>)api.overview(actor,0,1,"dam phan bo",InventoryWorkspaceController.Filter.LOW);
        var summary=(Map<String,Object>)result.get("summary");assertThat(((Number)summary.get("products")).intValue()).isEqualTo(1);assertThat(((Number)summary.get("held")).intValue()).isEqualTo(2);
        var page=(com.neora.shared.admin.AdminOperations.Page<Map<String,Object>>)result.get("page");assertThat(page.content()).singleElement().satisfies(row->{assertThat(row.get("id")).isEqualTo("matrix-22");assertThat(((Number)row.get("available")).intValue()).isEqualTo(4);assertThat(((Map<String,Object>)row.get("warehouses")).get("default")).isEqualTo(4L);});
        var all=(Map<String,Object>)api.overview(actor,1,20,"MATRIX%_!",InventoryWorkspaceController.Filter.ALL);assertThat(((com.neora.shared.admin.AdminOperations.Page<?>)all.get("page")).content()).hasSize(3);
        assertThat(((Map<?,?>)all.get("summary")).get("products")).isEqualTo(23L);
    }
}
