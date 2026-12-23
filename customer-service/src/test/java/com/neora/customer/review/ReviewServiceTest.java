package com.neora.customer.review;

import com.neora.shared.error.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewServiceTest {
    private final OrderReviewClient orders=mock(OrderReviewClient.class);
    private final ReviewRepository reviews=mock(ReviewRepository.class);
    private final ReviewService service=new ReviewService(orders,reviews);
    private ReviewRequest input(List<UUID> images,boolean publish) { return new ReviewRequest("order","M","Đen",5,"Sản phẩm mặc vừa và rất đẹp",ReviewRequest.Fit.TRUE_TO_SIZE,null,null,images,publish); }
    @Test void onlyOwnedDeliveredMatchingVariantCanReachStorage() {
        var input=input(List.of(),false);
        when(orders.getOwnedOrder("order","token")).thenReturn(new OrderReviewClient.Purchase("order","SHIPPED",List.of(new OrderReviewClient.Item("p","M","Đen"))));
        assertThatThrownBy(()->service.create("owner","token","p",input)).isInstanceOf(ConflictException.class);
        when(orders.getOwnedOrder("order","token")).thenReturn(new OrderReviewClient.Purchase("order","DELIVERED",List.of(new OrderReviewClient.Item("p","L","Đen"))));
        assertThatThrownBy(()->service.create("owner","token","p",input)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(reviews);
        when(orders.getOwnedOrder("order","token")).thenReturn(new OrderReviewClient.Purchase("order","DELIVERED",List.of(new OrderReviewClient.Item("p","M","Đen"))));
        service.create("owner","token","p",input); verify(reviews).create("owner","p",input);
    }
    @Test void explicitPhotoConsentAndUniqueFiveImageLimitAreEnforced() {
        UUID image=UUID.randomUUID();
        assertThatThrownBy(()->service.create("owner","token","p",input(List.of(image),false))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service.create("owner","token","p",input(List.of(image,image),true))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service.create("owner","token","p",input(java.util.stream.IntStream.range(0,6).mapToObj(i->UUID.randomUUID()).toList(),true))).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(orders,reviews);
    }
    @Test void orderLookupDenialCannotBecomeAReview() {
        when(orders.getOwnedOrder("order","token")).thenThrow(new NotFoundException("Không tìm thấy"));
        assertThatThrownBy(()->service.create("owner","token","p",input(List.of(),false))).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(reviews);
    }
}
