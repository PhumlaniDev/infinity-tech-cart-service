package com.phumlanidev.cartservice.service.impl;

import com.phumlanidev.cartservice.config.KeycloakJwtAuthConverter;
import com.phumlanidev.cartservice.dto.CartDto;
import com.phumlanidev.cartservice.exception.cart.CartItemNotFoundException;
import com.phumlanidev.cartservice.mapper.CartMapper;
import com.phumlanidev.cartservice.model.Cart;
import com.phumlanidev.cartservice.model.CartItem;
import com.phumlanidev.cartservice.repository.CartRepository;
import com.phumlanidev.cartservice.utils.ProductServiceWrapper;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CartServiceImpl Tests")
class CartServiceImplTest {

  @Mock private CartRepository cartRepository;
  @Mock private CartMapper cartMapper;
  @Mock private HttpServletRequest httpServletRequest;
  @Mock private AuditLogServiceImpl auditLogService;
  @Mock private KeycloakJwtAuthConverter keycloakJwtAuthConverter;
  @Mock private ProductServiceWrapper productServiceWrapper;
  @Mock private TransactionTemplate transactionTemplate;

  @InjectMocks
  private CartServiceImpl cartService;

  private static final String USER_ID = "user-123";
  private static final String USERNAME = "phumlani";
  private static final String CLIENT_IP = "127.0.0.1";

  private Cart emptyCart;

  @BeforeEach
  void setUp() {
    lenient().when(keycloakJwtAuthConverter.getCurrentUserId()).thenReturn(USER_ID);
    lenient().when(keycloakJwtAuthConverter.getCurrentUsername()).thenReturn(USERNAME);
    lenient().when(httpServletRequest.getRemoteAddr()).thenReturn(CLIENT_IP);

    emptyCart = Cart.builder()
            .userId(USER_ID)
            .totalPrice(BigDecimal.ZERO)
            .items(new ArrayList<>())
            .build();
  }

  @Nested
  @DisplayName("getCartByUser")
  class GetCartByUser {

    @Test
    @DisplayName("returns CartDto for the current user")
    void shouldReturnCartDtoForCurrentUser() {
      CartDto expectedDto = new CartDto();
      when(cartRepository.findByUserId(USER_ID)).thenReturn(Optional.of(emptyCart));
      when(cartMapper.toDto(any(Cart.class), any(CartDto.class))).thenReturn(expectedDto);

      CartDto result = cartService.getCartByUser();

      assertThat(result).isEqualTo(expectedDto);
      verify(cartRepository).findByUserId(USER_ID);
    }

    @Test
    @DisplayName("creates a new cart when none exists, then returns its dto")
    void shouldCreateCartWhenNoneExistsAndReturnDto() {
      CartDto expectedDto = new CartDto();
      when(cartRepository.findByUserId(USER_ID)).thenReturn(Optional.empty());
      when(cartRepository.saveAndFlush(any(Cart.class))).thenReturn(emptyCart);
      when(cartRepository.findByUserId(USER_ID)).thenReturn(Optional.of(emptyCart));
      when(cartMapper.toDto(any(Cart.class), any(CartDto.class)))
              .thenReturn(expectedDto);

      CartDto result = cartService.getCartByUser();

      assertThat(result).isEqualTo(expectedDto);

      verify(cartRepository).existsByUserId(USER_ID);
      verify(cartRepository).saveAndFlush(any(Cart.class));
      verify(cartRepository).findByUserId(USER_ID);
    }
  }

  // ═══════════════════════════════════════════════════════════════
  // addProductToCart()
  // ═══════════════════════════════════════════════════════════════

  @Nested
  @DisplayName("addProductToCart()")
  class AddProductToCart {

    private static final Long   PRODUCT_ID    = 10L;
    private static final BigDecimal PRICE     = new BigDecimal("199.99");

    @Test
    @DisplayName("adds a new item when the product is not yet in the cart")
    void shouldAddNewItemWhenProductNotInCart() {
      mockTransactionTemplate();

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(productServiceWrapper.getProductPriceById(PRODUCT_ID))
              .thenReturn(PRICE);

      when(cartRepository.existsByUserId(USER_ID))
              .thenReturn(true);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.addProductToCart(PRODUCT_ID, 2);

      assertThat(emptyCart.getItems()).hasSize(1);

      CartItem addedItem = emptyCart.getItems().getFirst();

      assertThat(addedItem.getProductId()).isEqualTo(PRODUCT_ID);
      assertThat(addedItem.getQuantity()).isEqualTo(2);
      assertThat(addedItem.getPrice()).isEqualByComparingTo(PRICE);

      BigDecimal expectedTotal = PRICE.multiply(BigDecimal.valueOf(2));
      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(expectedTotal);
    }

