package com.phumlanidev.cartservice.utils;

import com.phumlanidev.cartservice.client.ProductClient;
import com.phumlanidev.cartservice.exception.ProductNotFoundException;
import com.phumlanidev.cartservice.exception.ProductUnavailableException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductServiceWrapper {

  private final ProductClient productClient;

  @CircuitBreaker(name = "productService", fallbackMethod = "priceFallback")
  @Retry(name = "productService")
  public BigDecimal getProductPriceById(Long productId) {
    return productClient.getProductPriceById(productId);
  }

  public BigDecimal priceFallback(Long productId, FeignException.NotFound ex) {
    throw new ProductNotFoundException(productId);
  }

  public BigDecimal priceFallback(Long productId, Throwable ex) {
    log.error("Price lookup failed for product {}: : {}. Falling back to price 0",
            productId, ex.getMessage());
    return BigDecimal.ZERO;
  }
}
