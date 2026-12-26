package com.neora.httpguard;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(classes=MultipartHttpTest.Application.class,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"spring.application.name=customer-service","spring.servlet.multipart.max-file-size=1KB","spring.servlet.multipart.max-request-size=2KB"})
class MultipartHttpTest {
    @SpringBootConfiguration @EnableAutoConfiguration @Import(Upload.class) static class Application {}
    @RestController static class Upload {
        static final AtomicInteger calls=new AtomicInteger();
        @PostMapping("/api/v1/media/images") String upload(@RequestParam("file") MultipartFile file){calls.incrementAndGet();return "ok";}
    }
    @Autowired Environment environment;
    final HttpClient client=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    HttpResponse<String> upload(int bytes) throws Exception {
        byte[] body=("--qa\r\nContent-Disposition: form-data; name=\"file\"; filename=\"qa.txt\"\r\nContent-Type: text/plain\r\n\r\n"+"a".repeat(bytes)+"\r\n--qa--\r\n").getBytes(StandardCharsets.UTF_8);
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+environment.getProperty("local.server.port")+"/api/v1/media/images"))
                .header("Content-Type","multipart/form-data; boundary=qa")
                .POST(HttpRequest.BodyPublishers.ofInputStream(()->new ByteArrayInputStream(body))).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void nativeMultipartParserBoundsChunkedFileAndEnvelopeBeforeController() throws Exception {
        int before=Upload.calls.get();
        assertThat(upload(1025).statusCode()).isEqualTo(413);
        assertThat(upload(2200).statusCode()).isEqualTo(413);
        assertThat(Upload.calls.get()).isEqualTo(before);
        assertThat(upload(100).statusCode()).isEqualTo(200);
        assertThat(Upload.calls.get()).isEqualTo(before+1);
    }
}
