package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.*;
import com.example.salesmgmt.entity.*;
import com.example.salesmgmt.repository.SalesItemRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import static org.mockito.Mockito.*;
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

    @Test void ledgerQuantitiesAndMonthlyCostsReconcileWithoutDuplicateBoxes() {
        YearMonth month = YearMonth.of(2026, 11);
        LocalDate day = month.atDay(1);
        var a = new VendorEntity("A", "A", true);
        var b = new VendorEntity("B", "B", true);
        var orderA = new SalesOrderEntity("a", day, a, null, null, null, null, null);
        var orderB = new SalesOrderEntity("b", day.plusDays(1), b, null, null, null, null, null);
        var sales = List.of(
                new SalesItemEntity(orderA, "일반콩나물", new BigDecimal("10"), new BigDecimal("10000")),
                new SalesItemEntity(orderA, "3.5kg일반", new BigDecimal("10"), new BigDecimal("4000")),
                new SalesItemEntity(orderA, "두절kg", new BigDecimal("6"), new BigDecimal("2500")),
                new SalesItemEntity(orderB, "두절kg", new BigDecimal("5"), new BigDecimal("2500")),
                new SalesItemEntity(orderB, "소립", new BigDecimal("10"), new BigDecimal("10000")));
        var salesRepo = mock(SalesItemRepository.class);
        when(salesRepo.findForMonthlyReport(month.atDay(1), month.atEndOfMonth())).thenReturn(sales);
        var expenses = mock(MonthlyExpenseItemService.class);
        when(expenses.getEffectiveItems(month)).thenReturn(List.of(
                expense(ExpenseCategory.PACKAGING, "비닐", "20000"),
                expense(ExpenseCategory.PACKAGING, "박스", "99999"),
                expense(ExpenseCategory.OTHER, "콩값", "13000000"),
                expense(ExpenseCategory.PERSONNEL, "인건비", "60000"),
                expense(ExpenseCategory.FACILITY, "주유비", "10000"),
                expense(ExpenseCategory.WELFARE, "식비", "5000"),
                expense(ExpenseCategory.OTHER, "기타비용", "15000")));
        var rates = mock(MonthlyBeanPriceService.class);
        when(rates.get(month)).thenReturn(new MonthlyBeanPriceService.Prices(
                new BigDecimal("4200"), new BigDecimal("4200"), new BigDecimal("3800"), new BigDecimal("5000")));
        var raw = new BeanUsageCostResult(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0,
                List.of(raw(BeanType.LARGE,"5"), raw(BeanType.MEDIUM,"25"), raw(BeanType.SMALL,"25")));
        var result = new VendorProfitAnalysisService(salesRepo, expenses,
                new SpecialItemAccountingService(salesRepo), rates).analyze(month, raw);
        var rowA = result.rows().stream().filter(row -> row.vendorName().equals("A")).findFirst().orElseThrow();
        var rowB = result.rows().stream().filter(row -> row.vendorName().equals("B")).findFirst().orElseThrow();
        assertThat(rowA.soldKg()).isEqualByComparingTo("141");
        assertThat(rowA.boxUnits()).isEqualByComparingTo("10");
        assertThat(rowA.vinylUnits()).isEqualByComparingTo("22");
        assertThat(rowB.vinylUnits()).isEqualByComparingTo("11");
        assertThat(rowA.deliveryCount()).isEqualTo(1);
        assertThat(rowA.deliveryOverhead()).isEqualByComparingTo("5000");
        assertThat(rowA.productionOverhead()).isZero();
        assertThat(rowB.productionOverhead()).isZero();
        assertThat(rowA.estimatedProfit()).isCloseTo(rowA.sales().subtract(rowA.directCost()).subtract(rowA.deliveryOverhead()).subtract(rowA.packagingOverhead()), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
        assertThat(rowB.estimatedProfit()).isCloseTo(rowB.sales().subtract(rowB.directCost()).subtract(rowB.deliveryOverhead()).subtract(rowB.packagingOverhead()), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
        assertThat(result.beanCost()).isEqualByComparingTo("221000");
        assertThat(result.operatingExpense()).isEqualByComparingTo("114000");
        assertThat(result.unallocatedCompanyExpense()).isCloseTo(new BigDecimal("80000"), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
        assertThat(result.missingBeanTypes()).isZero();
        var missing = new BeanUsageCostResult(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, List.of());
        var estimated = new VendorProfitAnalysisService(salesRepo, expenses,
                new SpecialItemAccountingService(salesRepo), rates).analyze(month, missing);
        assertThat(estimated.beanCost()).isEqualByComparingTo("13000000");
        assertThat(estimated.fallbackBeanCost()).isEqualByComparingTo("13000000");
        assertThat(estimated.operatingExpense()).isEqualByComparingTo("114000");
        assertThat(estimated.rows().stream().map(MonthlyProfitReport.VendorProfitRow::deliveryOverhead).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("10000");
        assertThat(estimated.unallocatedCompanyExpense()).isCloseTo(new BigDecimal("80000"), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
    }

    @Test void companyProfitReconcilesWithContributionAndUnallocatedCosts() {
        var vendor = new MonthlyProfitReport.VendorProfitRow("A", new BigDecimal("1000"), BigDecimal.ONE,
                new BigDecimal("300"), new BigDecimal("700"), BigDecimal.ZERO, new BigDecimal("100"),
                BigDecimal.ZERO, new BigDecimal("100"), new BigDecimal("400"), new BigDecimal("600"),
                new BigDecimal("60"), 1, BigDecimal.ZERO, BigDecimal.ONE);
        var report = new MonthlyProfitReport(YearMonth.of(2026, 11), new BigDecimal("1010"), 0,
                new BigDecimal("300"), new BigDecimal("300"), new BigDecimal("600"), new BigDecimal("410"),
                new BigDecimal("40.59"), 0, List.of(), List.of(), new BigDecimal("200"), List.of(vendor), BigDecimal.ZERO);
        assertThat(report.vendorContributionTotal()).isEqualByComparingTo("600");
        assertThat(report.vendorSalesAdjustment()).isEqualByComparingTo("10");
        assertThat(report.vendorContributionTotal().subtract(report.unallocatedCompanyExpense()).add(report.vendorSalesAdjustment()))
                .isEqualByComparingTo(report.estimatedProfit());
    }

    @Test void adjustedMarginAllocatesAllCommonCostsToPositiveSalesOnly() {
        var a = new MonthlyProfitReport.VendorProfitRow("A", new BigDecimal("1000"), BigDecimal.ONE,
                new BigDecimal("400"), new BigDecimal("600"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("400"), new BigDecimal("600"),
                new BigDecimal("60"), 1, BigDecimal.ZERO, BigDecimal.ONE);
        var b = new MonthlyProfitReport.VendorProfitRow("B", new BigDecimal("200"), BigDecimal.ONE,
                new BigDecimal("100"), new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100"), new BigDecimal("100"),
                new BigDecimal("50"), 1, BigDecimal.ZERO, BigDecimal.ONE);
        var negative = new MonthlyProfitReport.VendorProfitRow("C", new BigDecimal("-20"), BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("-20"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("-20"),
                BigDecimal.ZERO, 0, BigDecimal.ZERO, BigDecimal.ZERO);
        var report = new MonthlyProfitReport(YearMonth.of(2026, 11), new BigDecimal("1180"), 0,
                new BigDecimal("500"), new BigDecimal("300.01"), new BigDecimal("800.01"), new BigDecimal("379.99"),
                new BigDecimal("32.20"), 0, List.of(), List.of(), new BigDecimal("300.01"), List.of(a,b,negative), BigDecimal.ZERO);
        assertThat(report.allocatedCommonCost(a).add(report.allocatedCommonCost(b))).isEqualByComparingTo("300.01");
        assertThat(report.allocatedCommonCost(negative)).isZero();
        assertThat(report.adjustedMarginPercent(a)).isEqualByComparingTo("35.00");
        assertThat(report.adjustedMarginPercent(b)).isEqualByComparingTo("25.00");
        assertThat(report.adjustedProfit(a).add(report.adjustedProfit(b)).add(report.adjustedProfit(negative))).isEqualByComparingTo(report.estimatedProfit());
    }

    @Test void productRankingUsesQuantityNotSalesAndExcludesSupplierAndTrays() {
        YearMonth month = YearMonth.of(2026, 11);
        var a = new VendorEntity("A", "A", true);
        var b = new VendorEntity("B", "B", true);
        var supplier = new VendorEntity("팔공", "팔공", true);
        var oa = new SalesOrderEntity("a", month.atDay(1), a, null, null, null, null, null);
        var ob = new SalesOrderEntity("b", month.atDay(1), b, null, null, null, null, null);
        var os = new SalesOrderEntity("s", month.atDay(1), supplier, null, null, null, null, null);
        var repo = mock(SalesItemRepository.class);
        when(repo.findForMonthlyReport(month.atDay(1), month.atEndOfMonth())).thenReturn(List.of(
                new SalesItemEntity(oa, "3.5kg일반", new BigDecimal("10"), new BigDecimal("2000")),
                new SalesItemEntity(ob, "3.5kg일반", new BigDecimal("5"), new BigDecimal("5000")),
                new SalesItemEntity(oa, "3.5kg일반", new BigDecimal("2"), null),
                new SalesItemEntity(os, "손두부", new BigDecimal("100"), new BigDecimal("1000")),
                new SalesItemEntity(oa, "손두부", new BigDecimal("4"), new BigDecimal("2000")),
                new SalesItemEntity(os, "두부판", new BigDecimal("3"), new BigDecimal("1000"))));
        var ranking = new MonthlySalesReportService(repo).productRankings(month);
        var boxes = ranking.stream().filter(p -> p.itemName().equals("3.5kg일반")).findFirst().orElseThrow();
        assertThat(boxes.totalQuantity()).isEqualByComparingTo("17");
        assertThat(boxes.rows().get(0).vendorName()).isEqualTo("A");
        assertThat(boxes.rows().get(0).averageUnitPrice()).isEqualByComparingTo("2000");
        assertThat(boxes.rows().get(0).unpricedQuantity()).isEqualByComparingTo("2");
        assertThat(ranking.stream().filter(p -> p.itemName().equals("손두부")).findFirst().orElseThrow().totalQuantity()).isEqualByComparingTo("4");
        assertThat(ranking).noneMatch(p -> p.itemName().equals("두부판"));
    }

    private MonthlyExpenseItemService.ExpenseItemView expense(ExpenseCategory category, String name, String amount) {
        return new MonthlyExpenseItemService.ExpenseItemView(null, category, category.getLabel(), name, new BigDecimal(amount));
    }

    private BeanUsageCostResult.Row raw(BeanType type, String kg) {
        BigDecimal weight = new BigDecimal(kg);
        return new BeanUsageCostResult.Row(type, BeanOrigin.CHINA, weight.divide(new BigDecimal("25")), weight,
                BigDecimal.ZERO, BigDecimal.ZERO, 0);
    }
}
