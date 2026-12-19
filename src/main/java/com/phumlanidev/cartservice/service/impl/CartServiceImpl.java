package com.phumlanidev.cartservice.service.impl;

import com.phumlanidev.cartservice.config.KeycloakJwtAuthConverter;
import com.phumlanidev.cartservice.dto.CartDto;
import com.phumlanidev.cartservice.exception.cart.CartItemNotFoundException;
import com.phumlanidev.cartservice.mapper.CartMapper;
import com.phumlanidev.cartservice.model.Cart;
import com.phumlanidev.cartservice.model.CartItem;
import com.phumlanidev.cartservice.repository.CartRepository;
import com.phumlanidev.cartservice.service.ICartService;
import com.phumlanidev.cartservice.utils.ProductServiceWrapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;

@Service
@RequiredArgsConstructor
@Slf4j
public class CartServiceImpl implements ICartService {

  private final CartRepository cartRepository;
  private final CartMapper cartMapper;
  private final HttpServletRequest request;
  private final AuditLogServiceImpl auditLogService;
  private final ProductServiceWrapper productServiceWrapper;
  private final KeycloakJwtAuthConverter keycloakJwtAuthConverter;
  private final TransactionTemplate transactionTemplate;


  @Override
  public CartDto getCartByUser() {
    String userId = keycloakJwtAuthConverter.getCurrentUserId();
    ensureCartExists(userId);
    Cart cart = cartRepository.findByUserId(userId)
            .orElseThrow(() -> new IllegalStateException("Cart missing for user: " + userId));
    return cartMapper.toDto(cart, new CartDto());
  }

  @Override
  public void addProductToCart(Long productId, Integer quantity) {
    String userId = keycloakJwtAuthConverter.getCurrentUserId();


    // Fetch product price from product service
    BigDecimal productPrice = productServiceWrapper.getProductPriceById(productId);
    ensureCartExists(userId);

    transactionTemplate.executeWithoutResult(_ -> {
      Cart cart = cartRepository.findByUserIdForUpdate(userId)
              .orElseThrow(() -> new CartItemNotFoundException(STR."Cart missing for user: \{userId}"));
      cart.getItems().stream()
              .filter(i -> i.getProductId().equals(productId))
              .findFirst()
              .ifPresentOrElse(
                      existingItem -> {
                        existingItem.setQuantity(existingItem.getQuantity() + quantity);
                        existingItem.setPrice(productPrice);
                      }, () ->
                        cart.getItems().add(CartItem.builder()
                                .productId(productId)
                                .quantity(quantity)
                                .price(productPrice)
                                .cart(cart) // Set the cart reference
                                .build()));
              recalculateCartTotal(cart);
    });

    logAudit("ADD_PRODUCT_CART",
            STR."Product added to cart: \{productId}, Quantity: \{quantity}");

  }

  @Override
  public void removeCartItem(Long cartItemId) {
    String userId = keycloakJwtAuthConverter.getCurrentUserId();
    transactionTemplate.executeWithoutResult(_ -> {
      Cart cart = cartRepository.findByUserIdForUpdate(userId)
              .orElseThrow(() -> new CartItemNotFoundException(STR."Cart not found: \{cartItemId}"));
      if (!cart.getItems().removeIf(i -> i.getCartItemsId().equals(cartItemId))) {
        throw new CartItemNotFoundException(STR."Cart item not found: \{cartItemId}");
      }
      recalculateCartTotal(cart);
    });

    logAudit("REMOVE_CART_ITEM",
            STR."Cart item removed: \{cartItemId}");
  }

  @Override
  public void clearCart() {
    String userId = keycloakJwtAuthConverter.getCurrentUserId();

    transactionTemplate.executeWithoutResult(_ -> cartRepository.findByUserIdForUpdate(userId)
            .ifPresent(cart -> {
              cart.getItems().clear();
              cart.setTotalPrice(BigDecimal.ZERO);
            }));

    logAudit("CLEAR_CART",
            STR."Cart cleared for user: \{userId}");
  }

  @Override
  public void updateCartItemQuantity(Long cartItemId, Integer quantity) {
    String userId = keycloakJwtAuthConverter.getCurrentUserId();
    transactionTemplate.executeWithoutResult(_ -> {
      Cart cart = cartRepository.findByUserIdForUpdate(userId)
              .orElseThrow(() -> new CartItemNotFoundException(STR."Cart missing for user: \{userId}"));
      CartItem itemToRemove = cart.getItems().stream()
              .filter(item -> item.getCartItemsId().equals(cartItemId))
              .findFirst()
              .orElseThrow(() -> new CartItemNotFoundException(STR."Cart item not found: \{cartItemId}"));
      itemToRemove.setQuantity(quantity);
      recalculateCartTotal(cart);
    });

    logAudit("UPDATE_CART_ITEM_QUANTITY",
            STR."Cart item quantity updated: \{cartItemId}, New Quantity: \{quantity}");
  }

  @Override
  public void recalculateCartTotal(Cart cart) {
    BigDecimal total = cart.getItems().stream()
            .map(item -> item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    cart.setTotalPrice(total);
  }

  private void ensureCartExists(String userId) {
    if (cartRepository.existsByUserId(userId)) {
      return;
    }
    try {
      cartRepository.saveAndFlush(Cart.builder()
              .userId(userId)
              .totalPrice(BigDecimal.ZERO)
              .items(new ArrayList<>())
              .build());
    } catch (DataIntegrityViolationException e) {
      // Handle exception appropriately
      log.debug("Cart  for user {} was created concurrently:", userId, e);
    }
  }

  private void logAudit(String action, String details) {
    String clientIp = request.getRemoteAddr();
    String username = keycloakJwtAuthConverter.getCurrentUsername();
    String userId = keycloakJwtAuthConverter.getCurrentUserId();


    auditLogService.log(
            action,
            userId,
            username,
            clientIp,
            details
    );
  }
}