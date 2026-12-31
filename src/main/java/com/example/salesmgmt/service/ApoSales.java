package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.ItemCatalog;
import java.math.BigDecimal;
import java.util.List;
import org.apache.poi.ss.usermodel.*;

public record ApoSales(BigDecimal tofu, BigDecimal sprouts, BigDecimal other) {
    public static boolean matches(String name) {
        return name != null && name.replaceAll("\\s+", "").contains("아포농협");
    }

    public static ApoSales empty() {
        return new ApoSales(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public ApoSales add(String item, BigDecimal amount) {
        if (amount == null) return this;
        String key = ItemCatalog.normalizeTemplateLabel(item);
        if (key == null) key = item == null ? "" : item.replaceAll("\\s+", "");
        return switch (key) {
            case "손두부", "두부판", "두부" -> new ApoSales(tofu.add(amount), sprouts, other);
            case "두절kg", "일반콩나물", "소립", "곱슬콩나물", "3.5kg일반", "3.5kg곱슬", "콩나물" ->
                    new ApoSales(tofu, sprouts.add(amount), other);
            default -> new ApoSales(tofu, sprouts, other.add(amount));
        };
    }

    static void headers(Row row, int offset, CellStyle style) {
        for (String label : List.of("두부 매출", "콩나물 매출", "기타·조정")) {
            Cell cell = row.createCell(offset++);
            cell.setCellValue(label);
            cell.setCellStyle(style);
        }
    }

    void write(Row row, int offset, CellStyle style) {
        for (var value : List.of(tofu, sprouts, other)) {
            Cell cell = row.createCell(offset++);
            cell.setCellValue(value.doubleValue());
            cell.setCellStyle(style);
        }
    }

    void appendTo(Sheet sheet) {
        var book = sheet.getWorkbook();
        var money = book.createCellStyle();
        money.setDataFormat(book.createDataFormat().getFormat("#,##0"));
        int start = sheet.getLastRowNum() + 2;
        var header = sheet.createRow(start);
        var amounts = sheet.createRow(start + 1);
        header.createCell(0).setCellValue("품목별 매출");
        headers(header, 1, book.getCellStyleAt(0));
        write(amounts, 1, money);
    }
}
