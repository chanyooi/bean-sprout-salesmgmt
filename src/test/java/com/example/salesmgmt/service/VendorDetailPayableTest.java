package com.example.salesmgmt.service;

import com.example.salesmgmt.entity.*;
import com.example.salesmgmt.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest
@Import(VendorDetailService.class)
class VendorDetailPayableTest {
    @Autowired VendorDetailService service;
    @Autowired VendorRepository vendors;
    @Autowired VendorHistoricalMonthlySpendRepository history;
    @Autowired SalesOrderRepository orders;
    @Autowired SalesItemRepository items;

    @Test void legacyAndNewPalgongAmountsAreNegativeWithoutLosingReturnCredit() {
        var vendor = vendors.save(new VendorEntity("팔공", "팔공", true));
        history.save(new VendorHistoricalMonthlySpendEntity(vendor, LocalDate.of(2026,1,1), new BigDecimal("906000")));
        service.saveHistoricalMonthlySpend(vendor.getId(), YearMonth.of(2026,2), new BigDecimal("1293000"));
        service.saveHistoricalMonthlySpend(vendor.getId(), YearMonth.of(2026,3), new BigDecimal("-347000"));
        assertThat(history.findByVendor_IdAndSpendMonth(vendor.getId(), LocalDate.of(2026,2,1)).orElseThrow().getAmount()).isEqualByComparingTo("-1293000");
        assertThat(history.findByVendor_IdAndSpendMonth(vendor.getId(), LocalDate.of(2026,3,1)).orElseThrow().getAmount()).isEqualByComparingTo("-347000");
        var order = orders.save(new SalesOrderEntity("palgong-detail", LocalDate.of(2026,7,1), vendor,null,null,null,"test",1));
        items.save(new SalesItemEntity(order,"손두부",BigDecimal.ONE,new BigDecimal("100000")));
        items.save(new SalesItemEntity(order,"두부판",BigDecimal.valueOf(2),new BigDecimal("1000")));
        var data = service.load(vendor.getId(), YearMonth.of(2026,7));
        assertThat(data.payable()).isTrue();
        assertThat(data.monthlySpend().get(0).amount()).isEqualByComparingTo("-906000");
        assertThat(data.monthlySpend().get(1).monthOverMonthGrowth()).isEqualByComparingTo("42.7");
        assertThat(data.selectedTotal()).isEqualByComparingTo("-98000");
        assertThat(data.yearTotal()).isEqualByComparingTo("-2644000");
        assertThat(data.orderItems()).anySatisfy(row -> {
            assertThat(row.itemName()).isEqualTo("두부판");
            assertThat(row.lineAmount()).isEqualByComparingTo("2000");
        });
        assertThat(service.load(vendor.getId(),YearMonth.of(2026,1)).selectedTotal()).isEqualByComparingTo("-906000");
    }

    @Test void normalVendorKeepsPositiveHistoricalAmount() {
        var vendor = vendors.save(new VendorEntity("일반마트", "일반마트", true));
        service.saveHistoricalMonthlySpend(vendor.getId(),YearMonth.of(2026,1),new BigDecimal("1000"));
        var data = service.load(vendor.getId(),YearMonth.of(2026,1));
        assertThat(data.payable()).isFalse();
        assertThat(data.yearTotal()).isEqualByComparingTo("1000");
        assertThatThrownBy(() -> service.saveHistoricalMonthlySpend(vendor.getId(),YearMonth.of(2026,2),new BigDecimal("-1000"))).isInstanceOf(IllegalArgumentException.class);
    }
}
