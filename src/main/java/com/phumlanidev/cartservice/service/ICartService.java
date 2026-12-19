package com.phumlanidev.cartservice.service;


import com.phumlanidev.cartservice.dto.CartDto;
import com.phumlanidev.cartservice.model.Cart;

import java.util.concurrent.ExecutionException;

public interface ICartService {

  CartDto getCartByUser();

  void addProductToCart(Long productId, Integer quantity) throws ExecutionException, InterruptedException;

  void removeCartItem(Long cartItemId);

  void clearCart();

  void updateCartItemQuantity(Long cartItemId, Integer quantity);

  void recalculateCartTotal(Cart cart);
}
