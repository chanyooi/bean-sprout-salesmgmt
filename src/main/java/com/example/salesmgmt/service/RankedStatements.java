package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.StatementWorkbookResult;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;

final class RankedStatements {
    private record Entry(String name, BigDecimal amount) {}
    private final YearMonth month;
    private final boolean includeZero;
    private final List<Entry> entries = new ArrayList<>();
    private int removed;
    private final Map<String, ApoSales> splits = new HashMap<>();
    void breakdown(String name, ApoSales split) { splits.put(name, split); }

    RankedStatements(YearMonth month, boolean includeZero) {
        this.month = month;
        this.includeZero = includeZero;
    }

    void add(String name, BigDecimal amount) {
        entries.add(new Entry(name, amount));
    }

    StatementWorkbookResult result(StatementWorkbookResult source, byte[] bytes) {
        return new StatementWorkbookResult(bytes, "송천_" + month + "_전체거래처명세서.xlsx",
                entries.size(), source.sheetWithSalesCount() - removed,
                source.removedEmptySheetCount() + removed, source.warningCount());
    }

    void finish(XSSFWorkbook book) {
        if (!includeZero) {
            entries.removeIf(e -> {
                if (e.amount().signum() != 0) return false;
                book.removeSheetAt(book.getSheetIndex(e.name()));
                removed++;
                return true;
            });
        }
        if (entries.isEmpty()) throw new IllegalArgumentException("해당 월에 출력할 명세서가 없습니다.");
        entries.sort(Comparator.comparing(Entry::amount).reversed().thenComparing(Entry::name));
        String title = "전체 매출 요약";
        for (int i = 2; book.getSheet(title) != null; i++) title = "전체 매출 요약 " + i;
        var summary = book.createSheet(title);
        book.setSheetOrder(title, 0);
        summary.setColumnWidth(0, 12 * 256);
        summary.setColumnWidth(1, 42 * 256);
        summary.setColumnWidth(2, 26 * 256);
        summary.createFreezePane(0, 2);
        var heading = book.createCellStyle();
        var bold = book.createFont();
        bold.setBold(true);
        bold.setColor(IndexedColors.WHITE.getIndex());
        heading.setFont(bold);
        heading.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        heading.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        var linkStyle = book.createCellStyle();
        var blue = book.createFont();
        blue.setColor(IndexedColors.BLUE.getIndex());
        blue.setUnderline(Font.U_SINGLE);
        linkStyle.setFont(blue);
        var money = book.createCellStyle();
        money.setDataFormat(book.createDataFormat().getFormat("#,##0"));
        var totals = summary.createRow(0);
        totals.createCell(0).setCellValue(month.toString());
        totals.createCell(1).setCellValue("합계 (" + entries.size() + "개 명세서)");
        totals.createCell(2).setCellValue(entries.stream().map(Entry::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue());
        totals.getCell(2).setCellStyle(money);
        var headers = summary.createRow(1);
        for (String label : List.of("순위", "거래처명 (명세서 이동)", "최종 청구금액 (원)")) {
            var cell = headers.createCell(headers.getPhysicalNumberOfCells());
            cell.setCellValue(label);
            cell.setCellStyle(heading);
        }
        if (entries.stream().anyMatch(e -> splits.containsKey(e.name()))) {
            ApoSales.headers(headers, 3, heading);
            for (int col = 3; col <= 5; col++) summary.setColumnWidth(col, 20 * 256);
        }
        int rank = 0;
        for (Entry e : entries) {
            book.setSheetOrder(e.name(), ++rank);
            book.setSheetVisibility(rank, SheetVisibility.VISIBLE);
            var row = summary.createRow(rank + 1);
            row.createCell(0).setCellValue(rank);
            var name = row.createCell(1);
            name.setCellValue(e.name());
            var link = book.getCreationHelper().createHyperlink(HyperlinkType.DOCUMENT);
            link.setAddress("'" + e.name().replace("'", "''") + "'!A1");
            name.setHyperlink(link);
            name.setCellStyle(linkStyle);
            row.createCell(2).setCellValue(e.amount().doubleValue());
            row.getCell(2).setCellStyle(money);
            if (splits.containsKey(e.name())) splits.get(e.name()).write(row, 3, money);
        }
        book.setActiveSheet(0);
        book.setSelectedTab(0);
        book.setFirstVisibleTab(0);
    }

    // Keep the original values and formulas. Reuse styles across all sheets.
    static final class IntegerFormats {
        private final Map<Short, CellStyle> styles = new HashMap<>();
        private final Workbook book;
        IntegerFormats(Workbook book) { this.book = book; }

        void apply(Sheet sheet) {
            for (Row row : sheet) for (Cell cell : row) {
                if (cell.getCellType() == CellType.STRING) {
                    String value = cell.getStringCellValue();
                    if (value.matches("-?[0-9,]+\\.0+")) cell.setCellValue(value.substring(0, value.indexOf('.')));
                    continue;
                }
                if (cell.getCellType() != CellType.NUMERIC && cell.getCellType() != CellType.FORMULA) continue;
                var style = cell.getCellStyle();
                String pattern = style.getDataFormatString();
                if (pattern == null || DateUtil.isADateFormat(style.getDataFormat(), pattern)) continue;
                String integer = pattern.equalsIgnoreCase("General") ? "0" :
                        pattern.replaceAll("(?<=[0#])\\.[0#?]+", "");
                if (pattern.equals(integer)) continue;
                cell.setCellStyle(styles.computeIfAbsent(style.getIndex(), key -> {
                    var copy = book.createCellStyle();
                    copy.cloneStyleFrom(style);
                    copy.setDataFormat(book.createDataFormat().getFormat(integer));
                    return copy;
                }));
            }
        }
    }
}
