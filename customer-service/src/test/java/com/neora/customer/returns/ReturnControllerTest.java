package com.neora.customer.returns;
import com.neora.shared.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.core.MethodParameter;
import org.springframework.web.method.support.*;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReturnControllerTest {
    ReturnRepository requests=mock(ReturnRepository.class);
    ReturnService service=mock(ReturnService.class);
    ReturnController controller=new ReturnController(service,requests);
    AuthenticatedUser user=new AuthenticatedUser("owner","owner@example.test","USER");
    @Test void customersCannotUseAnyAdminOperation() {
        UUID id=UUID.randomUUID();
        assertThatThrownBy(()->controller.adminList(user,0,20)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->controller.adminGet(user,id)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->controller.adminImage(user,id,UUID.randomUUID())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->controller.advance(user,id,new ReturnController.StatusUpdate(ReturnResponse.Status.APPROVED,"Đã kiểm tra",null,null))).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(requests,service);
    }
    @Test void customerReadsAndImagesUseOnlyAuthenticatedOwnerWithNoStore() {
        UUID id=UUID.randomUUID(),photo=UUID.randomUUID();when(requests.image("owner",id,photo)).thenReturn(new byte[]{1,2,3});
        assertThat(controller.image(user,id,photo).getHeaders().getCacheControl()).isEqualTo("no-store");
        controller.get(user,id);controller.list(user,"order",0,20);controller.cancel(user,id);
        controller.eligibility(user,new UsernamePasswordAuthenticationToken(user,"owner-bearer"),"order");
        verify(requests).image("owner",id,photo);verify(requests).get("owner",id);verify(requests).list("owner","order",0,20);verify(requests).cancel("owner",id);
        verify(service).eligibility("owner","owner-bearer","order");
    }
    @Test void deniedAdminRequestReturns403WithoutContainerErrorDispatch() throws Exception {
        var mvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ReturnErrorHandler())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    public boolean supportsParameter(MethodParameter p) {return p.getParameterType()==AuthenticatedUser.class;}
                    public Object resolveArgument(MethodParameter p,ModelAndViewContainer c,NativeWebRequest r,WebDataBinderFactory f) {return user;}
                }).build();
        mvc.perform(get("/api/v1/admin/returns")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(requests,service);
    }
}
