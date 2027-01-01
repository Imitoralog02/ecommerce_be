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
    PostgresTestDatabase db; CatalogWorkspaceController api; com.neora.catalog.integration.InventoryClient stock;
    final AuthenticatedUser actor=new AuthenticatedUser("admin","admin@example.test","ADMIN");
    @BeforeAll void start(){db=new PostgresTestDatabase("catworkspace");db.context().registerBean(com.neora.catalog.integration.InventoryClient.class,()->org.mockito.Mockito.mock(com.neora.catalog.integration.InventoryClient.class));db.context().register(CatalogWorkspaceController.class,ProductRepository.class);db.context().refresh();api=db.context().getBean(CatalogWorkspaceController.class);stock=db.context().getBean(com.neora.catalog.integration.InventoryClient.class);}
    @AfterAll void close(){if(db!=null)db.close();}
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
        org.mockito.Mockito.when(stock.active("publish")).thenReturn(1L);api.publication(actor,"publish",new CatalogWorkspaceController.Publication(true));api.publication(actor,"publish",new CatalogWorkspaceController.Publication(true));
        assertThat(db.jdbc().queryForMap("SELECT title,price,description FROM product.products WHERE id='publish'")).isEqualTo(before);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM admin.audit_events WHERE action='PRODUCT_PUBLISH' AND resource_id='publish'",Long.class)).isEqualTo(1);
    }
}

