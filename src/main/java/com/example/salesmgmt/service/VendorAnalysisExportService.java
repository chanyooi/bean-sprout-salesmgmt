package com.example.salesmgmt.service;

import com.example.salesmgmt.entity.*;
import com.example.salesmgmt.repository.SalesItemRepository;
import jakarta.persistence.EntityManager;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

@Service
public class VendorAnalysisExportService {
    private final EntityManager em;
    private final SalesItemRepository salesItems;
    private final MonthlySalesReportService salesReports;
    private final PaymentService payments;
    private final MonthlyProfitService profits;

    public VendorAnalysisExportService(EntityManager em, SalesItemRepository salesItems,
            MonthlySalesReportService salesReports, PaymentService payments, MonthlyProfitService profits) {
        this.em = em;
        this.salesItems = salesItems;
        this.salesReports = salesReports;
        this.payments = payments;
        this.profits = profits;
    }

    record Key(Long vendor, YearMonth month) {}
    record ProductKey(Long vendor, YearMonth month, String product) {}
    record DayKey(Long vendor, LocalDate day) {}

    static final class Stats {
        BigDecimal ledger = BigDecimal.ZERO, reported = BigDecimal.ZERO, qty = BigDecimal.ZERO;
        long lines, missing;
        Set<Long> orders = new HashSet<>();
        Set<LocalDate> days = new HashSet<>();
        LocalDate first, last;
        void add(SalesItemEntity item) {
            var o = item.getSalesOrder();
            boolean missingPrice = missingPrice(item);
            lines++;
            if (missingPrice) missing++;
            qty = qty.add(zero(item.getQuantity()));
            if (!missingPrice) reported = reported.add(reportAmount(item));
            if (item.getLineAmount() != null) ledger = ledger.add(ReceivableBillingAdjustmentService.signedVendorLedgerAmount(item));
            orders.add(o.getId());
            days.add(o.getDeliveryDate());
            if (first == null || first.isAfter(o.getDeliveryDate())) first = o.getDeliveryDate();
            if (last == null || last.isBefore(o.getDeliveryDate())) last = o.getDeliveryDate();
        }
    }

    private static boolean missingPrice(SalesItemEntity i) {
        return !ReceivableBillingAdjustmentService.isPalgongTofuTray(i)
                && (i.getUnitPrice() == null || i.getLineAmount() == null);
    }
    private static BigDecimal reportAmount(SalesItemEntity i) {
        return ReceivableBillingAdjustmentService.isPalgongTofuTray(i)
                ? ReceivableBillingAdjustmentService.billingAmount(i) : i.getLineAmount();
    }
    private static BigDecimal zero(BigDecimal n) { return n == null ? BigDecimal.ZERO : n; }
    static BigDecimal growth(BigDecimal current, BigDecimal prior, boolean payable) {
        if (current == null || prior == null || prior.signum() == 0) return null;
        if (payable) return prior.subtract(current).divide(prior.abs(), 8, RoundingMode.HALF_UP);
        return current.subtract(prior).divide(prior, 8, RoundingMode.HALF_UP);
    }
    private static BigDecimal mean(BigDecimal total, long n) {
        return n == 0 ? null : total.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
    }
    private <T> List<T> all(Class<T> type, String suffix) {
        return em.createQuery("select e from " + type.getSimpleName() + " e " + suffix, type).getResultList();
    }
    private static boolean payable(VendorEntity v) { return VendorDetailService.isPayableVendor(v); }
    private static String name(Map<Long, VendorEntity> vendors, Long id) {
        var v = vendors.get(id);
        return v == null ? null : v.getInputName();
    }
    private static BigDecimal selected(Key k, Map<Key, Stats> monthly, Map<Key, BigDecimal> history) {
        if (k.month().isBefore(VendorDetailService.SYSTEM_START_MONTH)) return history.get(k);
        Stats s = monthly.get(k);
        return s == null || s.lines == s.missing ? null : s.ledger;
    }

