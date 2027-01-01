package com.neora.catalog.admin;
import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.shared.error.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresCatalogAdminTest {
    PostgresTestDatabase db;CatalogAdminRepository repo;CatalogImageService images;
    @BeforeAll void start(){db=new PostgresTestDatabase("catalog");db.context().getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("remote-inventory",Map.of("app.inventory.remote-enabled","true")));db.context().registerBean(com.neora.catalog.integration.InventoryClient.class,()->org.mockito.Mockito.mock(com.neora.catalog.integration.InventoryClient.class));db.context().register(CatalogAdminRepository.class,CatalogImageService.class,com.neora.catalog.product.ProductRepository.class);db.context().refresh();repo=db.context().getBean(CatalogAdminRepository.class);images=db.context().getBean(CatalogImageService.class);}
    @AfterAll void close(){if(db!=null)db.close();}
    @Test void publicSettingsRoundTripAndRestorationKeepOnlyPublicFields(){
        var before=repo.settings();
        var updated=repo.settings(new CatalogAdminController.Settings("NÉORA","qa@example.test","0900000000",7),"settings-qa");
        assertThat(updated).containsEntry("support_email","qa@example.test").containsEntry("low_stock_threshold",7);
        assertThat(updated.keySet()).containsExactlyInAnyOrder("app_name","support_email","hotline","low_stock_threshold");
        repo.settings(new CatalogAdminController.Settings((String)before.get("app_name"),(String)before.get("support_email"),(String)before.get("hotline"),((Number)before.get("low_stock_threshold")).intValue()),"settings-qa");
        assertThat(repo.settings()).isEqualTo(before);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM admin.audit_events WHERE actor_id='settings-qa' AND action='SETTINGS_SAVE'",Long.class)).isEqualTo(2);
    }
    @Test void bannerScheduleAndDisableAreReflectedOnPublicReadsWithoutLosingHistory(){
        var now=java.time.Instant.now();
        var live=new CatalogAdminController.Banner("QA banner","Kiểm thử","Xem","QA",CatalogAdminController.Theme.NEUTRAL,null,CatalogAdminController.Target.HOME,null,9999,true,now.minusSeconds(60),now.plusSeconds(600));
        String id=repo.saveBanner(null,live,"banner-qa").get("id").toString();
        assertThat(repo.banners(true)).anyMatch(row->id.equals(row.get("id")));
        var invalid=new CatalogAdminController.Banner("QA banner","","","",CatalogAdminController.Theme.NEUTRAL,null,CatalogAdminController.Target.HOME,null,9999,true,now,now.minusSeconds(1));
        assertThatThrownBy(()->repo.saveBanner(id,invalid,"banner-qa")).isInstanceOf(IllegalArgumentException.class);
        assertThat(repo.banners(true)).anyMatch(row->id.equals(row.get("id")));
        repo.deleteBanner(id,"banner-qa");
        assertThat(repo.banners(true)).noneMatch(row->id.equals(row.get("id")));
        assertThat(repo.banners(false)).anyMatch(row->id.equals(row.get("id"))&&Boolean.FALSE.equals(row.get("active")));
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM admin.audit_events WHERE resource_id=?",Long.class,id)).isEqualTo(2);
    }
    CatalogAdminController.Category category(String name,String parent){return new CatalogAdminController.Category(name,parent,"Mô tả",0,true);}
    @Test void categoriesRejectCyclesAndDeleteOnlyUnusedLeaves(){String a=repo.saveCategory(null,category("A",null),"admin").get("id").toString(),b=repo.saveCategory(null,category("B",a),"admin").get("id").toString();assertThatThrownBy(()->repo.saveCategory(a,category("A",b),"admin")).isInstanceOf(ConflictException.class);assertThatThrownBy(()->repo.deleteCategory(a,"admin")).isInstanceOf(ConflictException.class);repo.deleteCategory(b,"admin");repo.deleteCategory(a,"admin");}
    @Test void imageRetriesAreBoundToBytesAndHideRevokesPublicReads(){UUID key=UUID.randomUUID();var normalized=new PublicImageNormalizer.Image(new byte[]{1,2,3},1,1);String id=images.create("admin",key,normalized).get("id").toString();assertThat(images.create("admin",key,normalized).get("id")).isEqualTo(id);assertThatThrownBy(()->images.create("admin",key,new PublicImageNormalizer.Image(new byte[]{3},1,1))).isInstanceOf(ConflictException.class);images.archive(id,true,"admin");assertThatThrownBy(()->images.bytes(id)).isInstanceOf(NotFoundException.class);images.archive(id,false,"admin");assertThat(images.bytes(id)).containsExactly(1,2,3);}
    @Test void scheduledBannerVisibilityAndImageReferencesAreEnforced(){String image=images.create("admin",UUID.randomUUID(),new PublicImageNormalizer.Image(new byte[]{1},1,1)).get("id").toString();var banner=new CatalogAdminController.Banner("NÉORA","Mới","Xem","",CatalogAdminController.Theme.BURGUNDY,image,CatalogAdminController.Target.HOME,null,1,true,java.time.Instant.now().plusSeconds(3600),null);String id=repo.saveBanner(null,banner,"admin").get("id").toString();assertThat(repo.banners(true)).noneMatch(row->row.get("id").equals(id));assertThatThrownBy(()->images.archive(image,true,"admin")).isInstanceOf(ConflictException.class);repo.deleteBanner(id,"admin");assertThat(repo.banners(false)).anyMatch(row->row.get("id").equals(id)&&Boolean.FALSE.equals(row.get("active")));}
    @Test void galleriesRejectRepeatedBytesAndPreserveProductHistoryOnArchive(){
        var products=db.context().getBean(com.neora.catalog.product.ProductRepository.class);
        String product=UUID.randomUUID().toString();var now=java.time.Instant.now();
        products.save(new com.neora.catalog.product.Product(product,product,"Áo NÉORA","NÉORA","","Áo",java.math.BigDecimal.valueOf(100000),null,"Cotton","",List.of("M"),List.of("#000000"),List.of("Đen"),"shirt","assets/shirt.png","",false,0,0,0,false,now,now));
        String a=images.create("admin",UUID.randomUUID(),new PublicImageNormalizer.Image(new byte[]{5},1,1)).get("id").toString();
        String b=images.create("admin",UUID.randomUUID(),new PublicImageNormalizer.Image(new byte[]{6},1,1)).get("id").toString();
        String duplicate=images.create("admin",UUID.randomUUID(),new PublicImageNormalizer.Image(new byte[]{5},1,1)).get("id").toString();
        images.gallery(product,List.of(a,b),"admin");
        assertThatThrownBy(()->images.gallery(product,List.of(a,duplicate),"admin")).isInstanceOf(IllegalArgumentException.class);
        assertThat(images.gallery(product,false)).containsExactly("/api/v1/catalog-images/"+a,"/api/v1/catalog-images/"+b);
        assertThatThrownBy(()->images.archive(a,true,"admin")).isInstanceOf(ConflictException.class);
        repo.archiveProduct(product,true,"admin");assertThat(products.findById(product)).isEmpty();
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM product.products WHERE id=?",Long.class,product)).isEqualTo(1);
        repo.archiveProduct(product,false,"admin");assertThat(products.findById(product)).isPresent();
    }
    @Test void publicNormalizerDecodesPngAndRejectsSpoofedImages()throws Exception{
        var png=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,3,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        var image=new PublicImageNormalizer().normalize(new org.springframework.mock.web.MockMultipartFile("file","photo.png","image/png",png.toByteArray()));
        assertThat(image.width()).isEqualTo(2);assertThat(image.height()).isEqualTo(3);assertThat(image.bytes()[0]).isEqualTo((byte)255);
        assertThatThrownBy(()->new PublicImageNormalizer().normalize(new org.springframework.mock.web.MockMultipartFile("file","fake.png","image/png","<svg/>".getBytes()))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
