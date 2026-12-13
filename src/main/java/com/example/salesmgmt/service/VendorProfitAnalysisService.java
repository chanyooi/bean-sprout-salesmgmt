package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.BeanType;
import com.example.salesmgmt.domain.BeanUsageCostResult;
import com.example.salesmgmt.domain.ExpenseCategory;
import com.example.salesmgmt.domain.MonthlyProfitReport;
import com.example.salesmgmt.entity.SalesItemEntity;
import com.example.salesmgmt.repository.SalesItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class VendorProfitAnalysisService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal BOX_COST_PER_UNIT = new BigDecimal("400");
    private final MonthlyBeanPriceService monthlyBeanPriceService;

    private final SalesItemRepository salesItemRepository;
    private final MonthlyExpenseItemService monthlyExpenseItemService;
    private final SpecialItemAccountingService specialItemAccountingService;

    public VendorProfitAnalysisService(
            SalesItemRepository salesItemRepository,
            MonthlyExpenseItemService monthlyExpenseItemService,
            SpecialItemAccountingService specialItemAccountingService,
            MonthlyBeanPriceService monthlyBeanPriceService
    ) {
        this.salesItemRepository = salesItemRepository;
        this.monthlyExpenseItemService = monthlyExpenseItemService;
        this.specialItemAccountingService = specialItemAccountingService;
        this.monthlyBeanPriceService = monthlyBeanPriceService;
    }

    @Transactional(readOnly = true)
    public AnalysisResult analyze(
            YearMonth month,
            BeanUsageCostResult beanCost
    ) {
        LocalDate start = month.atDay(1);
        LocalDate end = month.atEndOfMonth();
        List<SalesItemEntity> items = salesItemRepository.findForMonthlyReport(start, end);

        Map<String, VendorAccumulator> vendors = new LinkedHashMap<>();
        Map<BeanType, BigDecimal> totalFinishedKgByBean = emptyBeanMap();
        BigDecimal totalVinylUnits = ZERO;
        BigDecimal totalTofuResaleQty = ZERO;
        BigDecimal totalBoxUnits = ZERO;

        for (SalesItemEntity item : items) {
            String itemName = normalize(item.getItemName());
            String vendorName = item.getSalesOrder().getVendor().getInputName();
            String statementName = normalize(item.getSalesOrder().getVendor().getStatementName());
            BigDecimal quantity = nz(item.getQuantity());
            BigDecimal lineAmount = nz(item.getLineAmount());
            LocalDate deliveryDate = item.getSalesOrder().getDeliveryDate();

            VendorAccumulator vendor = vendors.computeIfAbsent(
                    vendorName,
                    VendorAccumulator::new
            );

            if ("손두부".equals(itemName)) {
                if (statementName.contains("팔공")) {
                    // 팔공 손두부 행은 매입원가이므로 거래처 매출/배송 횟수에서 제외한다.
                    continue;
                }
                vendor.sales = vendor.sales.add(lineAmount);
                vendor.tofuResaleQty = vendor.tofuResaleQty.add(quantity.abs());
                totalTofuResaleQty = totalTofuResaleQty.add(quantity.abs());
                if (quantity.signum() > 0) addDeliveryDate(vendor, deliveryDate);
                continue;
            }

            if ("두부판".equals(itemName)) {
                // 두부판은 팔공 반납 수익으로 별도 계산하며 거래처 배송비 배부에는 넣지 않는다.
                continue;
            }

            // 회수통 등 비생산 항목도 기존 회계 기준대로 매출에는 포함한다.
            vendor.sales = vendor.sales.add(lineAmount);

            ProductSpec spec = productSpec(itemName);
            if (spec == null) {
                continue;
            }

            BigDecimal finishedKg = quantity.multiply(spec.kgPerUnit());
            vendor.finishedKgByBean.merge(spec.beanType(), finishedKg, BigDecimal::add);
            vendor.finishedKg = vendor.finishedKg.add(finishedKg);
            totalFinishedKgByBean.merge(spec.beanType(), finishedKg, BigDecimal::add);

            if (quantity.signum() > 0) {
                addDeliveryDate(vendor, deliveryDate);
                if (spec.box()) {
                    vendor.boxUnits = vendor.boxUnits.add(quantity);
                    totalBoxUnits = totalBoxUnits.add(quantity);
                }
                if (spec.beanType() == BeanType.LARGE) {
                    vendor.trimmedKgByDate.merge(deliveryDate, finishedKg, BigDecimal::add);
                } else if (spec.vinyl()) {
                    vendor.vinylUnits = vendor.vinylUnits.add(quantity);
                }
            }
        }

        for (VendorAccumulator vendor : vendors.values()) {
            for (BigDecimal kg : vendor.trimmedKgByDate.values()) {
                vendor.vinylUnits = vendor.vinylUnits.add(trimmedVinylUnits(kg));
            }
            totalVinylUnits = totalVinylUnits.add(vendor.vinylUnits);
        }

        SpecialItemAccountingService.SpecialItemAccountingReport special =
                specialItemAccountingService.report(month);

        // 두부판 반납수익과 손두부 매입원가는 손두부를 실제 판매한 거래처에 수량 비례 배부한다.
        if (totalTofuResaleQty.signum() > 0) {
            for (VendorAccumulator vendor : vendors.values()) {
                if (vendor.tofuResaleQty.signum() <= 0) {
                    continue;
                }
                BigDecimal tofuShare = vendor.tofuResaleQty.divide(
                        totalTofuResaleQty,
                        10,
                        RoundingMode.HALF_UP
                );
                vendor.sales = vendor.sales.add(
                        nz(special.tofuTrayReturnRevenue()).multiply(tofuShare)
                );
                vendor.tofuPurchaseCost = nz(special.tofuPurchaseCost()).multiply(tofuShare);
            }
        }

        List<MonthlyExpenseItemService.ExpenseItemView> expenseItems = monthlyExpenseItemService.getEffectiveItems(month);
        var prices = monthlyBeanPriceService.get(month);
        List<BeanUsageCostResult.Row> pricedBeanRows = repriceBeanRows(beanCost, prices);
        Map<BeanType, BigDecimal> usedRawKgByBean = emptyBeanMap();
        for (var row : pricedBeanRows) usedRawKgByBean.merge(row.beanType(), row.usedKg(), BigDecimal::add);
        BigDecimal totalBeanCost = pricedBeanRows.stream().map(BeanUsageCostResult.Row::estimatedCost).reduce(ZERO, BigDecimal::add);
        BigDecimal enteredBeanBudget = expenseItems.stream().filter(item -> isBeanBudget(item.itemName()))
                .map(item -> nz(item.amount())).reduce(ZERO, BigDecimal::add);
        BigDecimal missingWeight = ZERO;
        for (BeanType type : BeanType.values()) {
            if (usedRawKgByBean.getOrDefault(type, ZERO).signum() <= 0) {
                missingWeight = missingWeight.add(totalFinishedKgByBean.getOrDefault(type, ZERO).max(ZERO).multiply(prices.price(type)));
            }
        }
        // 등록된 사용 원가는 유지하고, 수량 누락 종류에만 월 콩값의 남은 금액을 배분한다.
        BigDecimal fallbackBeanCost = missingWeight.signum() > 0 ? enteredBeanBudget.subtract(totalBeanCost).max(ZERO) : ZERO;
        long missingBeanTypes = 0;
        Map<BeanType, BigDecimal> beanCostPerFinishedKg = emptyBeanMap();
        for (BeanType beanType : BeanType.values()) {
            BigDecimal finishedKg = totalFinishedKgByBean.getOrDefault(beanType, ZERO);
            BigDecimal rawKg = usedRawKgByBean.getOrDefault(beanType, ZERO);
            BigDecimal rawCost = rawKg.multiply(prices.price(beanType));
            if (finishedKg.signum() > 0 && rawKg.signum() <= 0) {
                missingBeanTypes++;
                if (fallbackBeanCost.signum() > 0) {
                    rawCost = fallbackBeanCost.multiply(finishedKg.multiply(prices.price(beanType)))
                            .divide(missingWeight, 12, RoundingMode.HALF_UP);
                }
            }
            BigDecimal costPerFinishedKg = finishedKg.signum() <= 0
                    ? ZERO
                    : rawCost.divide(finishedKg, 8, RoundingMode.HALF_UP);
            beanCostPerFinishedKg.put(beanType, costPerFinishedKg);
        }

        totalBeanCost = totalBeanCost.add(fallbackBeanCost);

        CostPools pools = classifyCostPools(expenseItems);
        BigDecimal vinylCostPerUnit = totalVinylUnits.signum() == 0
                ? ZERO
                : pools.vinylExpense().divide(totalVinylUnits, 8, RoundingMode.HALF_UP);
        BigDecimal packagingOverheadPerUnit = totalVinylUnits.signum() == 0
                ? ZERO
                : pools.packagingOverhead().divide(totalVinylUnits, 8, RoundingMode.HALF_UP);

        int totalDeliveryCount = vendors.values().stream()
                .mapToInt(vendor -> vendor.deliveryDates.size())
                .sum();

        BigDecimal totalBoxCost = totalBoxUnits.multiply(BOX_COST_PER_UNIT);
        BigDecimal operatingExpense = pools.vinylExpense().add(pools.productionOverhead())
                .add(pools.deliveryOverhead()).add(pools.packagingOverhead())
                .add(pools.unallocatedCompanyExpense()).add(totalBoxCost);
        List<VendorAccumulator> activeVendors = vendors.values().stream()
                .filter(vendor -> vendor.sales.signum() != 0 || vendor.finishedKg.signum() != 0
                        || vendor.tofuPurchaseCost.signum() != 0 || !vendor.deliveryDates.isEmpty()
                        || vendor.boxUnits.signum() != 0 || vendor.vinylUnits.signum() != 0)
                .sorted(Comparator.comparing(vendor -> vendor.vendorName))
                .toList();
        BigDecimal commonExpense = pools.productionOverhead().add(pools.unallocatedCompanyExpense());
        List<MonthlyProfitReport.VendorProfitRow> rows = new ArrayList<>();
        for (int index = 0; index < activeVendors.size(); index++) {
            VendorAccumulator vendor = activeVendors.get(index);

            BigDecimal beanDirectCost = ZERO;
            for (BeanType beanType : BeanType.values()) {
                beanDirectCost = beanDirectCost.add(
                        vendor.finishedKgByBean.getOrDefault(beanType, ZERO)
                                .multiply(beanCostPerFinishedKg.getOrDefault(beanType, ZERO))
                );
            }

            BigDecimal boxCost = vendor.boxUnits.multiply(BOX_COST_PER_UNIT);
            BigDecimal vinylCost = vendor.vinylUnits.multiply(vinylCostPerUnit);
            BigDecimal directCost = beanDirectCost
                    .add(boxCost)
                    .add(vinylCost)
                    .add(vendor.tofuPurchaseCost);
            BigDecimal directProfit = vendor.sales.subtract(directCost);

            // 공통비는 매출·중량과 무관하게 해당 월 거래가 있는 거래처에 균등 배부한다.
            BigDecimal productionOverhead = equalShare(commonExpense, activeVendors.size(), index);

            // 차량·배송비는 거래처에 실제 납품한 날짜 수(배송 stop) 비중으로 배부한다.
            BigDecimal deliveryOverhead = totalDeliveryCount == 0
                    ? ZERO
                    : pools.deliveryOverhead().multiply(
                            BigDecimal.valueOf(vendor.deliveryDates.size())
                                    .divide(BigDecimal.valueOf(totalDeliveryCount), 10, RoundingMode.HALF_UP)
                    );

            // 박스·비닐 외 포장 소모품은 실제 포장 개수 비중으로 배부한다.
            BigDecimal packagingOverhead = vendor.vinylUnits.multiply(packagingOverheadPerUnit);

            BigDecimal allocatedOverhead = productionOverhead
                    .add(deliveryOverhead)
                    .add(packagingOverhead);
            BigDecimal totalCost = directCost.add(allocatedOverhead);
            BigDecimal profit = vendor.sales.subtract(totalCost);
            BigDecimal margin = vendor.sales.signum() <= 0
                    ? ZERO
                    : profit.multiply(HUNDRED)
                            .divide(vendor.sales, 2, RoundingMode.HALF_UP);

            rows.add(new MonthlyProfitReport.VendorProfitRow(
                    vendor.vendorName,
                    money(vendor.sales),
                    money(vendor.finishedKg),
                    money(directCost),
                    money(directProfit),
                    money(productionOverhead),
                    money(deliveryOverhead),
                    money(packagingOverhead),
                    money(allocatedOverhead),
                    money(totalCost),
                    money(profit),
                    margin,
                    vendor.deliveryDates.size(),
                    vendor.boxUnits, vendor.vinylUnits
            ));
        }

        List<MonthlyProfitReport.VendorProfitRow> sortedRows = rows.stream()
                .sorted(Comparator
                        .comparing(MonthlyProfitReport.VendorProfitRow::sales)
                        .reversed()
                        .thenComparing(MonthlyProfitReport.VendorProfitRow::vendorName))
                .toList();

        BigDecimal companyCost = totalBeanCost.add(operatingExpense).add(nz(special.tofuPurchaseCost()));
        BigDecimal allocatedCost = sortedRows.stream().map(MonthlyProfitReport.VendorProfitRow::totalCost).reduce(ZERO, BigDecimal::add);
        return new AnalysisResult(sortedRows, money(companyCost.subtract(allocatedCost)),
                money(totalBeanCost), money(operatingExpense), pricedBeanRows, missingBeanTypes, money(fallbackBeanCost));
    }

    /**
     * 기존 호출부 호환용. 새 손익 화면에서는 analyze()의 회사 공통비 정보까지 사용한다.
     */
    @Transactional(readOnly = true)
    public List<MonthlyProfitReport.VendorProfitRow> createRows(
            YearMonth month,
            BeanUsageCostResult beanCost
    ) {
        return analyze(month, beanCost).rows();
    }

    private CostPools classifyCostPools(
            List<MonthlyExpenseItemService.ExpenseItemView> items
    ) {
        BigDecimal vinyl = ZERO;
        BigDecimal boxEntered = ZERO;
        BigDecimal production = ZERO;
        BigDecimal delivery = ZERO;
        BigDecimal packaging = ZERO;
        BigDecimal companyCommon = ZERO;

        for (MonthlyExpenseItemService.ExpenseItemView item : items) {
            BigDecimal amount = nz(item.amount());
            ExpenseCategory category = item.category();
            String name = normalize(item.itemName());

            if (isAutomaticExpense(name)) continue;
            if (isFuelExpense(name)) {
                delivery = delivery.add(amount);
                continue;
            }
            if (category == ExpenseCategory.PACKAGING) {
                if (Set.of("비닐", "비닐비", "비닐비용", "비닐구매비").contains(name)) {
                    vinyl = vinyl.add(amount);
                } else {
                    packaging = packaging.add(amount);
                }
                continue;
            }

            if (category == ExpenseCategory.PERSONNEL || category == ExpenseCategory.FACILITY) {
                production = production.add(amount);
            } else if (category == ExpenseCategory.DELIVERY) {
                delivery = delivery.add(amount);
            } else if (category == ExpenseCategory.WELFARE || category == ExpenseCategory.OTHER) {
                // 식비·기타 비용도 월 거래처 수로 균등 배부하는 회사 공통비에 포함한다.
                companyCommon = companyCommon.add(amount);
            }
        }

        return new CostPools(
                vinyl,
                boxEntered,
                production,
                delivery,
                packaging,
                companyCommon
        );
    }

    // 누적 배부액의 차이를 사용해 1전 단위 반올림 잔액도 빠짐없이 배부한다.
    static BigDecimal equalShare(BigDecimal total, int count, int index) {
        if (count <= 0) return ZERO;
        BigDecimal divisor = BigDecimal.valueOf(count);
        BigDecimal current = total.multiply(BigDecimal.valueOf(index + 1L)).divide(divisor, 2, RoundingMode.HALF_UP);
        BigDecimal previous = total.multiply(BigDecimal.valueOf(index)).divide(divisor, 2, RoundingMode.HALF_UP);
        return current.subtract(previous);
    }

    public static boolean isBeanBudget(String name) {
        return Set.of("콩값", "콩원가", "콩사용원가", "콩매입비").contains(normalize(name));
    }

    public static boolean isFuelExpense(String name) {
        return Set.of("주유비", "유류비", "배송주유비", "배송유류비", "차량주유비", "차량유류비", "배송비").contains(normalize(name));
    }

    public static boolean isAutomaticExpense(String name) {
        return Set.of("박스", "박스비", "박스비용", "박스구매비", "콩값", "콩원가", "콩사용원가", "콩매입비", "손두부매입원가", "손두부매입비").contains(normalize(name));
    }

    static BigDecimal trimmedVinylUnits(BigDecimal kg) {
        return kg.max(ZERO).divide(new BigDecimal("5"), 0, RoundingMode.CEILING);
    }

    static List<BeanUsageCostResult.Row> repriceBeanRows(BeanUsageCostResult source, MonthlyBeanPriceService.Prices prices) {
        if (source == null || source.rows() == null) return List.of();
        return source.rows().stream().map(row -> {
            BigDecimal price = prices.price(row.beanType());
            return new BeanUsageCostResult.Row(row.beanType(), row.origin(), row.usedBags(), row.usedKg(),
                    row.usedKg().multiply(price), price.multiply(new BigDecimal("25")), 0);
        }).toList();
    }

    private ProductSpec productSpec(String normalizedItemName) {
        if (normalizedItemName.contains("두절")) {
            return new ProductSpec(BeanType.LARGE, BigDecimal.ONE, false, false);
        }
        if (normalizedItemName.contains("숙주")) {
            return new ProductSpec(BeanType.MUNG, new BigDecimal("3.5"), true, true);
        }
        if (normalizedItemName.contains("소립")) {
            return new ProductSpec(BeanType.SMALL, new BigDecimal("10"), false, true);
        }
        if (normalizedItemName.contains("곱슬")) {
            boolean smallBox = normalizedItemName.contains("3.5");
            return new ProductSpec(
                    BeanType.SMALL,
                    smallBox ? new BigDecimal("3.5") : new BigDecimal("10"),
                    smallBox,
                    true
            );
        }
        if (normalizedItemName.contains("일반")) {
            boolean smallBox = normalizedItemName.contains("3.5");
            return new ProductSpec(
                    BeanType.MEDIUM,
                    smallBox ? new BigDecimal("3.5") : new BigDecimal("10"),
                    smallBox,
                    true
            );
        }
        return null;
    }

    private void addDeliveryDate(VendorAccumulator vendor, LocalDate deliveryDate) {
        if (deliveryDate != null) {
            vendor.deliveryDates.add(deliveryDate);
        }
    }

    private Map<BeanType, BigDecimal> emptyBeanMap() {
        Map<BeanType, BigDecimal> result = new EnumMap<>(BeanType.class);
        for (BeanType type : BeanType.values()) {
            result.put(type, ZERO);
        }
        return result;
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() == 0) {
            return ZERO;
        }
        return value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").trim();
    }

    public record AnalysisResult(
            List<MonthlyProfitReport.VendorProfitRow> rows,
            BigDecimal unallocatedCompanyExpense,
            BigDecimal beanCost,
            BigDecimal operatingExpense,
            List<BeanUsageCostResult.Row> beanRows,
            long missingBeanTypes,
            BigDecimal fallbackBeanCost
    ) {
    }

    private record CostPools(
            BigDecimal vinylExpense,
            BigDecimal boxExpenseEntered,
            BigDecimal productionOverhead,
            BigDecimal deliveryOverhead,
            BigDecimal packagingOverhead,
            BigDecimal unallocatedCompanyExpense
    ) {
    }

    private record ProductSpec(
            BeanType beanType,
            BigDecimal kgPerUnit,
            boolean box,
            boolean vinyl
    ) {
    }

    private static final class VendorAccumulator {
        private final String vendorName;
        private BigDecimal sales = ZERO;
        private BigDecimal finishedKg = ZERO;
        private BigDecimal boxUnits = ZERO;
        private BigDecimal vinylUnits = ZERO;
        private BigDecimal tofuResaleQty = ZERO;
        private BigDecimal tofuPurchaseCost = ZERO;
        private final Map<BeanType, BigDecimal> finishedKgByBean = new EnumMap<>(BeanType.class);
        private final Set<LocalDate> deliveryDates = new LinkedHashSet<>();
        private final Map<LocalDate, BigDecimal> trimmedKgByDate = new LinkedHashMap<>();

        private VendorAccumulator(String vendorName) {
            this.vendorName = vendorName;
        }
    }
}
