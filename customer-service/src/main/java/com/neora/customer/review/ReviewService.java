package com.neora.customer.review;

import com.neora.shared.error.ConflictException;
import org.springframework.stereotype.Service;

@Service
public class ReviewService {
    private final OrderReviewClient orders;
    private final ReviewRepository reviews;
    public ReviewService(OrderReviewClient orders,ReviewRepository reviews) { this.orders=orders; this.reviews=reviews; }
    public ReviewResponse create(String userId,String token,String productId,ReviewRequest request) {
        if(productId.isBlank() || productId.length()>100 || request.comment().trim().codePointCount(0,request.comment().trim().length())<10)
            throw new IllegalArgumentException("Nội dung đánh giá chưa hợp lệ");
        if(request.images().size()>5 || request.images().stream().distinct().count()!=request.images().size())
            throw new IllegalArgumentException("Tối đa 5 ảnh khác nhau cho mỗi đánh giá");
        if(!request.images().isEmpty() && !request.publishImages())
            throw new IllegalArgumentException("Cần đồng ý công khai ảnh cùng đánh giá");
        var order=orders.getOwnedOrder(request.orderId(),token);
        if(!"DELIVERED".equals(order.status())) throw new ConflictException("Chỉ đánh giá sau khi đơn đã giao hàng");
        boolean purchased=order.items().stream().anyMatch(item -> productId.equals(item.productId()) &&
                request.selectedSize().equals(item.selectedSize()) && request.selectedColor().equals(item.selectedColor()));
        if(!purchased) throw new IllegalArgumentException("Phân loại sản phẩm không thuộc đơn hàng này");
        return reviews.create(userId,productId,request);
    }
}
