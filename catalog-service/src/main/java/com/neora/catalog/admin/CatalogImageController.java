package com.neora.catalog.admin;
import com.neora.shared.admin.AdminOperations;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@RestController
public class CatalogImageController {
    private final CatalogImageService images;private final PublicImageNormalizer normalizer;
    public CatalogImageController(CatalogImageService images,PublicImageNormalizer normalizer){this.images=images;this.normalizer=normalizer;}
    @GetMapping("/api/v1/admin/catalog-images") public List<Map<String,Object>> list(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page){AdminOperations.require(user);return images.list(page);}
    @PostMapping(value="/api/v1/admin/catalog-images",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String,Object>> upload(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader("Idempotency-Key") UUID key,@RequestParam MultipartFile file,@RequestParam boolean publish){AdminOperations.require(user);if(!publish)throw new IllegalArgumentException("Cần đồng ý công khai ảnh catalog");return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(images.create(user.id(),key,normalizer.normalize(file)));}
    @DeleteMapping("/api/v1/admin/catalog-images/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void hide(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);images.archive(id,true,user.id());}
    @PostMapping("/api/v1/admin/catalog-images/{id}/restore") @ResponseStatus(HttpStatus.NO_CONTENT) public void restore(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);images.archive(id,false,user.id());}
    @GetMapping("/api/v1/catalog-images/{id}") public ResponseEntity<byte[]> image(@PathVariable String id){return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(images.bytes(id));}
    public record Gallery(@NotEmpty @Size(max=8) List<@NotBlank String> imageIds){}
    @GetMapping("/api/v1/admin/products/{id}/images") public List<String> gallery(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);return images.gallery(id,false);}
    @PutMapping("/api/v1/admin/products/{id}/images") public List<String> gallery(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@Valid @RequestBody Gallery input){AdminOperations.require(user);return images.gallery(id,input.imageIds(),user.id());}
    @GetMapping("/api/v1/products/{id}/images") public List<String> publicGallery(@PathVariable String id){return images.gallery(id,true);}
}
