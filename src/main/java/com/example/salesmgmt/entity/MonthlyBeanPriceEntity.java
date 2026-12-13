package com.example.salesmgmt.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "monthly_bean_profit_prices")
public class MonthlyBeanPriceEntity {
    @Id
    @Column(name = "month_start")
    private LocalDate monthStart;
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal largePrice;
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal mediumPrice;
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal smallPrice;
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal mungPrice;

    protected MonthlyBeanPriceEntity() {}
    public MonthlyBeanPriceEntity(LocalDate monthStart, BigDecimal large, BigDecimal medium, BigDecimal small, BigDecimal mung) {
        this.monthStart = monthStart;
        this.largePrice = large;
        this.mediumPrice = medium;
        this.smallPrice = small;
        this.mungPrice = mung;
    }
    public BigDecimal getLargePrice() { return largePrice; }
    public BigDecimal getMediumPrice() { return mediumPrice; }
    public BigDecimal getSmallPrice() { return smallPrice; }
    public BigDecimal getMungPrice() { return mungPrice; }
}
