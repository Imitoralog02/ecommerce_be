package com.neora.order.admin;

import com.neora.order.ordering.*;
import com.neora.shared.admin.*;
import com.neora.shared.error.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ManualOrderService {
    private final ManualOrderSources sources;
    private final OrderService orders;
    private final OrderRepository repository;
    private final CreationRequests creates;
    private final JdbcTemplate jdbc;

    public ManualOrderService(ManualOrderSources sources,OrderService orders,OrderRepository repository,
                              CreationRequests creates,JdbcTemplate jdbc) {
        this.sources=sources;this.orders=orders;this.repository=repository;this.creates=creates;this.jdbc=jdbc;
    }

    public record Quote(OrderQuoteResponse pricing,List<OrderService.ManualLine> lines,String customerId) {}

    public Quote quote(String bearer,ManualOrderController.Draft draft) {
        sources.customer(bearer,draft.customerId());
        var lines=sources.lines(draft.lines());
        return new Quote(orders.quoteManual(draft.customerId(),lines,draft.shippingType(),draft.couponCode()),lines,draft.customerId());
    }

    public OrderResponse create(String actor,String bearer,UUID key,ManualOrderController.Create input) {
        var replay=creates.replay("manual-order",actor,key,input,OrderResponse.class);
        if(replay!=null)return current(replay.id());
        // Network boundaries finish before entering the local transaction.
        sources.customer(bearer,input.draft().customerId());
        var lines=sources.lines(input.draft().lines());
        var result=creates.execute("manual-order",actor,key,input,OrderResponse.class,()->{
            jdbc.query("SELECT set_config('app.order_actor_type','ADMIN',true),set_config('app.order_actor',?,true),set_config('app.order_reason','MANUAL_ORDER',true)",rs->null,actor);
            var draft=input.draft();
            var request=new CreateOrderRequest(draft.shippingType(),"CASH_ON_DELIVERY",input.recipientName(),input.phone(),
                    input.addressLine(),draft.couponCode(),null,input.quoteFingerprint());
            var order=orders.createManual(actor,draft.customerId(),"admin-"+actor+"-"+key,request,lines);
            jdbc.update("INSERT INTO admin.manual_orders(order_id,created_by) VALUES (?,?)",order.id(),actor);
            if(!input.note().isBlank())jdbc.update("INSERT INTO admin.order_notes(order_id,note,updated_by) VALUES (?,?,?)",order.id(),input.note().trim(),actor);
            AdminOperations.audit(jdbc,actor,"MANUAL_ORDER_CREATE",order.id());
            return order;
        });
        return current(result.id());
    }

    private OrderResponse current(String id) {
        return OrderResponse.from(repository.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy đơn hàng")));
    }

    public Object origin(String id) {
        if(repository.findById(id).isEmpty())throw new NotFoundException("Không tìm thấy đơn hàng");
        return jdbc.queryForList("SELECT created_by,created_at FROM admin.manual_orders WHERE order_id=?",id)
                .stream().findFirst().map(row->{row.put("type","ADMIN");return row;}).orElse(Map.of("type","CUSTOMER"));
    }
}
