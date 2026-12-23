package com.neora.catalog.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.*;

@RestController
public class CatalogAdminController {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.neora.shared.admin.CreationRequests creates;
    private final CatalogAdminRepository repo;
    public CatalogAdminController(CatalogAdminRepository repo) {this.repo=repo;}
    public record Category(@NotBlank @Size(max=100) String name,String parentId,@NotNull @Size(max=2000) String description,@Min(0) @Max(10000) int position,boolean visible) {}
    public enum Theme {BURGUNDY,INDIGO,NEUTRAL} public enum Target {HOME,PRODUCT,CATEGORY,SUPPORT,RETURNS}
    public record Banner(@NotBlank @Size(max=200) String title,@NotNull @Size(max=500) String subtitle,@NotNull @Size(max=100) String ctaText,@NotNull @Size(max=100) String badgeText,@NotNull Theme theme,String imageId,@NotNull Target targetType,@Size(max=200) String targetValue,@Min(0) @Max(10000) int position,boolean active,Instant startsAt,Instant endsAt) {}
    public record Settings(@NotBlank @Size(max=100) String appName,@NotNull @Email @Size(max=200) String supportEmail,@NotNull @Size(max=30) String hotline,@Min(0) @Max(1000000) int lowStockThreshold) {}
    @SuppressWarnings("unchecked")
    private Map<String,Object> create(String scope,String actor,java.util.UUID key,Object input,java.util.function.Supplier<Map<String,Object>> action) {
        if(key!=null && creates==null)throw new IllegalStateException("Creation tracking is not configured"); return key==null ? action.get() : creates.execute(scope,actor,key,input,Map.class,action::get);
    }
    @GetMapping("/api/v1/admin/categories") public List<Map<String,Object>> categories(@AuthenticationPrincipal AuthenticatedUser user) {AdminOperations.require(user);return repo.categories();}
    @PostMapping("/api/v1/admin/categories") public Map<String,Object> createCategory(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader(value="Idempotency-Key",required=false) java.util.UUID key,@Valid @RequestBody Category input) {AdminOperations.require(user);return create("category",user.id(),key,input,()->repo.saveCategory(null,input,user.id()));}
    @PutMapping("/api/v1/admin/categories/{id}") public Map<String,Object> updateCategory(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@Valid @RequestBody Category input) {AdminOperations.require(user);return repo.saveCategory(id,input,user.id());}
    @DeleteMapping("/api/v1/admin/categories/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteCategory(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id) {AdminOperations.require(user);repo.deleteCategory(id,user.id());}
    @GetMapping("/api/v1/admin/products/archived") public List<Map<String,Object>> archived(@AuthenticationPrincipal AuthenticatedUser user) {AdminOperations.require(user);return repo.archivedProducts();}
    @DeleteMapping("/api/v1/admin/products/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void archive(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id) {AdminOperations.require(user);repo.archiveProduct(id,true,user.id());}
    @PostMapping("/api/v1/admin/products/{id}/restore") @ResponseStatus(HttpStatus.NO_CONTENT) public void restore(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id) {AdminOperations.require(user);repo.archiveProduct(id,false,user.id());}
    @GetMapping("/api/v1/admin/banners") public List<Map<String,Object>> banners(@AuthenticationPrincipal AuthenticatedUser user) {AdminOperations.require(user);return repo.banners(false);}
    @PostMapping("/api/v1/admin/banners") public Map<String,Object> createBanner(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader(value="Idempotency-Key",required=false) java.util.UUID key,@Valid @RequestBody Banner input) {AdminOperations.require(user);return create("banner",user.id(),key,input,()->repo.saveBanner(null,input,user.id()));}
    @PutMapping("/api/v1/admin/banners/{id}") public Map<String,Object> updateBanner(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@Valid @RequestBody Banner input) {AdminOperations.require(user);return repo.saveBanner(id,input,user.id());}
    @DeleteMapping("/api/v1/admin/banners/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteBanner(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id) {AdminOperations.require(user);repo.deleteBanner(id,user.id());}
    @GetMapping("/api/v1/storefront/banners") public List<Map<String,Object>> publicBanners() {return repo.banners(true);}
    @PostMapping("/api/v1/storefront/banners/{id}/click") @ResponseStatus(HttpStatus.NO_CONTENT) public void click(@PathVariable String id,@RequestHeader("Idempotency-Key") UUID key) {repo.click(id,key);}
    @GetMapping("/api/v1/storefront/config") public Map<String,Object> publicSettings() {return repo.settings();}
    @GetMapping("/api/v1/admin/storefront-config") public Map<String,Object> settings(@AuthenticationPrincipal AuthenticatedUser user) {AdminOperations.require(user);return repo.settings();}
    @PutMapping("/api/v1/admin/storefront-config") public Map<String,Object> settings(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody Settings input) {AdminOperations.require(user);return repo.settings(input,user.id());}
    @GetMapping("/api/v1/admin/audit/catalog") public List<Map<String,Object>> audit(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page) {AdminOperations.require(user);return repo.audit(page);}
}

