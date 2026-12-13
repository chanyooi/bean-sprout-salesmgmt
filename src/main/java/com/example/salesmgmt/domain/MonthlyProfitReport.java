package com.example.salesmgmt.domain;

import java.math.BigDecimal;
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
