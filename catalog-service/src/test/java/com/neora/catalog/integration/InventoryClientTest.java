package com.neora.catalog.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class InventoryClientTest {
    @Test void warehouseProxyPreservesAnAlreadyEncodedSearchQuery(){
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var client=new InventoryClient(builder,"http://inventory","fixture-internal-key");
        var request=new org.springframework.mock.web.MockHttpServletRequest("GET","/api/v1/admin/warehouses/overview");
        request.setQueryString("keyword=%C4%90%E1%BB%8F%20%26%20tr%E1%BA%AFng");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        try{
            server.expect(outbound->assertThat(outbound.getURI().getRawQuery()).isEqualTo(request.getQueryString()))
                    .andRespond(withSuccess("{}",MediaType.APPLICATION_JSON));
            assertThat(client.forwardCurrent().getStatusCode().is2xxSuccessful()).isTrue();server.verify();
        }finally{org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();}
    }
    @Test void availabilityEncodesVietnameseAndQuerySeparatorsExactlyOnce() {
        var builder=RestClient.builder();
        var server=MockRestServiceServer.bindTo(builder).build();
        var client=new InventoryClient(builder,"http://inventory","fixture-internal-key");
        server.expect(request->{
            assertThat(request.getURI().getPath()).isEqualTo("/api/v1/products/product/availability");
            assertThat(request.getURI().getQuery()).isEqualTo("size=M&color=Đỏ & trắng");
            assertThat(request.getURI().getRawQuery()).contains("%26").doesNotContain("%25");
        }).andRespond(withSuccess("{\"productId\":\"product\",\"size\":\"M\",\"color\":\"Đỏ & trắng\",\"available\":5}",MediaType.APPLICATION_JSON));
        assertThat(client.availability("product","M","Đỏ & trắng").available()).isEqualTo(5);
        server.verify();
    }
}
