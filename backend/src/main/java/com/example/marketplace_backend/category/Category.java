package com.example.marketplace_backend.category;

import jakarta.persistence.*;

@Entity @Table(name="categories")
public class Category {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false,unique=true,length=40) public String name;
    @Column(nullable=false) public boolean enabled=true;
    @Column(nullable=false) public int sortOrder;
    protected Category() {}
    public Category(String name,int order) { this.name=name;this.sortOrder=order; }
}
