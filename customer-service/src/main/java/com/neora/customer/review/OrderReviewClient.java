package com.neora.customer.review;

import com.neora.shared.error.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import java.util.List;

@Component
public class OrderReviewClient {
    private final RestClient orders;
    public OrderReviewClient(RestClient.Builder builder,@Value("${services.order-url:http://localhost:8084}") String url) {
        orders=builder.baseUrl(url).build();
    }
    public record Item(String productId,String selectedSize,String selectedColor) {}
    public record Purchase(String id,String status,List<Item> items) {}
    public Purchase getOwnedOrder(String id,String token) {
        try {
            Purchase order=orders.get().uri("/api/v1/orders/{id}",id).header(HttpHeaders.AUTHORIZATION,"Bearer "+token)
                    .retrieve().body(Purchase.class);
            if(order==null || order.items()==null || !id.equals(order.id())) throw unavailable();
            return order;
        } catch (HttpClientErrorException.NotFound error) {
            throw new NotFoundException("Không tìm thấy đơn hàng của bạn");
        } catch (HttpClientErrorException.Unauthorized error) {
            throw new ReviewException(HttpStatus.UNAUTHORIZED,"Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại");
        } catch (RestClientException error) { throw unavailable(); }
    }
    private ReviewException unavailable() { return new ReviewException(HttpStatus.SERVICE_UNAVAILABLE,"Chưa kiểm tra được đơn đã mua. Vui lòng thử lại"); }
}
