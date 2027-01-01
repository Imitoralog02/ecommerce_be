package com.neora.inventory;

import com.neora.inventory.flashsale.FlashSale;
import com.neora.inventory.flashsale.FlashSaleAllocationRepository;
import com.neora.inventory.flashsale.FlashSaleRepository;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "BUSINESS_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresFlashSaleIntegrationTest {
    private PostgresTestDatabase database;
    private FlashSaleRepository campaigns;
    private FlashSaleAllocationRepository allocations;

    @BeforeAll void connect() {
        database = new PostgresTestDatabase("flashsale");
        database.context().register(FlashSaleRepository.class, FlashSaleAllocationRepository.class);
        database.context().refresh();
        campaigns = database.context().getBean(FlashSaleRepository.class);
        allocations = database.context().getBean(FlashSaleAllocationRepository.class);
    }
    @AfterAll void cleanup() { if (database != null) database.close(); }

    @Test void campaignPreservesIdOfferOrderExactPriceAndLegacyQuota() {
        FlashSale campaign = campaign(List.of(new FlashSale.Offer("second", new BigDecimal("123456.78"), 5),
                new FlashSale.Offer("first", BigDecimal.TEN, null)));
        campaigns.insert(campaign);
        FlashSale saved = campaigns.findById(campaign.id()).orElseThrow();
        assertThat(saved.title()).isEqualTo("Ưu đãi NÉORA");
        assertThat(saved.offers()).extracting(FlashSale.Offer::productId).containsExactly("second", "first");
        assertThat(saved.offers().getFirst().salePrice()).isEqualByComparingTo("123456.78");
        assertThat(saved.offers().getLast().quota()).isNull();
        assertThat(campaigns.findAll()).extracting(FlashSale::id).contains(campaign.id());
    }

    @Test void duplicateCampaignDoesNotReplaceExistingOffers() {
        FlashSale campaign = campaign(List.of(new FlashSale.Offer("product", BigDecimal.TEN, 5)));
        campaigns.insert(campaign);
        assertThatThrownBy(() -> campaigns.insert(new FlashSale(campaign.id(), "Changed", campaign.startsAt(),
                campaign.endsAt(), false, List.of()))).isInstanceOf(DuplicateKeyException.class);
        assertThat(campaigns.findById(campaign.id()).orElseThrow().offers()).hasSize(1);
    }

    @Test void invalidOfferRollsBackEntireCampaign() {
        FlashSale campaign = campaign(List.of(new FlashSale.Offer("valid", BigDecimal.TEN, 5),
                new FlashSale.Offer("invalid", BigDecimal.ZERO, 5)));
        assertThatThrownBy(() -> campaigns.insert(campaign)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(campaigns.findById(campaign.id())).isEmpty();
        assertThat(database.jdbc().queryForObject("SELECT COUNT(*) FROM catalog_ref.flash_sale_offers WHERE campaign_id = ?",
                Integer.class, campaign.id())).isZero();
    }

    @Test void allocationRequiresExistingOfferAndCampaignCannotBeDeletedWhileAllocated() {
        FlashSale campaign = campaign(List.of(new FlashSale.Offer("product", BigDecimal.TEN, 5)));
        campaigns.insert(campaign);
        assertThatThrownBy(() -> allocations.createIfAbsent("missing:" + campaign.id(), campaign.id(), "missing", 5))
                .isInstanceOf(DataIntegrityViolationException.class);
        allocations.createIfAbsent(campaign.id() + ":product", campaign.id(), "product", 5);
        assertThatThrownBy(() -> database.jdbc().update("DELETE FROM catalog_ref.flash_sales WHERE id = ?", campaign.id()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(campaigns.findById(campaign.id())).isPresent();
    }

    private FlashSale campaign(List<FlashSale.Offer> offers) {
        for (var offer : offers) ProductTestData.insert(database.jdbc(), offer.productId());
        return new FlashSale(UUID.randomUUID().toString(), "Ưu đãi NÉORA", Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(600), true, offers);
    }
}
