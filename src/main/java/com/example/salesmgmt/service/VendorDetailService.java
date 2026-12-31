package com.example.salesmgmt.service;

import com.example.salesmgmt.entity.SalesItemEntity;
import com.example.salesmgmt.entity.VendorEntity;
import com.example.salesmgmt.entity.VendorHistoricalMonthlySpendEntity;
import com.example.salesmgmt.repository.SalesItemRepository;
import com.example.salesmgmt.repository.VendorHistoricalMonthlySpendRepository;
import com.example.salesmgmt.repository.VendorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class VendorDetailService {

    public static final YearMonth SYSTEM_START_MONTH = YearMonth.of(2026, 7);

    private final VendorRepository vendorRepository;
    private final SalesItemRepository salesItemRepository;
    private final VendorHistoricalMonthlySpendRepository historicalSpendRepository;

    public VendorDetailService(
            VendorRepository vendorRepository,
            SalesItemRepository salesItemRepository,
            VendorHistoricalMonthlySpendRepository historicalSpendRepository
    ) {
        this.vendorRepository = vendorRepository;
        this.salesItemRepository = salesItemRepository;
        this.historicalSpendRepository = historicalSpendRepository;
    }

    @Transactional(readOnly = true)
    public VendorDetailData load(Long vendorId, YearMonth selectedMonth) {
        var vendor = vendorRepository.findById(vendorId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "거래처를 찾을 수 없습니다."
                ));

        boolean payable = isPayableVendor(vendor);
        int selectedYear = selectedMonth.getYear();
        YearMonth comparisonStartMonth = YearMonth.of(selectedYear - 1, 1);
        YearMonth comparisonEndMonth = YearMonth.of(selectedYear, 12);

        List<SalesItemEntity> items = salesItemRepository.findForVendorPeriod(
                vendorId,
                comparisonStartMonth.atDay(1),
                comparisonEndMonth.atEndOfMonth()
        );

        Map<YearMonth, BigDecimal> totals = new LinkedHashMap<>();
        YearMonth cursor = comparisonStartMonth;
        while (!cursor.isAfter(comparisonEndMonth)) {
            totals.put(cursor, BigDecimal.ZERO);
            cursor = cursor.plusMonths(1);
        }

        for (SalesItemEntity item : items) {
            YearMonth itemMonth = YearMonth.from(
                    item.getSalesOrder().getDeliveryDate()
            );
            if (item.getLineAmount() != null) {
                totals.computeIfPresent(
                        itemMonth,
                        (month, total) -> total.add(ReceivableBillingAdjustmentService.signedVendorLedgerAmount(item))
                );
            }
        }

        List<VendorHistoricalMonthlySpendEntity> historical =
                historicalSpendRepository.findAllByVendor_IdAndSpendMonthBetween(
                        vendorId,
                        comparisonStartMonth.atDay(1),
                        comparisonEndMonth.atEndOfMonth()
                );

        Map<YearMonth, BigDecimal> manualAmounts = new LinkedHashMap<>();
        for (VendorHistoricalMonthlySpendEntity row : historical) {
            YearMonth month = YearMonth.from(row.getSpendMonth());
            BigDecimal amount = historicalAmount(row.getAmount(), payable);
            manualAmounts.put(month, amount);
            if (month.isBefore(SYSTEM_START_MONTH)) {
                totals.put(month, amount);
            }
        }

        List<OrderItemRow> selectedRows = new ArrayList<>();
        for (SalesItemEntity item : items) {
            YearMonth itemMonth = YearMonth.from(
                    item.getSalesOrder().getDeliveryDate()
            );
            if (!itemMonth.equals(selectedMonth)) {
                continue;
            }

            BigDecimal editablePrice = item.getUnitPrice();
            if (editablePrice != null && "회수통".equals(item.getItemName())) {
                editablePrice = editablePrice.abs();
            }

            selectedRows.add(new OrderItemRow(
                    item.getId(),
                    item.getSalesOrder().getId(),
                    item.getSalesOrder().getOrderNumber(),
                    item.getSalesOrder().getDeliveryDate(),
                    item.getItemName(),
                    item.getQuantity(),
                    editablePrice,
                    ReceivableBillingAdjustmentService.signedVendorLedgerAmount(item),
                    item.getSalesOrder().getDeliveryMethod(),
                    item.getSalesOrder().getNote()
            ));
        }

        List<MonthlySpendRow> monthlyRows = new ArrayList<>();
        for (int monthNumber = 1; monthNumber <= 12; monthNumber++) {
            YearMonth month = YearMonth.of(selectedYear, monthNumber);
            BigDecimal amount = totals.getOrDefault(month, BigDecimal.ZERO);
            BigDecimal previousMonthAmount = totals.getOrDefault(
                    month.minusMonths(1),
                    BigDecimal.ZERO
            );
            BigDecimal previousYearAmount = totals.getOrDefault(
                    month.minusYears(1),
                    BigDecimal.ZERO
            );

            monthlyRows.add(new MonthlySpendRow(
                    month.toString(),
                    monthNumber,
                    amount,
                    manualAmounts.containsKey(month),
                    month.isBefore(SYSTEM_START_MONTH),
                    growthRate(amount, previousMonthAmount, payable),
                    growthRate(amount, previousYearAmount, payable)
            ));
        }

        BigDecimal selectedTotal = selectedRows.stream()
                .map(OrderItemRow::lineAmount)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (selectedMonth.isBefore(SYSTEM_START_MONTH)) {
            selectedTotal = totals.getOrDefault(selectedMonth, BigDecimal.ZERO);
        }

        BigDecimal yearTotal = monthlyRows.stream()
                .map(MonthlySpendRow::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long selectedOrderCount = selectedRows.stream()
                .map(OrderItemRow::orderId)
                .distinct()
                .count();

        return new VendorDetailData(
                vendor.getId(),
                vendor.getInputName(),
                vendor.getStatementName(),
                selectedMonth.toString(),
                selectedYear,
                List.copyOf(monthlyRows),
                List.copyOf(selectedRows),
                selectedTotal,
                yearTotal,
                selectedOrderCount,
                selectedMonth.isBefore(SYSTEM_START_MONTH),
                payable
        );
    }

    public record DailyTrend(boolean mart, int peers, int days, int history,
            Map<String, BigDecimal[]> own, Map<String, BigDecimal[]> others, List<Integer> dates,
            Map<Long,String> options, java.util.Set<Long> selected) {}

    private static boolean mart(VendorEntity v) {
        return (v.getInputName() != null && v.getInputName().contains("마트"))
                || (v.getStatementName() != null && v.getStatementName().contains("마트"));
    }

    private static BigDecimal[] series(int length) {
        var values = new BigDecimal[length];
        java.util.Arrays.fill(values, BigDecimal.ZERO);
        return values;
    }

    @Transactional(readOnly = true)
    public DailyTrend dailyTrend(Long vendorId, YearMonth month) {
        return dailyTrend(vendorId, month, null);
    }

    @Transactional(readOnly = true)
    public DailyTrend dailyTrend(Long vendorId, YearMonth month, List<Long> requested) {
        var vendor = vendorRepository.findById(vendorId).orElseThrow();
        boolean compare = !isPayableVendor(vendor);
        var own = new LinkedHashMap<String, BigDecimal[]>();
        var others = new LinkedHashMap<String, BigDecimal[]>();
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        if (month.isBefore(SYSTEM_START_MONTH) || month.atDay(1).isAfter(today) || isPayableVendor(vendor))
            return new DailyTrend(compare, 0, 0, 0, own, others, List.of(), Map.of(), java.util.Set.of());
        LocalDate end = month.atEndOfMonth().isAfter(today) ? today : month.atEndOfMonth();
        int history = month.equals(SYSTEM_START_MONTH) ? 0 : 7;

        var start = month.atDay(1).minusDays(history);
        var indexes = new LinkedHashMap<LocalDate,Integer>();
        var dates = new ArrayList<Integer>();
        for (var date = start; !date.isAfter(end); date = date.plusDays(1)) {
            if (date.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) continue;
            indexes.put(date, indexes.size());
            if (!date.isBefore(month.atDay(1))) dates.add(date.getDayOfMonth());
        }
        int size = indexes.size();
        var options = new LinkedHashMap<Long,String>();
        if (compare) for (var v : vendorRepository.findAllByOrderByInputNameAsc()) {
            if (!v.getId().equals(vendorId))
                options.put(v.getId(), v.getInputName() + (isPayableVendor(v) ? " (지급처)" : ""));
        }
        var rows = compare ? salesItemRepository.findForMonthlyReport(start, end)
                : salesItemRepository.findForVendorPeriod(vendorId, start, end);
        var peers = new java.util.HashSet<Long>();
        for (var item : rows) {
            var order = item.getSalesOrder();
            var v = order.getVendor();
            if (mart(v) && !isPayableVendor(v) && options.containsKey(v.getId()) && indexes.containsKey(order.getDeliveryDate())
                    && !order.getDeliveryDate().isBefore(month.atDay(1))) peers.add(v.getId());
        }
        if (requested != null) {
            peers.clear();
            for (Long id : requested) if (options.containsKey(id)) peers.add(id);
        }
        for (var item : rows) {
            var order = item.getSalesOrder();
            if (!indexes.containsKey(order.getDeliveryDate())) continue;
            Long id = order.getVendor().getId();
            if (!vendorId.equals(id) && !peers.contains(id)) continue;
            var data = vendorId.equals(id) ? own : others;
            int i = indexes.get(order.getDeliveryDate());
            var amount = data.computeIfAbsent("매출액", k -> series(size));
            if (item.getLineAmount() != null)
                amount[i] = amount[i].add(ReceivableBillingAdjustmentService.signedVendorLedgerAmount(item));
            if (item.getQuantity() != null && item.getItemName() != null) {
                var qty = data.computeIfAbsent(item.getItemName(), k -> series(size));
                qty[i] = qty[i].add(item.getQuantity());
            }
        }
        return new DailyTrend(compare, peers.size(), dates.size(), size - dates.size(), own, others, dates, options, peers);
    }

    static boolean isPayableVendor(VendorEntity vendor) {
        return containsPalgong(vendor.getInputName()) || containsPalgong(vendor.getStatementName());
    }

    private static boolean containsPalgong(String name) {
        return name != null && name.contains("팔공");
    }

    static BigDecimal historicalAmount(BigDecimal amount, boolean payable) {
        return payable ? amount.abs().negate() : amount;
    }

    private BigDecimal growthRate(
            BigDecimal currentAmount,
            BigDecimal comparisonAmount,
            boolean payable
    ) {
        if (comparisonAmount == null || comparisonAmount.signum() == 0) {
            return null;
        }

        BigDecimal safeCurrent = currentAmount == null
                ? BigDecimal.ZERO
                : currentAmount;

        if (payable) {
            // Compare net expenditure rather than signed ledger values.
            return comparisonAmount.subtract(safeCurrent)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(comparisonAmount.abs(), 1, RoundingMode.HALF_UP);
        }
        return safeCurrent
                .subtract(comparisonAmount)
                .multiply(BigDecimal.valueOf(100))
                .divide(comparisonAmount, 1, RoundingMode.HALF_UP);
    }

    @Transactional
    public void saveHistoricalMonthlySpend(
            Long vendorId,
            YearMonth month,
            BigDecimal amount
    ) {
        if (month == null) {
            throw new IllegalArgumentException("등록할 월을 선택해주세요.");
        }
        if (!month.isBefore(SYSTEM_START_MONTH)) {
            throw new IllegalArgumentException(
                    "2026년 7월부터는 업로드된 장부 금액을 사용합니다. 2026년 6월 이전만 직접 등록할 수 있습니다."
            );
        }
        if (amount == null) {
            throw new IllegalArgumentException("금액을 입력해주세요.");
        }

        var vendor = vendorRepository.findById(vendorId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "거래처를 찾을 수 없습니다."
                ));

        boolean payable = isPayableVendor(vendor);
        if (!payable && amount.signum() < 0) {
            throw new IllegalArgumentException("사용금액은 0원 이상으로 입력해주세요.");
        }
        BigDecimal signedAmount = historicalAmount(amount, payable);
        LocalDate spendMonth = month.atDay(1);
        VendorHistoricalMonthlySpendEntity entity = historicalSpendRepository
                .findByVendor_IdAndSpendMonth(vendorId, spendMonth)
                .orElseGet(() -> new VendorHistoricalMonthlySpendEntity(
                        vendor,
                        spendMonth,
                        signedAmount
                ));

        entity.updateAmount(signedAmount);
        historicalSpendRepository.save(entity);
    }

    public record VendorDetailData(
            Long vendorId,
            String vendorName,
            String statementName,
            String selectedMonth,
            int selectedYear,
            List<MonthlySpendRow> monthlySpend,
            List<OrderItemRow> orderItems,
            BigDecimal selectedTotal,
            BigDecimal yearTotal,
            long selectedOrderCount,
            boolean historicalMonth,
            boolean payable
    ) {}

    public record MonthlySpendRow(
            String month,
            int monthNumber,
            BigDecimal amount,
            boolean manuallyRegistered,
            boolean historicalMonth,
            BigDecimal monthOverMonthGrowth,
            BigDecimal yearOverYearGrowth
    ) {}

    public record OrderItemRow(
            Long itemId,
            Long orderId,
            String orderNumber,
            LocalDate deliveryDate,
            String itemName,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal lineAmount,
            String deliveryMethod,
            String note
    ) {}
}
