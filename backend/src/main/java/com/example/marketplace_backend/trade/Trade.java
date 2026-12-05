package com.example.marketplace_backend.trade;

import java.math.BigDecimal;
import java.time.Instant;
import jakarta.persistence.*;
import com.example.marketplace_backend.product.Product;

@Entity
@Table(name="trades",uniqueConstraints={
    @UniqueConstraint(name="uk_trade_active_buyer",columnNames={"product_id","active_buyer_id"}),
    @UniqueConstraint(name="uk_trade_accepted_product",columnNames="accepted_product_id"),
    @UniqueConstraint(name="uk_trade_product_identity",columnNames={"product_id","id"})
})
public class Trade {
    public enum Status { PENDING, ACCEPTED, REJECTED, CANCELLED, COMPLETED }
    public enum Reason { APPLIED, ACCEPTED_BY_SELLER, REJECTED_BY_SELLER, CANCELLED_BY_BUYER,
        CANCELLED_BY_SELLER, OTHER_APPLICATION_ACCEPTED, COMPLETED_BY_BUYER, PRODUCT_BLOCKED }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(nullable=false,updatable=false) Long productId;
    @Column(nullable=false,updatable=false) Long buyerId;
    @Column(nullable=false,updatable=false) Long sellerId;
    @Column(nullable=false,updatable=false,length=100) String productTitle;
    @Column(nullable=false,updatable=false,precision=10,scale=2) BigDecimal agreedPrice;
    @Column(nullable=false,updatable=false,length=40) String categoryName;
    @Enumerated(EnumType.STRING) @Column(nullable=false,updatable=false,length=24) Product.Condition itemCondition;
    @Column(nullable=false,updatable=false,length=100) String location;
    @Column(nullable=false,updatable=false) long productVersion;
    @Column(nullable=false,updatable=false,length=500) String buyerNote;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=24) Status status=Status.PENDING;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=40) Reason reasonCode=Reason.APPLIED;
    @Column(nullable=false,length=255) String reason;
    @Column(nullable=false,updatable=false) Instant createdAt;
    @Column(nullable=false) Instant updatedAt;
    Instant acceptedAt;
    Instant completedAt;
    Instant endedAt;
    // Portable generated SQL, also exercised on H2. Only the database writes these guards.
    @Column(insertable=false,updatable=false,columnDefinition="bigint generated always as (case when status in ('PENDING','ACCEPTED') then buyer_id else null end)")
    Long activeBuyerId;
    @Column(insertable=false,updatable=false,columnDefinition="bigint generated always as (case when status='ACCEPTED' then product_id else null end)")
    Long acceptedProductId;
    protected Trade(){}
    Trade(Product p,Long buyer,String category,String note){
        productId=p.id;buyerId=buyer;sellerId=p.sellerId;productTitle=p.title;agreedPrice=p.price;
        categoryName=category;itemCondition=p.condition;location=p.location;productVersion=p.version;
        buyerNote=note;createdAt=updatedAt=Instant.now();reason="买家发起购买申请";
    }
}
