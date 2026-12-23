package com.neora.customer.media;

import com.neora.shared.error.NotFoundException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.web.MockMultipartFile;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresMediaIntegrationTest {
    private PostgresTestDatabase database;
    private MediaImageRepository images;
    private ImageNormalizer.Image photo;
    @BeforeAll void connect() throws Exception {
        database = new PostgresTestDatabase("customer");
        database.context().registerBean(MediaImageRepository.class, () -> new MediaImageRepository(database.jdbc(),2,1024*1024));
        database.context().refresh();
        images = database.context().getBean(MediaImageRepository.class);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8,5,BufferedImage.TYPE_INT_RGB),"png",bytes);
        photo = new ImageNormalizer().normalize(new MockMultipartFile("file",bytes.toByteArray()));
    }
    @AfterAll void cleanup() { if (database != null) database.close(); }
    @Test void bytesPersistWithMetadataAndOtherUsersCannotReadOrDeleteThem() {
        String owner = UUID.randomUUID().toString();
        var info = images.create(owner,MediaPurpose.REVIEW,photo);
        UUID id = UUID.fromString(info.id());
        assertThat(info.purpose()).isEqualTo(MediaPurpose.REVIEW);
        assertThat(images.read(owner,id)).isEqualTo(photo.bytes());
        assertThat(images.list(owner)).containsExactly(info);
        assertThat(images.list("other")).isEmpty();
        assertThatThrownBy(() -> images.read("other",id)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> images.delete("other",id)).isInstanceOf(NotFoundException.class);
        assertThat(images.read(owner,id)).isEqualTo(photo.bytes());
        images.delete(owner,id);
        assertThat(images.list(owner)).isEmpty();
        assertThatThrownBy(() -> images.read(owner,id)).isInstanceOf(NotFoundException.class);
    }
    @Test void simultaneousUploadsCannotExceedTheOwnersQuota() throws Exception {
        String owner = UUID.randomUUID().toString();
        var outcomes = PostgresTestDatabase.concurrently(IntStream.range(0,6).mapToObj(i -> (Callable<Boolean>) () -> {
            try { images.create(owner,MediaPurpose.ATTACHMENT,photo); return true; }
            catch (MediaException full) { return false; }
        }).toList());
        assertThat(outcomes).filteredOn(Boolean.TRUE::equals).hasSize(2);
        assertThat(images.list(owner)).hasSize(2);
    }
}
