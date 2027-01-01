package com.neora.customer.media;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import static org.assertj.core.api.Assertions.*;

class ImageNormalizerTest {
    private final ImageNormalizer normalizer = new ImageNormalizer();
    private byte[] png(int width, int height) throws IOException {
        var image = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image,"png",out); image.flush(); return out.toByteArray();
    }
    @Test void decodesActualContentResizesAndProducesStandaloneJpeg() throws Exception {
        var result = normalizer.normalize(new MockMultipartFile("file","../../fake.exe","text/html",png(2000,1000)));
        var decoded = ImageIO.read(new ByteArrayInputStream(result.bytes()));
        assertThat(result.width()).isEqualTo(1600);
        assertThat(result.height()).isEqualTo(800);
        assertThat(decoded.getWidth()).isEqualTo(1600);
        assertThat(result.bytes()[0] & 255).isEqualTo(255);
        assertThat(result.bytes()[1] & 255).isEqualTo(216);
    }
    @Test void declaredImageMimeDoesNotAllowSvgOrArbitraryFiles() {
        assertThatThrownBy(() -> normalizer.normalize(new MockMultipartFile("file","photo.jpg","image/jpeg","<svg/>".getBytes())))
                .isInstanceOfSatisfying(MediaException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
    }
    @Test void emptyAndOversizedUploadsAreRejected() {
        assertThatThrownBy(() -> normalizer.normalize(new MockMultipartFile("file",new byte[0]))).isInstanceOf(MediaException.class);
        assertThatThrownBy(() -> normalizer.normalize(new MockMultipartFile("file",new byte[ImageNormalizer.MAX_BYTES+1])))
                .isInstanceOfSatisfying(MediaException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE));
    }
    @Test void rejectsExcessiveDeclaredPixelsBeforeAllocatingDecodedImage() throws Exception {
        byte[] bytes = png(1,1);
        ByteBuffer.wrap(bytes).putInt(16,9000).putInt(20,9000);
        var crc = new CRC32(); crc.update(bytes,12,17); ByteBuffer.wrap(bytes).putInt(29,(int)crc.getValue());
        assertThatThrownBy(() -> normalizer.normalize(new MockMultipartFile("file",bytes)))
                .isInstanceOfSatisfying(MediaException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
    @Test void corruptJpegCannotBecomeAStoredImage() {
        assertThatThrownBy(() -> normalizer.normalize(new MockMultipartFile("file",new byte[]{(byte)255,(byte)216,(byte)255})))
                .isInstanceOf(MediaException.class);
    }
}