    @Test
    @DisplayName("updates price but does NOT increment quantity for existing item — exposes the bug")
    void shouldIncrementQuantityWhenProductAlreadyInCart_currentlyBuggy() {

      mockTransactionTemplate();

      CartItem existing = CartItem.builder()
              .cartItemsId(1L)
              .productId(PRODUCT_ID)
              .quantity(1)
              .price(PRICE)
              .cart(emptyCart)
              .build();

      emptyCart.getItems().add(existing);

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(productServiceWrapper.getProductPriceById(PRODUCT_ID))
              .thenReturn(PRICE);

      when(cartRepository.existsByUserId(USER_ID))
              .thenReturn(true);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.addProductToCart(PRODUCT_ID, 3);

      assertThat(emptyCart.getItems()).hasSize(1);

      assertThat(existing.getQuantity()).isEqualTo(4); // 1 + 3 = 4

      assertThat(existing.getPrice()).isEqualByComparingTo(PRICE); // price should remain the same

      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(PRICE.multiply(BigDecimal.valueOf(4)));
    }

    @Test
    @DisplayName("recalculates total price after adding a new item")
    void shouldRecalculateTotalAfterAddingItem() {

      mockTransactionTemplate();

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(productServiceWrapper.getProductPriceById(PRODUCT_ID))
              .thenReturn(PRICE);

      when(cartRepository.existsByUserId(USER_ID))
              .thenReturn(true);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.addProductToCart(PRODUCT_ID, 2);

      assertThat(emptyCart.getItems()).hasSize(1);

      CartItem item = emptyCart.getItems().getFirst();

      assertThat(item.getProductId()).isEqualTo(PRODUCT_ID);
      assertThat(item.getQuantity()).isEqualTo(2);
      assertThat(item.getPrice()).isEqualByComparingTo(PRICE);

      BigDecimal expectedTotal = PRICE.multiply(BigDecimal.valueOf(2));
      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(expectedTotal);

      verify(cartRepository).findByUserIdForUpdate(USER_ID);
    }

    @Test
    @DisplayName("logs an audit event after adding a product")
    void shouldLogAuditEventAfterAddingProduct() {

      mockTransactionTemplate();

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(productServiceWrapper.getProductPriceById(PRODUCT_ID))
              .thenReturn(PRICE);

      when(cartRepository.existsByUserId(USER_ID))
              .thenReturn(true);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));
      cartService.addProductToCart(PRODUCT_ID, 2);

