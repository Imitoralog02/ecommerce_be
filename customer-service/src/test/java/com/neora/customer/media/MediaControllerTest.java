package com.neora.customer.media;

import com.neora.shared.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.*;
import java.time.Instant;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MediaControllerTest {
    private final MediaImageRepository images = mock(MediaImageRepository.class);
    private final ImageNormalizer normalizer = mock(ImageNormalizer.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new MediaController(normalizer,images))
            .setControllerAdvice(new MediaErrorHandler())
            .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                public boolean supportsParameter(MethodParameter parameter) { return parameter.getParameterType()==AuthenticatedUser.class; }
                public Object resolveArgument(MethodParameter p,ModelAndViewContainer c,NativeWebRequest r,WebDataBinderFactory f) {
                    return new AuthenticatedUser("owner","owner@example.test","USER");
                }
            }).build();
    @Test void multipartCreateReturnsMetadataWithoutExposingRawPayloadOrOwner() throws Exception {
        var normalized = new ImageNormalizer.Image(new byte[]{1,2},4,3);
        var info = new MediaImageInfo(UUID.randomUUID().toString(),MediaPurpose.REVIEW,"image/jpeg",2,4,3,Instant.now());
        when(normalizer.normalize(any())).thenReturn(normalized);
        when(images.create("owner",MediaPurpose.REVIEW,normalized)).thenReturn(info);
        mvc.perform(multipart("/api/v1/media/images").file(new MockMultipartFile("file","sample.png","image/png",new byte[]{1})).param("purpose","REVIEW"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(info.id()))
                .andExpect(jsonPath("$.payload").doesNotExist()).andExpect(jsonPath("$.userId").doesNotExist());
    }
    @Test void listAndBinaryReadArePrivateAndDeleteUsesAuthenticatedOwner() throws Exception {
        UUID id = UUID.randomUUID();
        when(images.list("owner")).thenReturn(List.of());
        when(images.read("owner",id)).thenReturn(new byte[]{1,2,3});
        mvc.perform(get("/api/v1/media/images")).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/v1/media/images/"+id)).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG)).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(content().bytes(new byte[]{1,2,3}));
        mvc.perform(delete("/api/v1/media/images/"+id)).andExpect(status().isNoContent());
        verify(images).delete("owner",id);
    }
    @Test void missingFileInvalidPurposeAndInvalidIdDoNotReachStorage() throws Exception {
        mvc.perform(multipart("/api/v1/media/images").param("purpose","REVIEW")).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/media/images").file(new MockMultipartFile("file",new byte[]{1})).param("purpose","PUBLIC_SCRIPT"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/media/images/not-an-id")).andExpect(status().isBadRequest());
        verifyNoInteractions(images);
    }
}
