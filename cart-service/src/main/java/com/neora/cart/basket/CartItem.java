package com.neora.cart.basket;

public record CartItem(String id, String productId, String selectedSize, String selectedColor, int quantity, Long revision) {
    public CartItem { revision=revision==null ? 0L:revision; }
    public CartItem(String id,String productId,String selectedSize,String selectedColor,int quantity) {
        this(id,productId,selectedSize,selectedColor,quantity,0L);
    }
    public CartItem withQuantity(int newQuantity) {
        return new CartItem(id, productId, selectedSize, selectedColor, newQuantity, Math.addExact(revision,1));
    }
}
