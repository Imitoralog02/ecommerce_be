package com.neora.customer.returns;

import com.neora.shared.error.ConflictException;
import com.neora.customer.wishlist.CatalogClient;
import com.neora.customer.wishlist.CatalogProductResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

@Service
public class ReturnService {
    private final OrderReturnClient orders;
    private final ReturnRepository requests;
    private final CatalogClient catalog;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public ReturnService(OrderReturnClient orders,ReturnRepository requests,CatalogClient catalog) { this(orders,requests,catalog,Clock.systemUTC()); }
    ReturnService(OrderReturnClient orders,ReturnRepository requests,CatalogClient catalog,Clock clock) { this.orders=orders;this.requests=requests;this.catalog=catalog;this.clock=clock; }

    public ReturnResponse.Eligibility eligibility(String user,String token,String orderId) {
        var owned=orders.getOwned(orderId,token);
        String problem=problem(owned);
        var options=owned.order().items().stream().map(i->new ReturnResponse.Option(i.productId(),i.selectedSize(),i.selectedColor(),i.quantity(),
                Math.max(0,i.quantity()-requests.used(user,orderId,i.productId(),i.selectedSize(),i.selectedColor())))).toList();
        if(problem==null && options.stream().noneMatch(i->i.remainingQuantity()>0)) problem="Các sản phẩm đã có yêu cầu đổi trả";
        return new ReturnResponse.Eligibility(problem==null,problem==null?"Có thể gửi yêu cầu trong 30 ngày từ ngày giao hàng":problem,
                owned.deliveredAt()==null?null:owned.deliveredAt().plus(Duration.ofDays(30)),options);
    }
    private String problem(OrderReturnClient.Verified owned) {
        if(!"DELIVERED".equals(owned.order().status())) return "Chỉ có thể đổi trả đơn hàng đã giao";
        if(owned.deliveredAt()==null || owned.deliveredAt().isAfter(clock.instant())) return "Chưa xác minh được ngày giao hàng. Vui lòng liên hệ hỗ trợ";
        if(!clock.instant().isBefore(owned.deliveredAt().plus(Duration.ofDays(30)))) return "Đơn hàng đã quá thời hạn đổi trả 30 ngày";
        return null;
    }
    public ReturnResponse create(String user,String token,UUID key,ReturnRequest input) {
        var items=input.items().stream().map(i->new ReturnRequest.Item(i.productId(),i.selectedSize(),i.selectedColor(),i.quantity(),
                input.solution()==ReturnRequest.Solution.EXCHANGE && i.targetSize()!=null?i.targetSize().trim():null))
                .sorted(Comparator.comparing(ReturnRequest.Item::productId).thenComparing(ReturnRequest.Item::selectedSize).thenComparing(ReturnRequest.Item::selectedColor)).toList();
        var request=new ReturnRequest(input.orderId(),items,input.reason(),input.solution(),input.note().trim(),input.images());
        if(new HashSet<>(request.images()).size()!=request.images().size()) throw invalid("Ảnh minh chứng không được trùng lặp");
        var variants=new HashSet<List<String>>();
        for(var i:items) {
            if(!variants.add(List.of(i.productId(),i.selectedSize(),i.selectedColor()))) throw invalid("Sản phẩm cùng phân loại không được lặp lại");
            if(request.solution()==ReturnRequest.Solution.EXCHANGE && (i.targetSize()==null || i.targetSize().isBlank() || i.targetSize().equals(i.selectedSize())))
                throw invalid("Vui lòng chọn size khác cho từng sản phẩm cần đổi");
        }
        if(request.reason()==ReturnRequest.Reason.OTHER && request.note().codePointCount(0,request.note().length())<10) throw invalid("Vui lòng mô tả lý do khác ít nhất 10 ký tự");
        var replay=requests.replay(user,key,request);
        if(replay.isPresent()) return replay.get();
        var owned=orders.getOwned(request.orderId(),token);
        String problem=problem(owned); if(problem!=null) throw new ConflictException(problem);
        var snapshots=new ArrayList<ReturnResponse.Item>();
        BigDecimal gross=BigDecimal.ZERO;
        var products=new HashMap<String,CatalogProductResponse>();
        for(var i:items) {
            var purchased=owned.order().items().stream().filter(p->p.productId().equals(i.productId()) && p.selectedSize().equals(i.selectedSize()) && p.selectedColor().equals(i.selectedColor()))
                    .findFirst().orElseThrow(()->invalid("Sản phẩm hoặc phân loại không thuộc đơn hàng"));
            if(i.quantity()>purchased.quantity()) throw invalid("Số lượng đổi trả vượt số lượng đã mua");
            if(request.solution()==ReturnRequest.Solution.EXCHANGE) {
                CatalogProductResponse product;
                try { product=products.computeIfAbsent(i.productId(),catalog::getProduct); }
                catch(com.neora.shared.error.NotFoundException missing) { throw new ConflictException("Sản phẩm hiện không còn để đổi size. Vui lòng chọn trả hàng hoặc liên hệ hỗ trợ"); }
                catch(org.springframework.web.client.RestClientException unavailable) { throw new ReturnException(HttpStatus.SERVICE_UNAVAILABLE,"Chưa kiểm tra được size muốn đổi. Vui lòng thử lại"); }
                if(product==null || product.availableSizes()==null || !product.availableSizes().contains(i.targetSize())) throw invalid("Size muốn đổi hiện không có trong danh mục sản phẩm");
            }
            snapshots.add(new ReturnResponse.Item(i.productId(),purchased.title(),i.selectedSize(),i.selectedColor(),i.quantity(),i.targetSize()));
            gross=gross.add(purchased.unitPrice().multiply(BigDecimal.valueOf(i.quantity())));
        }
        BigDecimal cap=gross.multiply(owned.order().subtotal().subtract(owned.order().discount())).divide(owned.order().subtotal(),0,RoundingMode.DOWN);
        return requests.create(user,key,request,owned.order().items(),snapshots,cap);
    }
    private ReturnException invalid(String message) { return new ReturnException(HttpStatus.BAD_REQUEST,message); }
}
