package com.neora.catalog;

import com.neora.catalog.admin.*;
import com.neora.catalog.inventory.*;
import com.neora.catalog.product.ProductRepository;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresWorkspaceTest {
    PostgresTestDatabase db; CatalogWorkspaceController api; InventoryRepository stock;
    final AuthenticatedUser actor=new AuthenticatedUser("admin","admin@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("catworkspace");db.context().register(CatalogWorkspaceController.class,ProductRepository.class,InventoryRepository.class);db.context().refresh();api=db.context().getBean(CatalogWorkspaceController.class);stock=db.context().getBean(InventoryRepository.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    @SuppressWarnings("unchecked") @Test void matrixFiltersGloballyAndDoesNotMultiplyHeldStock(){
        var products=db.context().getBean(ProductRepository.class);
        for(int i=0;i<23;i++){String id="matrix-"+i;products.save(ProductTestData.product(id));db.jdbc().update("UPDATE product.products SET title='Đầm phân bổ '||?::text,piece_number='MATRIX%_!'||?::text WHERE id=?",i,i,id);stock.seed(new InventoryVariant("v-"+id,id,"M","Black",i==22?6:0,Map.of()));}
        stock.reserve("v-matrix-22","hold-a",1);stock.reserve("v-matrix-22","hold-b",1);
        var result=(Map<String,Object>)api.overview(actor,0,1,"dam phan bo",CatalogWorkspaceController.Filter.LOW);
        var summary=(Map<String,Object>)result.get("summary");assertThat(((Number)summary.get("products")).intValue()).isEqualTo(1);assertThat(((Number)summary.get("held")).intValue()).isEqualTo(2);
        var page=(com.neora.shared.admin.AdminOperations.Page<Map<String,Object>>)result.get("page");assertThat(page.content()).singleElement().satisfies(row->{assertThat(row.get("id")).isEqualTo("matrix-22");assertThat(((Number)row.get("available")).intValue()).isEqualTo(4);assertThat(((Map<String,Object>)row.get("warehouses")).get("default")).isEqualTo(4L);});
        var all=(Map<String,Object>)api.overview(actor,1,20,"MATRIX%_!",CatalogWorkspaceController.Filter.ALL);assertThat(((com.neora.shared.admin.AdminOperations.Page<?>)all.get("page")).content()).hasSize(3);
        assertThat(((Map<?,?>)all.get("summary")).get("products")).isEqualTo(23L);
    }
    @Test void bannerOrderingIsAtomicAndRejectsStaleLists(){
        for(String id:List.of("banner-a","banner-b","banner-c"))db.jdbc().update("INSERT INTO storefront.banners(id,title,subtitle,cta_text,badge_text,theme,target_type,position) VALUES (?,?,'Mô tả','Xem','','NEUTRAL','HOME',0)",id,id);
        var before=List.of("banner-a","banner-b","banner-c");var after=List.of("banner-c","banner-a","banner-b");
        api.orderBanners(actor,new CatalogWorkspaceController.BannerOrder(before,after));
        assertThat(db.jdbc().query("SELECT id FROM storefront.banners ORDER BY position,id",(rs,n)->rs.getString(1))).isEqualTo(after);
        assertThatThrownBy(()->api.orderBanners(actor,new CatalogWorkspaceController.BannerOrder(before,after))).isInstanceOf(com.neora.shared.error.ConflictException.class);
        var metadata=db.jdbc().queryForMap("SELECT title,subtitle,cta_text,position FROM storefront.banners WHERE id='banner-c'");
        api.bannerState(actor,"banner-c",new CatalogWorkspaceController.Publication(true));
        assertThat(db.jdbc().queryForMap("SELECT title,subtitle,cta_text,position FROM storefront.banners WHERE id='banner-c'")).isEqualTo(metadata);
    }
    @Test void publicationOnlyChangesVisibilityAndRequiresImageAndVariant(){
        var products=db.context().getBean(ProductRepository.class);products.save(ProductTestData.product("publish"));
        var before=db.jdbc().queryForMap("SELECT title,price,description FROM product.products WHERE id='publish'");
        api.publication(actor,"publish",new CatalogWorkspaceController.Publication(false));
        assertThatThrownBy(()->api.publication(actor,"publish",new CatalogWorkspaceController.Publication(true))).isInstanceOf(com.neora.shared.error.ConflictException.class);
        stock.seed(new InventoryVariant("publish-v","publish","M","Black",3,Map.of()));api.publication(actor,"publish",new CatalogWorkspaceController.Publication(true));api.publication(actor,"publish",new CatalogWorkspaceController.Publication(true));
        assertThat(db.jdbc().queryForMap("SELECT title,price,description FROM product.products WHERE id='publish'")).isEqualTo(before);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM admin.audit_events WHERE action='PRODUCT_PUBLISH' AND resource_id='publish'",Long.class)).isEqualTo(1);
    }
}

