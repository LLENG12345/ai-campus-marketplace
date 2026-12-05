package com.example.marketplace_backend.product;
import java.math.BigDecimal;
import java.time.Instant;
import jakarta.persistence.*;
@Entity @Table(name="products")
public class Product {
    public enum Status {DRAFT,ON_SALE,RESERVED,SOLD,OFF_SHELF,BLOCKED}
    public enum Condition {NEW,LIKE_NEW,GOOD,USED}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false) public Long sellerId;
    @Column(nullable=false) public Long categoryId;
    @Column(nullable=false,length=100) public String title;
    @Column(nullable=false,length=5000) public String description;
    @Column(nullable=false,precision=10,scale=2) public BigDecimal price;
    @Column(precision=10,scale=2) public BigDecimal originalPrice;
    @Enumerated(EnumType.STRING) @Column(name="item_condition",nullable=false,length=24) public Condition condition;
    @Column(nullable=false,length=100) public String location;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=24) public Status status=Status.DRAFT;
    @Column(nullable=false) public boolean deleted;
    // Internal reservation owner. Never bound from a product request or exposed as a write API.
    public Long reservedTradeId;
    @Version public long version;
    @Column(nullable=false,updatable=false) public Instant createdAt;
    @Column(nullable=false) public Instant updatedAt;
    @PrePersist void create(){createdAt=updatedAt=Instant.now();}
    @PreUpdate void update(){updatedAt=Instant.now();}
}
