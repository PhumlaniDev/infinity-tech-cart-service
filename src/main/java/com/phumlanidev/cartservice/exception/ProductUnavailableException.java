package com.phumlanidev.cartservice.exception;

import lombok.Getter;

@Getter
public class ProductUnavailableException extends RuntimeException {

  private final Long productId;

  public ProductUnavailableException(Long productId) {
    super("Product service is currently unavailable. Please try again later");
    this.productId = productId;
  }

  public ProductUnavailableException(Long productId, Throwable cause) {
    super("Product service is currently unavailable. Please try again later", cause);
    this.productId = productId;
  }

}
