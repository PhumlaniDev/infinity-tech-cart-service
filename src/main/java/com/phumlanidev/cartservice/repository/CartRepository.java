package com.phumlanidev.cartservice.repository;


import com.phumlanidev.cartservice.model.Cart;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Comment: this is the placeholder for documentation.
 */
@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {

  Optional<Cart> findByUserId(String userId);

  boolean existsByUserId(String userId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT c FROM Cart c WHERE c.userId = :userId")
  Optional<Cart> findByUserIdForUpdate(String userId);

}
