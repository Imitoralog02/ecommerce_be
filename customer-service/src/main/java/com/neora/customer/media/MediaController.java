package com.neora.customer.media;

import com.neora.shared.security.AuthenticatedUser;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/media/images")
public class MediaController {
    private final ImageNormalizer normalizer;
    private final MediaImageRepository images;
    public MediaController(ImageNormalizer normalizer, MediaImageRepository images) { this.normalizer = normalizer; this.images = images; }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MediaImageInfo> upload(@AuthenticationPrincipal AuthenticatedUser user,
                                                @RequestParam MultipartFile file, @RequestParam MediaPurpose purpose) {
        var info = images.create(user.id(), purpose, normalizer.normalize(file));
        return ResponseEntity.created(URI.create("/api/v1/media/images/" + info.id())).cacheControl(CacheControl.noStore()).body(info);
    }

    @GetMapping public ResponseEntity<List<MediaImageInfo>> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(images.list(user.id()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> read(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=photo.jpg")
                .body(images.read(user.id(), id));
    }

    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) { images.delete(user.id(), id); }
}
