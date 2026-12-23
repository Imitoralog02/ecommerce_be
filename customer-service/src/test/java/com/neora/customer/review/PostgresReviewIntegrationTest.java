package com.neora.customer.review;

import com.neora.customer.media.*;
import com.neora.shared.error.*;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresReviewIntegrationTest {
    private PostgresTestDatabase db;
    private ReviewRepository reviews;
    private MediaImageRepository media;
    private final byte[] payload=new byte[]{(byte)255,(byte)216,1,2};
    @BeforeAll void connect() {
        db=new PostgresTestDatabase("customer");
        db.context().register(ReviewRepository.class);
        db.context().registerBean(MediaImageRepository.class,()->new MediaImageRepository(db.jdbc(),50,50*1024*1024));
        db.context().refresh();
        reviews=db.context().getBean(ReviewRepository.class); media=db.context().getBean(MediaImageRepository.class);
    }
    @AfterAll void cleanup() { if(db!=null) db.close(); }
    private String unique() { return UUID.randomUUID().toString(); }
    private ReviewRequest request(String order,int rating,List<UUID> images) {
        return new ReviewRequest(order,"M","Đen",rating,"Chất vải mềm và đường may rất đẹp",ReviewRequest.Fit.TRUE_TO_SIZE,162,48,images,true);
    }
    private UUID upload(String owner) { return UUID.fromString(media.create(owner,MediaPurpose.REVIEW,new ImageNormalizer.Image(payload,1,1)).id()); }

    @Test void publicationCopiesOnlyOwnedImagesAndPrivateDeleteDoesNotRevokePublishedCopy() {
        String owner=unique(),product=unique(); UUID original=upload(owner);
        var review=reviews.create(owner,product,request(unique(),5,List.of(original)));
        assertThat(review.mine()).isTrue(); assertThat(review.verifiedPurchase()).isTrue();
        assertThat(reviews.list(product,null,0,20,ReviewResponse.Filter.ALL).content().getFirst().mine()).isFalse();
        UUID published=UUID.fromString(review.imageIds().getFirst());
        assertThat(reviews.image(UUID.fromString(review.id()),published)).isEqualTo(payload);
        media.delete(owner,original);
        assertThat(reviews.image(UUID.fromString(review.id()),published)).isEqualTo(payload);
        assertThatThrownBy(()->reviews.delete(UUID.fromString(review.id()),"another")).isInstanceOf(NotFoundException.class);
        reviews.delete(UUID.fromString(review.id()),owner);
        assertThatThrownBy(()->reviews.image(UUID.fromString(review.id()),published)).isInstanceOf(NotFoundException.class);
    }
    @Test void foreignMissingAndEvidencePhotosRollBackWholePublication() {
        String owner=unique(),other=unique(),product=unique();
        UUID own=upload(owner),foreign=upload(other);
        assertThatThrownBy(()->reviews.create(owner,product,request(unique(),5,List.of(own,foreign)))).isInstanceOf(NotFoundException.class);
        UUID evidence=UUID.fromString(media.create(owner,MediaPurpose.RETURN_EVIDENCE,new ImageNormalizer.Image(payload,1,1)).id());
        assertThatThrownBy(()->reviews.create(owner,product,request(unique(),5,List.of(evidence)))).isInstanceOf(NotFoundException.class);
        assertThat(reviews.list(product,owner,0,20,ReviewResponse.Filter.ALL).totalElements()).isZero();
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM review.published_images i JOIN review.product_reviews r ON i.review_id=r.id WHERE r.product_id=?",Long.class,product)).isZero();
    }
    @Test void repeatedAndConcurrentCreateHaveOneReviewAndOnePhotoSnapshot() throws Exception {
        String owner=unique(),product=unique(); UUID image=upload(owner); var input=request(unique(),5,List.of(image));
        var ids=PostgresTestDatabase.concurrently(IntStream.range(0,6).mapToObj(i->(Callable<String>)()->reviews.create(owner,product,input).id()).toList());
        assertThat(new HashSet<>(ids)).hasSize(1);
        assertThat(reviews.list(product,null,0,20,ReviewResponse.Filter.ALL).summary().count()).isEqualTo(1);
        assertThatThrownBy(()->reviews.create(owner,product,request(input.orderId(),4,List.of(image)))).isInstanceOf(ConflictException.class);
    }
    @Test void pagesAndFiltersKeepGlobalSummaryAndRealRatingCounts() {
        String owner=unique(),product=unique();
        reviews.create(owner,product,request(unique(),5,List.of(upload(owner))));
        reviews.create(owner,product,new ReviewRequest(unique(),"M","Đen",3,"Một đánh giá không chia sẻ số đo",ReviewRequest.Fit.SMALL,null,null,List.of(),false));
        reviews.create(owner,product,request(unique(),1,List.of()));
        var first=reviews.list(product,null,0,2,ReviewResponse.Filter.ALL);
        assertThat(first.content()).hasSize(2); assertThat(first.totalPages()).isEqualTo(2);
        assertThat(reviews.list(product,null,1,2,ReviewResponse.Filter.ALL).content()).hasSize(1);
        var withImages=reviews.list(product,null,0,20,ReviewResponse.Filter.WITH_IMAGES);
        assertThat(withImages.content()).hasSize(1); assertThat(withImages.summary().count()).isEqualTo(3);
        assertThat(withImages.summary().averageRating()).isEqualTo(3);
        assertThat(withImages.summary().ratingCounts()).containsEntry(5,1L).containsEntry(4,0L).containsEntry(1,1L);
        assertThat(reviews.list(product,null,0,20,ReviewResponse.Filter.MEASURED).totalElements()).isEqualTo(2);
        assertThat(reviews.list(product,null,0,20,ReviewResponse.Filter.FIVE_STARS).totalElements()).isEqualTo(1);
    }
    @Test void votesAreIdempotentOwnerIsExcludedAndDeletionCascades() throws Exception {
        String owner=unique(),voter=unique(),product=unique(); var review=reviews.create(owner,product,request(unique(),5,List.of()));
        UUID id=UUID.fromString(review.id());
        assertThatThrownBy(()->reviews.helpful(id,owner,true)).isInstanceOf(ConflictException.class);
        PostgresTestDatabase.concurrently(IntStream.range(0,6).mapToObj(i->(Callable<Integer>)()->reviews.helpful(id,voter,true).helpfulCount()).toList());
        assertThat(reviews.get(id,voter).helpfulCount()).isEqualTo(1); assertThat(reviews.get(id,voter).helpfulByMe()).isTrue();
        assertThat(reviews.helpful(id,voter,false).helpfulCount()).isZero();
        reviews.helpful(id,voter,true); reviews.delete(id,owner);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM review.helpful_votes WHERE review_id=?",Long.class,id)).isZero();
    }
}
