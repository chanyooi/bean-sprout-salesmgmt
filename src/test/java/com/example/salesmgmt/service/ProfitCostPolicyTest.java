package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.BeanType;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.assertThat;

class ProfitCostPolicyTest {
    @Test void trimmedVinylRoundsUpPerDelivery() {
        assertThat(VendorProfitAnalysisService.trimmedVinylUnits(new BigDecimal("5"))).isEqualByComparingTo("1");
        assertThat(VendorProfitAnalysisService.trimmedVinylUnits(new BigDecimal("6"))).isEqualByComparingTo("2");
        assertThat(VendorProfitAnalysisService.trimmedVinylUnits(BigDecimal.ZERO)).isEqualByComparingTo("0");
    }
    @Test void automaticCostsAreNotAddedAgain() {
        assertThat(VendorProfitAnalysisService.isAutomaticExpense("박스 비")).isTrue();
        assertThat(VendorProfitAnalysisService.isAutomaticExpense("콩값")).isTrue();
        assertThat(VendorProfitAnalysisService.isAutomaticExpense("손두부 매입원가")).isTrue();
        assertThat(VendorProfitAnalysisService.isAutomaticExpense("비닐")).isFalse();
        assertThat(VendorProfitAnalysisService.isAutomaticExpense("배송 주유비")).isFalse();
    }
    @Test void differentBeanTypesUseDifferentRates() {
        var p = new MonthlyBeanPriceService.Prices(new BigDecimal("4200"), new BigDecimal("4200"), new BigDecimal("3800"), new BigDecimal("5000"));
        assertThat(p.price(BeanType.LARGE).multiply(new BigDecimal("25"))).isEqualByComparingTo("105000");
        assertThat(p.price(BeanType.MEDIUM).multiply(new BigDecimal("25"))).isEqualByComparingTo("105000");
        assertThat(p.price(BeanType.SMALL).multiply(new BigDecimal("25"))).isEqualByComparingTo("95000");
        assertThat(p.price(BeanType.MUNG).multiply(new BigDecimal("25"))).isEqualByComparingTo("125000");
    }
}
