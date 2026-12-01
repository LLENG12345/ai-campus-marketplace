package com.example.marketplace_backend.product;
import jakarta.persistence.*;
@Entity @Table(name="product_images",uniqueConstraints=@UniqueConstraint(columnNames="file_id"))
public class ProductImage {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false) public Long productId;
    @Column(nullable=false) public Long fileId;
    @Column(nullable=false) public int sortOrder;
    protected ProductImage(){}
    public ProductImage(Long productId,Long fileId,int order){this.productId=productId;this.fileId=fileId;sortOrder=order;}
}
