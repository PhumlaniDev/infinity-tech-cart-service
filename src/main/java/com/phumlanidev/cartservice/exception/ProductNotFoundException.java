package com.phumlanidev.cartservice.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;


@Getter
@ResponseStatus(value = HttpStatus.NOT_FOUND)
public class ProductNotFoundException extends RuntimeException {

  private final Long productId;

  public ProductNotFoundException(Long productId) {
    super("Product not found: " + productId);
    this.productId = productId;
  }

}