    @Transactional(readOnly = true)
    public byte[] export() throws IOException {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.setCompressTempFiles(true);
            try {
                fill(wb);
                wb.write(out);
                return out.toByteArray();
            } finally {
                wb.dispose();
            }
        }
    }

    private void fill(Workbook wb) {
        Style styles = new Style(wb);
        Table guide = new Table(wb, styles, "00_분석가이드", "항목", "설명");
        Table vendorsTable = new Table(wb, styles, "01_거래처종합", "거래처ID", "거래처명", "명세서명", "원본명", "사용여부", "거래유형", "배송코스", "배송순서", "지역", "주소", "정산방식", "명세서 발송방법", "명세서 양식여부", "메모", "등록단가품목수", "관측월수", "누적거래처장부금액", "관측월평균", "최근관측월", "최근관측월금액", "직전월 대비율", "전년동월 대비율", "최초 주문일", "최근 주문일", "주문건수", "배송일수", "미등록단가행수");
        Table trends = new Table(wb, styles, "02_거래처월별추이", "거래처ID", "거래처명", "월", "자료출처", "월상태", "거래처장부금액", "전월금액", "전월대비율", "전년동월금액", "전년동월대비율", "월매출화면기준액", "실제장부 보정액", "수기과거금액", "주문건수", "배송일수", "품목행수", "미등록단가행수");
        Table pricesTable = new Table(wb, styles, "03_현재단가", "거래처ID", "거래처명", "품목", "등록단가", "원본시트");
        Table productTable = new Table(wb, styles, "04_월별품목", "거래처ID", "거래처명", "월", "품목", "수량", "매출화면기준액", "거래처장부액", "주문건수", "품목행수", "미등록단가행수");
        Table raw = new Table(wb, styles, "05_판매원본", "판매행ID", "주문ID", "주문번호", "거래처ID", "거래처명", "배송일", "월", "품목", "수량", "실제단가", "DB원본금액", "월매출화면기준액", "거래처장부보정액", "단가미확정", "배송방법", "주문메모", "회수통단가", "원본시트", "원본행");
        Table daily = new Table(wb, styles, "06_일별거래처", "거래처ID", "거래처명", "배송일", "요일", "매출화면기준액", "거래처장부액", "주문건수", "품목행수", "미등록단가행수");
        Table historyTable = new Table(wb, styles, "07_과거수기매출", "거래처ID", "거래처명", "월", "등록원본금액", "거래처장부보정액", "추이반영여부");
        Table receivable = new Table(wb, styles, "08_월별정산", "거래처ID", "거래처명", "월", "정산방식", "청구액", "입금반영액", "미수금 또는 지급예정액", "상태");
        Table effectivePayment = new Table(wb, styles, "09_월별반영입금", "입금ID", "거래처ID", "거래처명", "정산월", "입금일", "주 시작일", "반영원본액", "메모");
        Table monthlyPayment = new Table(wb, styles, "10_월입금원본", "입금ID", "거래처ID", "거래처명", "정산월", "입금일", "금액", "메모", "등록일시");
        Table weeklyPayment = new Table(wb, styles, "11_주입금원본", "입금ID", "거래처ID", "거래처명", "주 시작일", "입금일", "금액", "메모", "등록일시");
        Table promotion = new Table(wb, styles, "12_행사단가", "거래처ID", "거래처명", "품목", "시작일", "종료일", "행사단가", "메모", "등록일시");
        Table company = new Table(wb, styles, "13_회사월별손익", "월", "월상태", "월매출화면기준액", "손익기준보정매출", "주문건수", "거래처수", "미등록단가행수", "콩사용원가", "기타비용", "총원가", "추정이익", "추정이익률", "콩원가미확정건수", "미배부회사공통비");
        Table vendorProfit = new Table(wb, styles, "14_거래처추정손익", "거래처ID", "거래처명", "월", "손익기준매출", "판매중량kg", "직접원가", "직접이익", "생산공통비(미배부)", "배송비", "기타포장비", "배부비용", "직접·배송 비용", "공헌이익", "공헌이익률", "배송횟수", "배분 공통비", "차감 후 이익", "차감 후 수익률");
        Table purchases = new Table(wb, styles, "15_콩입고", "입고ID", "입고일", "종류", "원산지", "포대수", "중량kg", "포대당단가", "입고금액", "메모");
        Table usages = new Table(wb, styles, "16_콩사용", "사용ID", "사용일", "종류", "원산지", "포대수", "중량kg", "kg당단가", "사용원가", "메모");
        Table expenses = new Table(wb, styles, "17_운영비용", "비용ID", "월", "분류", "품목", "금액");
        Table oldExpenses = new Table(wb, styles, "18_기존월비용원본", "비용ID", "월", "종류", "금액");
        Table periods = new Table(wb, styles, "19_주정산기간", "거래처ID", "거래처명", "기준주", "시작일", "종료일");
        Table closures = new Table(wb, styles, "20_월마감", "월", "마감일시");
        Table credit = new Table(wb, styles, "21_조합외상장부", "거래ID", "거래일", "거래유형", "금액", "부호반영금액", "메모", "등록일시");
        Table bookkeeping = new Table(wb, styles, "22_수기월별회계", "ID", "연도", "월", "계정코드", "금액");
        Table journals = new Table(wb, styles, "23_수기분개", "ID", "거래일", "적요", "차변계정", "대변계정", "금액");
        Table statements = new Table(wb, styles, "24_표준재무제표입력", "연도", "구분", "코드", "금액");

        Map<Long, VendorEntity> vendors = new LinkedHashMap<>();
        Map<String, Long> idByName = new HashMap<>();
        for (var v : all(VendorEntity.class, "order by e.inputName, e.id")) {
            vendors.put(v.getId(), v); idByName.put(v.getInputName(), v.getId());
        }
        Map<Long, VendorProfileEntity> profiles = new HashMap<>();
        for (var p : all(VendorProfileEntity.class, "join fetch e.vendor")) profiles.put(p.getVendor().getId(), p);
        Map<Long, Integer> priceCounts = new HashMap<>();
        for (var p : all(VendorPriceEntity.class, "join fetch e.vendor order by e.vendor.id, e.itemName")) {
            pricesTable.add(p.getVendor().getId(), p.getVendor().getInputName(), p.getItemName(), p.getUnitPrice(), p.getSourceSheet());
            if (p.getUnitPrice() != null) priceCounts.merge(p.getVendor().getId(), 1, Integer::sum);
        }
        Set<YearMonth> months = new TreeSet<>();
        Set<YearMonth> systemMonths = new TreeSet<>();
        Set<YearMonth> salesMonths = new TreeSet<>();
        Map<Key, BigDecimal> history = new HashMap<>();
        for (var h : all(VendorHistoricalMonthlySpendEntity.class, "join fetch e.vendor order by e.spendMonth, e.vendor.id")) {
            YearMonth m = YearMonth.from(h.getSpendMonth());
            BigDecimal amount = VendorDetailService.historicalAmount(h.getAmount(), payable(h.getVendor()));
            boolean use = m.isBefore(VendorDetailService.SYSTEM_START_MONTH);
            history.put(new Key(h.getVendor().getId(), m), amount);
            months.add(m);
            historyTable.add(h.getVendor().getId(), h.getVendor().getInputName(), m, h.getAmount(), amount, use);
        }
        for (LocalDate d : em.createQuery("select distinct e.deliveryDate from SalesOrderEntity e", LocalDate.class).getResultList()) {
            YearMonth m = YearMonth.from(d); salesMonths.add(m); months.add(m); systemMonths.add(m);
        }
        for (var p : all(PaymentEntity.class, "join fetch e.vendor order by e.settlementMonth, e.paymentDate, e.id")) {
            YearMonth m = YearMonth.parse(p.getSettlementMonth());
            months.add(m); systemMonths.add(m);
            monthlyPayment.add(p.getId(), p.getVendor().getId(), p.getVendor().getInputName(), m, p.getPaymentDate(), p.getAmount(), p.getNote(), p.getCreatedAt());
        }
        for (var p : all(WeeklyPaymentEntity.class, "join fetch e.vendor order by e.weekStart, e.paymentDate, e.id")) {
            YearMonth first = YearMonth.from(p.getWeekStart()), last = YearMonth.from(p.getWeekStart().plusDays(6));
            months.add(first); months.add(last); systemMonths.add(first); systemMonths.add(last);
            weeklyPayment.add(p.getId(), p.getVendor().getId(), p.getVendor().getInputName(), p.getWeekStart(), p.getPaymentDate(), p.getAmount(), p.getNote(), p.getCreatedAt());
        }
        Set<String> closed = new HashSet<>();
        for (var c : all(MonthlyClosureEntity.class, "order by e.monthKey")) {
            closed.add(c.getMonthKey());
            closures.add(c.getMonthKey(), c.getClosedAt());
        }
        for (var p : all(SalesPromotionEntity.class, "join fetch e.vendor order by e.startDate, e.vendor.id")) {
            promotion.add(p.getVendor().getId(), p.getVendor().getInputName(), p.getItemName(), p.getStartDate(), p.getEndDate(), p.getPromotionUnitPrice(), p.getMemo(), p.getCreatedAt());
        }
        for (var p : all(BeanPurchaseEntity.class, "order by e.purchaseDate, e.id")) {
            purchases.add(p.getId(), p.getPurchaseDate(), p.getBeanType(), p.getOrigin(), p.getBagCount(), p.getTotalKg(), p.getUnitPricePerBag(), p.getTotalAmount(), p.getNote());
            systemMonths.add(YearMonth.from(p.getPurchaseDate()));
        }
        for (var u : all(BeanUsageEntity.class, "order by e.usageDate, e.id")) {
            usages.add(u.getId(), u.getUsageDate(), u.getBeanType(), u.getOrigin(), u.getBagCount(), u.getTotalKg(), u.getUnitPricePerKg(), u.getUsageCost(), u.getNote());
            systemMonths.add(YearMonth.from(u.getUsageDate()));
        }
        for (var e : all(MonthlyExpenseItemEntity.class, "order by e.monthStart, e.id")) {
            expenses.add(e.getId(), YearMonth.from(e.getMonthStart()), e.getCategory(), e.getItemName(), e.getAmount());
            systemMonths.add(YearMonth.from(e.getMonthStart()));
        }
        for (var e : all(MonthlyExpenseEntity.class, "order by e.monthStart, e.id")) {
            oldExpenses.add(e.getId(), YearMonth.from(e.getMonthStart()), e.getExpenseType(), e.getAmount());
            systemMonths.add(YearMonth.from(e.getMonthStart()));
        }
        for (var p : all(WeeklySettlementPeriodEntity.class, "join fetch e.vendor order by e.weekAnchor, e.vendor.id"))
            periods.add(p.getVendor().getId(), p.getVendor().getInputName(), p.getWeekAnchor(), p.getStartsOn(), p.getEndsOn());

        for (var c : all(AssociationCreditTransactionEntity.class, "order by e.transactionDate, e.id"))
            credit.add(c.getId(), c.getTransactionDate(), c.getTypeLabel(), c.getAmount(), c.getSignedAmount(), c.getNote(), c.getCreatedAt());
        for (var e : all(ManualBookkeepingMonthlyEntity.class, "order by e.year, e.month, e.categoryCode"))
            bookkeeping.add(e.getId(), e.getYear(), e.getMonth(), e.getCategoryCode(), e.getAmount());
        for (var e : all(ManualJournalEntryEntity.class, "order by e.entryDate, e.id"))
            journals.add(e.getId(), e.getEntryDate(), e.getDescription(), e.getDebitAccount(), e.getCreditAccount(), e.getAmount());
        for (var e : all(StandardStatementValueEntity.class, "order by e.year, e.type, e.code"))
            statements.add(e.getYear(), e.getType(), e.getCode(), e.getAmount());

        Map<Key, Stats> monthly = new HashMap<>();
        Map<Long, Stats> lifetime = new HashMap<>();
        YearMonth now = YearMonth.now(ZoneId.of("Asia/Seoul"));
        for (YearMonth m : systemMonths) {
            Map<ProductKey, Stats> product = new LinkedHashMap<>();
            Map<DayKey, Stats> days = new LinkedHashMap<>();
            if (salesMonths.contains(m)) {
                for (var i : salesItems.findForMonthlyReport(m.atDay(1), m.atEndOfMonth())) {
                    var o = i.getSalesOrder(); var v = o.getVendor(); Long id = v.getId();
                    raw.add(i.getId(), o.getId(), o.getOrderNumber(), id, v.getInputName(), o.getDeliveryDate(), m, i.getItemName(),
                            i.getQuantity(), i.getUnitPrice(), i.getLineAmount(), missingPrice(i) ? null : reportAmount(i),
                            i.getLineAmount() == null ? null : ReceivableBillingAdjustmentService.signedVendorLedgerAmount(i),
                            missingPrice(i), o.getDeliveryMethod(), o.getNote(), o.getReturnContainerUnitPrice(), o.getSourceSheet(), o.getSourceRow());
                    monthly.computeIfAbsent(new Key(id, m), k -> new Stats()).add(i);
                    lifetime.computeIfAbsent(id, k -> new Stats()).add(i);
                    product.computeIfAbsent(new ProductKey(id, m, i.getItemName()), k -> new Stats()).add(i);
                    days.computeIfAbsent(new DayKey(id, o.getDeliveryDate()), k -> new Stats()).add(i);
                }
            }
            for (var entry : product.entrySet()) {
                var k = entry.getKey(); var s = entry.getValue();
                productTable.add(k.vendor(), name(vendors,k.vendor()), k.month(), k.product(), s.qty, s.reported, s.ledger, s.orders.size(), s.lines, s.missing);
            }
            for (var entry : days.entrySet()) {
                var k = entry.getKey(); var s = entry.getValue();
                daily.add(k.vendor(), name(vendors,k.vendor()), k.day(), k.day().getDayOfWeek(), s.reported, s.ledger, s.orders.size(), s.lines, s.missing);
            }
            var report = salesReports.createReport(m);
            var pay = payments.createMonthlyReport(m, report);
            for (var r : pay.vendorRows()) receivable.add(r.vendorId(), r.vendorName(), m, r.paymentCycle(), r.billedAmount(), r.paidAmount(), r.outstandingAmount(), r.status());
            for (var r : pay.paymentRows()) effectivePayment.add(r.paymentId(), r.vendorId(), r.vendorName(), m, r.paymentDate(), r.weekStart(), r.amount(), r.note());
            if (!m.isBefore(VendorDetailService.SYSTEM_START_MONTH)) {
                var p = profits.createReport(m, report);
                company.add(m, monthStatus(m,now,closed), report.confirmedSales(), p.confirmedSales(), report.orderCount(), report.vendorCount(), report.missingPriceCount(),
                        p.beanUsageCost(), p.otherExpenseTotal(), p.totalCost(), p.estimatedProfit(), new Ratio(p.estimatedProfitMarginPercent().movePointLeft(2)), p.missingBeanCostUsageCount(), p.unallocatedCompanyExpense());
                for (var r : p.vendorRows()) vendorProfit.add(idByName.get(r.vendorName()), r.vendorName(), m, r.sales(), r.soldKg(), r.directCost(), r.directProfit(), r.productionOverhead(), r.deliveryOverhead(), r.packagingOverhead(), r.allocatedOverhead(), r.totalCost(), p.isBeanCostIncomplete() ? null : r.estimatedProfit(), p.isBeanCostIncomplete() || r.sales().signum() <= 0 ? null : new Ratio(r.estimatedProfitMarginPercent().movePointLeft(2)), r.deliveryCount(), p.isCommonAllocationAvailable() ? p.allocatedCommonCost(r) : null, p.isCommonAllocationAvailable() ? p.adjustedProfit(r) : null, p.isCommonAllocationAvailable() && r.sales().signum() > 0 ? new Ratio(p.adjustedMarginPercent(r).movePointLeft(2)) : null);
            }
        }

        if (!months.isEmpty()) {
            YearMonth first = Collections.min(months), last = Collections.max(months);
            for (YearMonth m = first; !m.isAfter(last); m = m.plusMonths(1)) months.add(m);
        }
        // Include every vendor, including inactive and vendors without sales. Missing observations stay blank, never fabricated as zero.
        for (var v : vendors.values()) {
            Long id = v.getId();
            var p = profiles.get(id);
            BigDecimal total = BigDecimal.ZERO;
            int observed = 0;
            YearMonth latest = null;
            for (YearMonth m : months) {
                Key k = new Key(id,m);
                Stats s = monthly.get(k);
                BigDecimal manual = history.get(k);
                BigDecimal amount = selected(k, monthly, history);
                BigDecimal previous = selected(new Key(id,m.minusMonths(1)), monthly, history);
                BigDecimal yearAgo = selected(new Key(id,m.minusYears(1)), monthly, history);
                if (amount != null) { total = total.add(amount); observed++; latest = m; }
                String source = m.isBefore(VendorDetailService.SYSTEM_START_MONTH)
                        ? (manual == null ? "미등록" : "수기 과거자료")
                        : (s == null ? "기록 없음" : (s.missing > 0 ? "실제 장부(미확정 포함)" : "실제 장부"));
                trends.add(id, v.getInputName(), m, source, monthStatus(m,now,closed), amount, previous,
                        new Ratio(growth(amount,previous,payable(v))), yearAgo, new Ratio(growth(amount,yearAgo,payable(v))),
                        s == null ? null : s.reported, s == null ? null : s.ledger, manual,
                        s == null ? null : s.orders.size(), s == null ? null : s.days.size(), s == null ? null : s.lines, s == null ? null : s.missing);
            }
            Stats life = lifetime.get(id);
            BigDecimal last = latest == null ? null : selected(new Key(id,latest),monthly,history);
            String region = p == null ? null : p.getSalesRegion();
            if ((region == null || region.isBlank()) && p != null) region = VendorRegionService.addressRegion(p.getAddress());
            vendorsTable.add(id, v.getInputName(), v.getStatementName(), v.getOriginalInputName(),
                    p == null || p.isActive(), payable(v) ? "매입·지급 거래처" : "판매 거래처", p == null ? "미지정" : p.getRouteCode(),
                    p == null ? null : p.getRouteOrder(), region, p == null ? null : p.getAddress(),
                    p == null ? "MONTHLY" : p.getPaymentCycle(), v.getStatementDeliveryMethod(), v.isStatementTemplateAvailable(), p == null ? null : p.getMemo(),
                    priceCounts.getOrDefault(id,0), observed, observed == 0 ? null : total, mean(total,observed), latest, last,
                    new Ratio(latest == null ? null : growth(last,selected(new Key(id,latest.minusMonths(1)),monthly,history),payable(v))),
                    new Ratio(latest == null ? null : growth(last,selected(new Key(id,latest.minusYears(1)),monthly,history),payable(v))),
                    life == null ? null : life.first, life == null ? null : life.last, life == null ? 0 : life.orders.size(), life == null ? 0 : life.days.size(), life == null ? 0 : life.missing);
        }
        guide.add("파일 성격", "송천 운영 DB의 다운로드 시점 전체 기간 분석용 스냅샷. 외부 AI로 자동 전송하지 않음.");
        guide.add("생성시각 (한국)", LocalDateTime.now(ZoneId.of("Asia/Seoul")));
        guide.add("거래처 수", vendors.size());
        guide.add("거래처 거래자료 최초월", months.isEmpty() ? null : Collections.min(months));
        guide.add("거래처 거래자료 최근월", months.isEmpty() ? null : Collections.max(months));
        guide.add("연결키", "거래처ID / 주문ID / 판매행ID. 거래처명이 바뀌어도 ID를 기준으로 연결.");
        guide.add("추이 기준", "2026-07 이전은 등록된 수기 과거자료, 이후는 실제 판매 장부 보정금액. 두 출처를 더하지 말 것.");
        guide.add("금액 정의", "원 단위. 월매출화면, 거래처장부, 손익보정매출은 특수품목/매입·회수통 처리에 따라 다를 수 있음. 팔공은 매입·지급 거래처(음수 장부금액).");
        guide.add("미확정과 공란", "공란은 미등록/비교불가/모든 단가 미확정. 숫자 0과 다름. 일부 미확정이면 월 합계는 확인된 금액만 반영. 실제 판매 없는 월과 자료 누락은 구별할 수 없으므로 0으로 대체하지 말 것.");
        guide.add("증감률", "직전 달 및 전년 같은 달의 관측금액이 모두 있고 기준액이 0이 아닐 때 계산. 팔공은 지급액 절댓값 증가 방향으로 계산. 진행 중 월은 완결 월과 직접 비교 주의.");
        guide.add("관측월평균", "자료가 확인된 월만의 평균. 미등록 월은 제외. 부분월·미확정 일부 포함 가능.");
        guide.add("수량", "품목별 판매단위가 서로 달라 전체 수량을 kg로 해석하지 말 것. 실제 kg는 손익 시트 판매중량 사용.");
        guide.add("정산", "08·09는 기존 정산 화면 집계 및 월 배부 결과. 10·11은 원본 장부이므로 합산하면 중복될 수 있음. 음수 잔액은 지급예정.");
        guide.add("손익", "13은 회사 전체 추정손익, 14는 공통비 차감 전 거래처 공헌이익. 배송·포장 등은 배부 추정값. 공통비는 양수 매출에 비례 배분한 차감 후 참고 수익률을 추가 표시(회사 총손익은 불변). 콩 원가 불완전 시 거래처 이익·이익률 미표시. 과거 수기매출 기간 손익 추정 없음.");
        guide.add("비용", "17은 운영비 항목, 18은 기존 월비용 원본. 중복 가능성이 있어 단순 합산 금지.");
        guide.add("추가 회계", "21~24는 별도 조합 외상·수기 회계·분개·표준재무제표 입력 원본. 매출 및 손익과 중복될 수 있으므로 더하지 말 것.");
        guide.add("개인정보", "전화번호, 계좌/개인 가계부, 로그인정보, 인증정보 미포함. 거래처 주소와 메모는 포함되므로 외부 AI 업로드 전 필요 시 삭제.");
        guide.add("분석 추천", "거래처별 매출 성장/감소, 반복주문과 이탈 위험, 품목·실제단가 변화, 지역·배송코스별 효율, 미수금, 추정 마진, 매출 집중도 및 누락 데이터 점검. 추정과 사실을 구분할 것.");
        for (Table t : styles.tables) t.finish();
    }

    private static String monthStatus(YearMonth month, YearMonth now, Set<String> closed) {
        if (closed.contains(month.toString())) return "마감";
        if (month.equals(now)) return "진행 중";
        if (month.isAfter(now)) return "미래";
        if (month.isBefore(VendorDetailService.SYSTEM_START_MONTH)) return "수기자료 기간";
        return "미마감";
    }

    private record Ratio(BigDecimal value) {}
    private static final class Style {
        final CellStyle header, number, percent, date;
        final List<Table> tables = new ArrayList<>();
        Style(Workbook wb) {
            header = wb.createCellStyle();
            header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Font f = wb.createFont(); f.setBold(true); f.setColor(IndexedColors.WHITE.getIndex());
            header.setFont(f);
            number = wb.createCellStyle();
            number.setDataFormat(wb.createDataFormat().getFormat("#,##0.###;[Red](#,##0.###);0"));
            date = wb.createCellStyle();
            date.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd"));
            percent = wb.createCellStyle();
            percent.setDataFormat(wb.createDataFormat().getFormat("0.0%;[Red](0.0%);0.0%"));
        }
    }
    private static final class Table {
        final Workbook wb; final Style styles; final String name; final String[] headers;
        Sheet sheet; int row, part;
        Table(Workbook wb, Style styles, String name, String... headers) {
            this.wb=wb; this.styles=styles; this.name=name; this.headers=headers;
            styles.tables.add(this); open();
        }
        void open() {
            part++;
            sheet = wb.createSheet(part == 1 ? name : name + "_" + part);
            row=1;
            Row h = sheet.createRow(0); h.setHeightInPoints(23);
            for(int i=0;i<headers.length;i++) {
                Cell c=h.createCell(i); c.setCellValue(headers[i]); c.setCellStyle(styles.header);
                int width = headers[i].contains("메모") || headers[i].contains("주소") ? 40 : Math.max(15, Math.min(28, headers[i].length()*2+5));
                if(name.startsWith("00_") && i==1) width=100;
                sheet.setColumnWidth(i,width*256);
            }
            sheet.createFreezePane(1,1);
        }
        void add(Object... values) {
            if(values.length!=headers.length) throw new IllegalArgumentException("Export column mismatch: "+name);
            if(row>=1_048_576) { finish(); open(); }
            Row r=sheet.createRow(row++);
            for(int i=0;i<values.length;i++) {
                Object v=values[i]; if(v==null || (v instanceof Ratio ratio && ratio.value()==null)) continue;
                Cell c=r.createCell(i);
                if(v instanceof Ratio ratio) { if(ratio.value()!=null) { c.setCellValue(ratio.value().doubleValue()); c.setCellStyle(styles.percent); } }
                else if(v instanceof Long && (headers[i].endsWith("ID") || headers[i].equals("주문번호"))) c.setCellValue(v.toString());
                else if(v instanceof Number n) { c.setCellValue(n.doubleValue()); c.setCellStyle(styles.number); }
                else if(v instanceof LocalDate d) { c.setCellValue(d); c.setCellStyle(styles.date); }
                else if(v instanceof Boolean b) c.setCellValue(b);
                else { String s=v.toString(); c.setCellValue(s.length()>32767?s.substring(0,32767):s); }
            }
        }
        void finish() { sheet.setAutoFilter(new CellRangeAddress(0,Math.max(0,row-1),0,headers.length-1)); }
    }
}
