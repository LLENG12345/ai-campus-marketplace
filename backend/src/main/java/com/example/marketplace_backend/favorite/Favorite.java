package com.example.marketplace_backend.favorite;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name="favorites",uniqueConstraints=@UniqueConstraint(name="uk_favorites_user_product",columnNames={"user_id","product_id"}))
public class Favorite {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(nullable=false,updatable=false) Long userId;
    @Column(nullable=false,updatable=false) Long productId;
    @Column(nullable=false,updatable=false) Instant createdAt;
    protected Favorite(){}
    Favorite(Long userId,Long productId){this.userId=userId;this.productId=productId;}
    @PrePersist void create(){createdAt=Instant.now();}
}
