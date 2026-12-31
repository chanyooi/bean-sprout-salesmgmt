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

    @Test void dailyAverageExcludesSelfAndNonMartsAndPadsMissingDates() {
        Long id = null;
        int i = 0;
        for (String name : java.util.List.of("본점마트","다른마트","작은마트","식당")) {
            var v = vendors.save(new VendorEntity(name,name,true));
            if (id == null) id = v.getId();
            var order = orders.save(new SalesOrderEntity("trend"+i, LocalDate.of(2026,7,2),v,null,null,null,"test",++i));
            items.save(new SalesItemEntity(order,"일반콩나물",BigDecimal.valueOf(i), BigDecimal.TEN));
        }
        var data = service.dailyTrend(id,YearMonth.of(2026,7));
        assertThat(data.peers()).isEqualTo(2);
        assertThat(data.options()).containsValue("식당").doesNotContainKey(id);
        Long restaurant = data.options().entrySet().stream().filter(e -> e.getValue().equals("식당"))
                .findFirst().orElseThrow().getKey();
        var custom = service.dailyTrend(id, YearMonth.of(2026,7), java.util.List.of(restaurant));
        assertThat(custom.others().get("매출액")[1]).isEqualByComparingTo("40");
        assertThat(service.dailyTrend(restaurant, YearMonth.of(2026,7), java.util.List.of(id)).peers()).isOne();
        assertThat(data.dates()).doesNotContain(5,12,19,26);
        assertThat(data.dates().get(4)).isEqualTo(6);
        var chosen = data.options().entrySet().stream().filter(e -> e.getValue().equals("다른마트"))
                .findFirst().orElseThrow().getKey();
        var one = service.dailyTrend(id,YearMonth.of(2026,7),java.util.List.of(id,chosen,chosen,-1L));
        assertThat(one.peers()).isEqualTo(1);
        assertThat(one.others().get("매출액")[1]).isEqualByComparingTo("20");
        assertThat(service.dailyTrend(id,YearMonth.of(2026,7),java.util.List.of()).peers()).isZero();
        assertThat(data.own().get("매출액")[0]).isEqualByComparingTo("0");
        assertThat(data.own().get("일반콩나물")[1]).isEqualByComparingTo("1");
        assertThat(data.others().get("매출액")[1]).isEqualByComparingTo("50");
    }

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
