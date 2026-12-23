package com.neora.order.admin;

import com.neora.order.ordering.OrderService.ManualLine;
import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

@Component
public class ManualOrderSources {
    private final RestClient auth;
    private final RestClient catalog;

    public ManualOrderSources(@Value("${AUTH_URL:http://localhost:8081}") String authUrl,
                               @Value("${CATALOG_URL:http://localhost:8082}") String catalogUrl) {
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        auth=RestClient.builder().requestFactory(factory).baseUrl(authUrl).build();
        catalog=RestClient.builder().requestFactory(factory).baseUrl(catalogUrl).build();
    }

    public void customer(String bearer,String id) {
        try {
        var row=auth.get().uri("/api/v1/admin/customers/{id}",id)
                .header(HttpHeaders.AUTHORIZATION,bearer).retrieve().body(Map.class);
        if(row==null || !Boolean.TRUE.equals(row.get("enabled"))) {
            throw new ConflictException("Khách hàng không còn hoạt động. Vui lòng kiểm tra lại.");
        }
        } catch(RestClientResponseException error) {
            if(error.getStatusCode().value()==404)throw new NotFoundException("Không tìm thấy khách hàng đang hoạt động.");
            throw new org.springframework.web.server.ResponseStatusException(error.getStatusCode(),"Không xác minh được khách hàng.");
        }
    }

    public record Product(String id,String title,String imagePath,BigDecimal price,
                          List<String> availableSizes,List<String> colorNames,String flashSaleId,Integer flashSaleRemaining) {}
    public record Availability(int available) {}

    public List<ManualLine> lines(List<ManualOrderController.Line> input) {
        var identities=new HashSet<List<String>>();
        var lines=new ArrayList<ManualLine>();
        var products=new HashMap<String,Product>();
        var quantities=new HashMap<String,Integer>();
        for(var line:input) {
            if(!identities.add(List.of(line.productId(),line.size(),line.color()))) {
                throw new IllegalArgumentException("Mỗi phân loại sản phẩm chỉ được chọn một lần.");
            }
            try {
                var product=products.get(line.productId());
                if(product==null){product=catalog.get().uri("/api/v1/products/{id}",line.productId()).retrieve().body(Product.class);if(product!=null)products.put(line.productId(),product);}
                if(product==null || product.price()==null || product.price().signum()<=0
                        || !product.availableSizes().contains(line.size()) || !product.colorNames().contains(line.color())) {
                    throw new NotFoundException("Sản phẩm hoặc phân loại không còn mở bán.");
                }
                var stock=catalog.get().uri(uri->uri.path("/api/v1/products/{id}/availability")
                        .queryParam("size",line.size()).queryParam("color",line.color()).build(line.productId()))
                        .retrieve().body(Availability.class);
                if(stock==null || stock.available()<line.quantity()) {
                    throw new ConflictException("Không đủ tồn khả dụng cho "+product.title()+" / "+line.size()+" / "+line.color());
                }
                int quantity=quantities.merge(product.id(),line.quantity(),Integer::sum);
                if(product.flashSaleId()!=null && (product.flashSaleRemaining()==null || product.flashSaleRemaining()<quantity)) {
                    throw new ConflictException("Không đủ suất ưu đãi cho "+product.title());
                }
                lines.add(new ManualLine(product.id(),product.title(),product.imagePath(),line.size(),line.color(),
                        line.quantity(),product.price(),product.flashSaleId()));
            } catch(RestClientResponseException error) {
                if(error.getStatusCode().value()==404) throw new NotFoundException("Sản phẩm hoặc phân loại không còn mở bán.");
                throw error;
            }
        }
        return List.copyOf(lines);
    }
}
