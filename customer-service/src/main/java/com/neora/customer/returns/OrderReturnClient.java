package com.neora.customer.returns;

import com.neora.shared.error.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Component
public class OrderReturnClient {
    private final RestClient orders;
    public OrderReturnClient(RestClient.Builder builder,@Value("${services.order-url:http://localhost:8084}") String url) {
        orders=builder.baseUrl(url).build();
    }
    public record Item(String productId,String title,String selectedSize,String selectedColor,int quantity,BigDecimal unitPrice) {}
    public record Purchase(String id,String status,List<Item> items,BigDecimal subtotal,BigDecimal discount) {}
    public record Event(String toStatus,Instant occurredAt) {}
    public record Verified(Purchase order,Instant deliveredAt) {}
    public Verified getOwned(String id,String token) {
        try {
            var purchase=orders.get().uri("/api/v1/orders/{id}",id).header("Authorization","Bearer "+token).retrieve().body(Purchase.class);
            if(purchase==null || !id.equals(purchase.id()) || purchase.items()==null || purchase.items().isEmpty()
                    || purchase.subtotal()==null || purchase.discount()==null || purchase.subtotal().signum()<=0
                    || purchase.discount().signum()<0 || purchase.discount().compareTo(purchase.subtotal())>0
                    || purchase.items().stream().anyMatch(i->i.productId()==null || i.selectedSize()==null || i.selectedColor()==null
                        || i.title()==null || i.quantity()<1 || i.unitPrice()==null || i.unitPrice().signum()<0)) throw unavailable();
            Instant delivered=null;
            if("DELIVERED".equals(purchase.status())) {
                List<Event> events=orders.get().uri("/api/v1/orders/{id}/events",id).header("Authorization","Bearer "+token)
                        .retrieve().body(new ParameterizedTypeReference<>() {});
                if(events==null) throw unavailable();
                delivered=events.stream().filter(e->"DELIVERED".equals(e.toStatus()) && e.occurredAt()!=null)
                        .map(Event::occurredAt).min(Instant::compareTo).orElse(null);
            }
            return new Verified(purchase,delivered);
        } catch(HttpClientErrorException.NotFound error) { throw new NotFoundException("Không tìm thấy đơn hàng của bạn"); }
        catch(HttpClientErrorException.Unauthorized error) { throw new ReturnException(HttpStatus.UNAUTHORIZED,"Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại"); }
        catch(RestClientException error) { throw unavailable(); }
    }
    private ReturnException unavailable() { return new ReturnException(HttpStatus.SERVICE_UNAVAILABLE,"Chưa kiểm tra được đơn hàng. Vui lòng thử lại"); }
}