      verify(auditLogService).log(
              eq("ADD_PRODUCT_CART"),
              eq(USER_ID),
              eq(USERNAME),
              eq(CLIENT_IP),
              contains(String.valueOf(PRODUCT_ID))
      );
    }

    @Test
    @DisplayName("sets the cart reference on the new CartItem")
    void shouldSetCartReferenceOnNewItem() {

      mockTransactionTemplate();

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(productServiceWrapper.getProductPriceById(PRODUCT_ID))
              .thenReturn(PRICE);

      when(cartRepository.existsByUserId(USER_ID))
              .thenReturn(true);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));


      cartService.addProductToCart(PRODUCT_ID, 1);

      CartItem addedItem = emptyCart.getItems().getFirst();
      assertThat(addedItem.getCart()).isSameAs(emptyCart);
    }
  }

  // ═══════════════════════════════════════════════════════════════
  // removeCartItem()
  // ═══════════════════════════════════════════════════════════════

  @Nested
  @DisplayName("removeCartItem()")
  class RemoveCartItem {

    @Test
    @DisplayName("removes the correct item by cartItemId")
    void shouldRemoveItemByCartItemId() {

      mockTransactionTemplate();

      CartItem item1 = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(1)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      CartItem item2 = CartItem.builder()
              .cartItemsId(2L)
              .productId(20L)
              .quantity(2)
              .price(new BigDecimal("30.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems()
              .addAll(List.of(item1, item2));

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.removeCartItem(1L);

      assertThat(emptyCart.getItems()).hasSize(1);
      assertThat(emptyCart.getItems().getFirst().getCartItemsId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("does nothing when cartItemId does not exist in the cart")
    void shouldDoNothingWhenItemNotFound() {

      mockTransactionTemplate();

      CartItem item = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(1)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems().add(item);

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      assertThatThrownBy(() -> cartService.removeCartItem(999L))
              .isInstanceOf(CartItemNotFoundException.class)
              .hasMessageContaining("Cart item not found: 999");

      assertThat(emptyCart.getItems()).hasSize(1);
      assertThat(emptyCart.getItems().getFirst().getCartItemsId()).isEqualTo(1L);

      verifyNoInteractions(auditLogService);
    }

    @Test
    @DisplayName("recalculates total after removal")
    void shouldRecalculateTotalAfterRemoval() {

      mockTransactionTemplate();

      CartItem item1 = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(2)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      CartItem item2 = CartItem.builder()
              .cartItemsId(2L)
              .productId(20L)
              .quantity(1)
              .price(new BigDecimal("30.00"))
              .cart(emptyCart)
              .build();


      emptyCart.getItems().addAll(List.of(item1, item2));
      emptyCart.setTotalPrice(new BigDecimal("130.00")); // 2×50 + 1×30

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.removeCartItem(1L); // remove 2×50 item

      assertThat(emptyCart.getItems()).hasSize(1);
      assertThat(emptyCart.getTotalPrice()).isEqualByComparingTo(new BigDecimal("30.00")); // only 1×30
    }

    @Test
    @DisplayName("logs an audit event after removing an item")
    void shouldLogAuditEvent() {
      mockTransactionTemplate();

      CartItem item = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(1)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems().add(item);

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.removeCartItem(1L);

      verify(auditLogService).log(
              eq("REMOVE_CART_ITEM"),
              eq(USER_ID),
              eq(USERNAME),
              eq(CLIENT_IP),
              contains("1")
      );

      assertThat(emptyCart.getItems()).isEmpty();
    }
  }

  // ═══════════════════════════════════════════════════════════════
  // clearCart()
  // ═══════════════════════════════════════════════════════════════

  @Nested
  @DisplayName("clearCart()")
  class ClearCart {

    @Test
    @DisplayName("removes all items from the cart")
    void shouldClearAllItems() {

      mockTransactionTemplate();

      CartItem item = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(2)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems().add(item);
      emptyCart.setTotalPrice(new BigDecimal("100.00"));

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.clearCart();

      assertThat(emptyCart.getItems()).isEmpty();
      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("resets total price to zero after clearing")
    void shouldResetTotalPriceToZero() {

      mockTransactionTemplate();

      emptyCart.setTotalPrice(new BigDecimal("250.00"));

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.clearCart();

      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("does not throw when cart is already empty")
    void shouldNotThrowWhenCartAlreadyEmpty() {

      mockTransactionTemplate();

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      assertThatCode(() -> cartService.clearCart())
              .doesNotThrowAnyException();

      // emptyCart has no items — should be a no-op, not an exception
      assertThatCode(() -> cartService.clearCart())
              .doesNotThrowAnyException();

      assertThat(emptyCart.getItems()).isEmpty();
      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("logs an audit event after clearing")
    void shouldLogAuditEvent() {
      mockTransactionTemplate();

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.clearCart();

      verify(auditLogService).log(
              eq("CLEAR_CART"),
              eq(USER_ID),
              eq(USERNAME),
              eq(CLIENT_IP),
              anyString()
      );
    }
  }

  // ═══════════════════════════════════════════════════════════════
  // updateCartItemQuantity()
  // ═══════════════════════════════════════════════════════════════

  @Nested
  @DisplayName("updateCartItemQuantity()")
  class UpdateCartItemQuantity {

    @Test
    @DisplayName("updates quantity of the matching cart item")
    void shouldUpdateQuantityOfMatchingItem() {

      mockTransactionTemplate();

      CartItem item = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(1)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems().add(item);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.updateCartItemQuantity(1L, 5);

      assertThat(item.getQuantity()).isEqualTo(5);
    }

    @Test
    @DisplayName("does not modify other items in the cart")
    void shouldNotModifyOtherItems() {

      mockTransactionTemplate();

      CartItem item1 = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(1)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      CartItem item2 = CartItem.builder()
              .cartItemsId(2L)
              .productId(20L)
              .quantity(3)
              .price(new BigDecimal("20.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems().addAll(List.of(item1, item2));

      when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(emptyCart));

      cartService.updateCartItemQuantity(1L, 10);

      assertThat(item1.getQuantity()).isEqualTo(10);
      assertThat(item2.getQuantity()).isEqualTo(3); // unchanged
    }

    @Test
    @DisplayName("recalculates total after quantity update")
    void shouldRecalculateTotalAfterQuantityUpdate() {

      mockTransactionTemplate();

      CartItem item = CartItem.builder()
              .cartItemsId(1L)
              .productId(10L)
              .quantity(1)
              .price(new BigDecimal("50.00"))
              .cart(emptyCart)
              .build();

      emptyCart.getItems().add(item);

      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      cartService.updateCartItemQuantity(1L, 4);


      assertThat(item.getQuantity()).isEqualTo(4);
      assertThat(emptyCart.getTotalPrice())
              .isEqualByComparingTo(new BigDecimal("200.00")); // 4 × 50
    }

    @Test
    @DisplayName("does not save when cartItemId is not found")
    void shouldNotSaveWhenItemNotFound() {

      mockTransactionTemplate();

      when(keycloakJwtAuthConverter.getCurrentUserId())
              .thenReturn(USER_ID);

      // ifPresent means it silently skips — cart is still saved (recalculate + save always runs)
      when(cartRepository.findByUserIdForUpdate(USER_ID))
              .thenReturn(Optional.of(emptyCart));

      assertThatThrownBy(() -> cartService.updateCartItemQuantity(999L, 5))
              .isInstanceOf(CartItemNotFoundException.class)
              .hasMessageContaining("Cart item not found: 999");

      verify(cartRepository).findByUserIdForUpdate(USER_ID);
      verify(cartRepository, never()).save(any(Cart.class));
      verifyNoInteractions(auditLogService);
    }

    @Test
    @DisplayName("logs an audit event after updating quantity")
    void shouldLogAuditEvent() {

      mockTransactionTemplate();

      CartItem item = CartItem.builder().cartItemsId(1L).productId(10L)
              .quantity(1).price(new BigDecimal("50.00")).cart(emptyCart).build();
      emptyCart.getItems().add(item);

      when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(emptyCart));

      cartService.updateCartItemQuantity(1L, 3);

      verify(auditLogService).log(
              eq("UPDATE_CART_ITEM_QUANTITY"),
              eq(USER_ID),
              eq(USERNAME),
              eq(CLIENT_IP),
              contains("1")
      );
    }
  }

  // ═══════════════════════════════════════════════════════════════
  // recalculateCartTotal()
  // ═══════════════════════════════════════════════════════════════

  @Nested
  @DisplayName("recalculateCartTotal()")
  class RecalculateCartTotal {

    @Test
    @DisplayName("correctly sums price × quantity across all items")
    void shouldSumAllItemTotals() {
      CartItem item1 = CartItem.builder().cartItemsId(1L).productId(10L)
              .quantity(2).price(new BigDecimal("100.00")).cart(emptyCart).build();
      CartItem item2 = CartItem.builder().cartItemsId(2L).productId(20L)
              .quantity(3).price(new BigDecimal("50.00")).cart(emptyCart).build();
      emptyCart.getItems().addAll(List.of(item1, item2));

      cartService.recalculateCartTotal(emptyCart);

      // (2 × 100) + (3 × 50) = 200 + 150 = 350
      assertThat(emptyCart.getTotalPrice()).isEqualByComparingTo(new BigDecimal("350.00"));
    }

    @Test
    @DisplayName("sets total to zero when cart is empty")
    void shouldSetTotalToZeroForEmptyCart() {
      cartService.recalculateCartTotal(emptyCart);

      assertThat(emptyCart.getTotalPrice()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("handles single item correctly")
    void shouldHandleSingleItem() {
      CartItem item = CartItem.builder().cartItemsId(1L).productId(10L)
              .quantity(5).price(new BigDecimal("19.99")).cart(emptyCart).build();
      emptyCart.getItems().add(item);

      cartService.recalculateCartTotal(emptyCart);

      // 5 × 19.99 = 99.95
      assertThat(emptyCart.getTotalPrice()).isEqualByComparingTo(new BigDecimal("99.95"));
    }
  }

  private void mockTransactionTemplate() {
    doAnswer(invocation -> {
      Consumer<TransactionStatus> callback = invocation.getArgument(0);
      callback.accept(mock(TransactionStatus.class));
      return null;
    }).when(transactionTemplate)
            .executeWithoutResult(ArgumentMatchers.<Consumer<TransactionStatus>>any());
  }
}