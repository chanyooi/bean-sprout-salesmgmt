package com.example.salesmgmt.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;

public record MonthlyProfitReport(
        YearMonth month,
        BigDecimal confirmedSales,
        long missingSalesPriceCount,
        BigDecimal beanUsageCost,
        BigDecimal otherExpenseTotal,
        BigDecimal totalCost,
        BigDecimal estimatedProfit,
        BigDecimal estimatedProfitMarginPercent,
        long missingBeanCostUsageCount,
        List<ExpenseRow> expenseRows,
        List<BeanUsageCostResult.Row> beanCostRows,
        BigDecimal unallocatedCompanyExpense,
        List<VendorProfitRow> vendorRows,
        BigDecimal fallbackBeanCost
) {
    public BigDecimal vendorContributionTotal() {
        return vendorRows.stream().map(VendorProfitRow::estimatedProfit).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    public BigDecimal vendorSalesAdjustment() {
        return confirmedSales.subtract(vendorRows.stream().map(VendorProfitRow::sales).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
    // 음수·0 매출에는 공통비를 배부하지 않는다. 양수 매출 합계를 기준으로 전체 미배부 비용을 배분한다.
    public BigDecimal positiveVendorSales() {
        return vendorRows.stream().map(VendorProfitRow::sales).filter(s -> s.signum() > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    public boolean isCommonAllocationAvailable() {
        return !isBeanCostIncomplete() && positiveVendorSales().signum() > 0;
    }
    public BigDecimal commonCostRatePercent() {
        BigDecimal base = positiveVendorSales();
        return base.signum() <= 0 ? BigDecimal.ZERO : unallocatedCompanyExpense.multiply(new BigDecimal("100"))
                .divide(base, 8, RoundingMode.HALF_UP);
    }
    public BigDecimal allocatedCommonCost(VendorProfitRow row) {
        BigDecimal base = positiveVendorSales();
        if (row.sales().signum() <= 0 || base.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal previous = BigDecimal.ZERO;
        for (VendorProfitRow candidate : vendorRows) {
            if (candidate.equals(row)) {
                // 누적 배부액 차이로 반올림 잔액까지 정산한다.
                return unallocatedCompanyExpense.multiply(previous.add(row.sales())).divide(base, 2, RoundingMode.HALF_UP)
                        .subtract(unallocatedCompanyExpense.multiply(previous).divide(base, 2, RoundingMode.HALF_UP));
            }
            previous = previous.add(candidate.sales().max(BigDecimal.ZERO));
        }
        return BigDecimal.ZERO;
    }
    public BigDecimal adjustedProfit(VendorProfitRow row) {
        return row.estimatedProfit().subtract(allocatedCommonCost(row));
    }
    public BigDecimal adjustedMarginPercent(VendorProfitRow row) {
        return row.sales().signum() <= 0 ? BigDecimal.ZERO : adjustedProfit(row).multiply(new BigDecimal("100"))
                .divide(row.sales(), 2, RoundingMode.HALF_UP);
    }
    public boolean isBeanCostIncomplete() { return missingBeanCostUsageCount > 0 && fallbackBeanCost.signum() <= 0; }
    public boolean isHasPackagingOverhead() { return vendorRows.stream().anyMatch(row -> row.packagingOverhead().signum() != 0); }
    public BigDecimal totalBoxUnits() { return vendorRows.stream().map(VendorProfitRow::boxUnits).reduce(BigDecimal.ZERO, BigDecimal::add); }
    public BigDecimal totalVinylUnits() { return vendorRows.stream().map(VendorProfitRow::vinylUnits).reduce(BigDecimal.ZERO, BigDecimal::add); }
    public BigDecimal totalBoxCost() { return totalBoxUnits().multiply(new BigDecimal("400")); }

    public record ExpenseRow(
            ExpenseType expenseType,
            BigDecimal amount
    ) {
        public String label() {
            return expenseType.getLabel();
        }
    }

    public record VendorProfitRow(
            String vendorName,
            BigDecimal sales,
            BigDecimal soldKg,
            BigDecimal directCost,
            BigDecimal directProfit,
            BigDecimal productionOverhead,
            BigDecimal deliveryOverhead,
            BigDecimal packagingOverhead,
            BigDecimal allocatedOverhead,
            BigDecimal totalCost,
            BigDecimal estimatedProfit,
            BigDecimal estimatedProfitMarginPercent,
            int deliveryCount,
            BigDecimal boxUnits,
            BigDecimal vinylUnits
    ) {
    }
}
