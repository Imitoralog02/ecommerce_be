package com.neora.inventory.inventory;

import com.neora.inventory.reference.Product;
import com.neora.inventory.flashsale.FlashSaleAllocationService;
import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.error.NotFoundException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
public class InventoryService {
    private final InventoryRepository inventory;
    private final ProductRepository products;
    private final FlashSaleAllocationService flashSales;

    public InventoryService(InventoryRepository inventory, ProductRepository products, FlashSaleAllocationService flashSales) {
        this.inventory = inventory;
        this.products = products;
        this.flashSales = flashSales;
    }

    public Availability availability(String productId, String size, String color) {
        validateVariant(productId, size, color);
        InventoryVariant stock = inventory.findById(stockId(productId, size, color)).orElse(null);
        return new Availability(productId, size, color, stock == null || !inventory.isActive(stock.id()) ? 0 : stock.available());
    }

    @Transactional
    public void reserve(String orderId, List<Line> requested) {
        validateOrderId(orderId);
        List<Line> lines = normalize(requested);
        inventory.lockOrder(orderId);
        if (!inventory.prepareBatch(orderId,fingerprint(lines),lines,"RESERVED")) return;
        for (Line line : lines) validateVariant(line.productId(), line.size(), line.color());
        // All stock and sale quota writes share one PostgreSQL transaction. A failed
        // request cannot release a reservation committed by an earlier request.
        for (Line line : lines) inventory.reserve(stockId(line.productId(), line.size(), line.color()), orderId, line.quantity());
        for (SaleLine sale : saleLines(lines)) {
            flashSales.reserve(orderId, sale.campaignId(), sale.productId(), sale.quantity(), sale.unitPrice());
        }
    }

    @Transactional
    public void release(String orderId, List<Line> requested) {
        validateOrderId(orderId);
        List<Line> lines = normalize(requested);
        inventory.lockOrder(orderId);
        if (!inventory.prepareBatch(orderId,fingerprint(lines),lines,"RELEASED")) return;
        for (Line line : lines) inventory.release(stockId(line.productId(), line.size(), line.color()), orderId, line.quantity());
        for (SaleLine sale : saleLines(lines)) flashSales.release(orderId, sale.campaignId(), sale.productId(), sale.quantity());
        inventory.closeBatch(orderId,"RELEASED");
    }

    @Transactional
    public void finalizeReservation(String orderId, List<Line> requested) {
        validateOrderId(orderId);
        List<Line> lines = normalize(requested);
        inventory.lockOrder(orderId);
        if (!inventory.prepareBatch(orderId,fingerprint(lines),lines,"FINALIZED")) return;
        for (Line line : lines) inventory.finalizeReservation(stockId(line.productId(), line.size(), line.color()), orderId, line.quantity());
        for (SaleLine sale : saleLines(lines)) flashSales.finalizeReservation(orderId, sale.campaignId(), sale.productId(), sale.quantity());
        inventory.closeBatch(orderId,"FINALIZED");
    }

    private String stockId(String productId, String size, String color) {
        return inventory.findIdByVariant(productId, size, color)
                .orElseGet(() -> variantId(productId, size, color));
    }

    private String fingerprint(List<Line> lines) {
        StringBuilder canonical=new StringBuilder();
        for(var line:lines) for(String field:List.of(line.productId(),line.size(),line.color(),
                Integer.toString(line.quantity()),line.flashSaleId()==null ? "":line.flashSaleId(),
                line.unitPrice()==null ? "":line.unitPrice().stripTrailingZeros().toPlainString())) {
            canonical.append(field.length()).append(':').append(field);
        }
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    private List<Line> normalize(List<Line> requested) {
        if (requested == null || requested.isEmpty()) throw new IllegalArgumentException("Danh sách sản phẩm trống");
        Map<String, Line> merged = new java.util.LinkedHashMap<>();
        for (Line line : requested) {
            if (line == null || line.productId() == null || line.productId().isBlank()
                    || line.size() == null || line.size().isBlank()
                    || line.color() == null || line.color().isBlank()
                    || line.quantity() < 1 || line.quantity() > 99) {
                throw new IllegalArgumentException("Biến thể hoặc số lượng sản phẩm không hợp lệ");
            }
            String id = variantId(line.productId(), line.size(), line.color());
            Line existing = merged.get(id);
            if (existing != null && (!java.util.Objects.equals(existing.flashSaleId(), line.flashSaleId())
                    || !java.util.Objects.equals(existing.unitPrice(), line.unitPrice()))) {
                throw new IllegalArgumentException("Giá hoặc chương trình Flash Sale không nhất quán");
            }
            if (line.flashSaleId() != null && (line.flashSaleId().isBlank() || line.unitPrice() == null)) {
                throw new IllegalArgumentException("Thông tin Flash Sale không hợp lệ");
            }
            int quantity = existing == null ? line.quantity() : existing.quantity() + line.quantity();
            if (quantity > 99) throw new IllegalArgumentException("Số lượng sản phẩm vượt quá 99");
            merged.put(id, new Line(line.productId(), line.size(), line.color(), quantity,
                    line.flashSaleId(), line.unitPrice()));
        }
        return merged.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).toList();
    }

    private List<SaleLine> saleLines(List<Line> lines) {
        Map<String, SaleLine> merged = new java.util.LinkedHashMap<>();
        for (Line line : lines) {
            if (line.flashSaleId() == null) continue;
            String key = line.flashSaleId() + "\u0000" + line.productId();
            SaleLine existing = merged.get(key);
            if (existing != null && existing.unitPrice().compareTo(line.unitPrice()) != 0) {
                throw new IllegalArgumentException("Giá Flash Sale không nhất quán trong đơn hàng");
            }
            merged.put(key, new SaleLine(line.flashSaleId(), line.productId(),
                    line.quantity() + (existing == null ? 0 : existing.quantity()), line.unitPrice()));
        }
        return merged.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).toList();
    }

    private void validateVariant(String productId, String size, String color) {
        Product product = products.findById(productId).filter(Product::active)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm"));
        if (product.availableSizes() == null || !product.availableSizes().contains(size)
                || product.colorNames() == null || !product.colorNames().contains(color)) {
            throw new IllegalArgumentException("Biến thể sản phẩm không hợp lệ");
        }
    }

    private void validateOrderId(String orderId) {
        if (orderId == null || !orderId.matches("ord_[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Mã đơn hàng không hợp lệ");
        }
    }

    public static String variantId(String productId, String size, String color) {
        try {
            byte[] data = (productId + "\u0000" + size + "\u0000" + color).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 không khả dụng", ex);
        }
    }

    public record Line(String productId, String size, String color, int quantity,
                       String flashSaleId, java.math.BigDecimal unitPrice) {
        public Line(String productId, String size, String color, int quantity) {
            this(productId, size, color, quantity, null, null);
        }
    }
    public record Availability(String productId, String size, String color, int available) {}
    private record SaleLine(String campaignId, String productId, int quantity,
                            java.math.BigDecimal unitPrice) {}
}
