package com.neora.catalog.admin;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;

@Component
public class PublicImageNormalizer {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final long MAX_PIXELS = 20_000_000;

    public record Image(byte[] bytes, int width, int height) {}

    public Image normalize(MultipartFile file) {
        if (file.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn một ảnh");
        if (file.getSize() > MAX_BYTES) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Ảnh tối đa 8 MB");
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(file.getBytes()))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw unsupported();
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png")) throw unsupported();
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 10000 || height > 10000 || (long) width * height > MAX_PIXELS)
                    throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Ảnh vượt giới hạn 20 megapixel hoặc kích thước không hợp lệ");
                BufferedImage decoded = reader.read(0);
                double ratio = Math.min(1.0, 1600.0 / Math.max(width, height));
                int targetWidth = Math.max(1, (int) Math.round(width * ratio));
                int targetHeight = Math.max(1, (int) Math.round(height * ratio));
                BufferedImage result = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
                var graphics = result.createGraphics();
                try {
                    graphics.setColor(Color.WHITE);
                    graphics.fillRect(0, 0, targetWidth, targetHeight);
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.drawImage(decoded, 0, 0, targetWidth, targetHeight, null);
                } finally { graphics.dispose(); decoded.flush(); }
                try {
                    var output = new ByteArrayOutputStream();
                    if (!ImageIO.write(result, "jpeg", output)) throw new IllegalStateException("JPEG encoder unavailable");
                    byte[] bytes = output.toByteArray();
                    if (bytes.length > MAX_BYTES) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Ảnh sau xử lý vượt giới hạn 8 MB");
                    return new Image(bytes, targetWidth, targetHeight);
                } finally { result.flush(); }
            } finally { reader.dispose(); }
        } catch (IOException | IllegalArgumentException invalid) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Ảnh bị lỗi hoặc không đọc được");
        }
    }

    private org.springframework.web.server.ResponseStatusException unsupported() {
        return new org.springframework.web.server.ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Chỉ hỗ trợ ảnh JPEG hoặc PNG");
    }
}
