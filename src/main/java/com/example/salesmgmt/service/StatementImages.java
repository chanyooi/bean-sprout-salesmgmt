package com.example.salesmgmt.service;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Browser drawing data for the customer-facing part of each ranked sheet. */
public final class StatementImages {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM월 dd일", Locale.KOREA);

    private StatementImages() {}

    public record Page(String name, List<List<String>> rows, List<int[]> merges,
                       List<String> breakdown) {}

    public static List<Page> fromRanked(byte[] bytes) {
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var evaluator = book.getCreationHelper().createFormulaEvaluator();
            var pages = new ArrayList<Page>();
            // RankedStatements always inserts the internal summary first.
            for (int i = 1; i < book.getNumberOfSheets(); i++) {
                pages.add(page(book.getSheetAt(i), evaluator));
            }
            return pages;
        } catch (IOException ex) {
            throw new IllegalArgumentException("이미지용 명세서를 읽을 수 없습니다.", ex);
        }
    }

    private static Page page(Sheet sheet, FormulaEvaluator evaluator) {
        var rows = new ArrayList<List<String>>();
        var breakdown = new ArrayList<String>();
        boolean daily = false;
        boolean ended = false;
        for (Row row : sheet) {
            // Korean Excel date masks are not always recognized by POI.
            // Only the daily table's first column contains Excel date serials.
            Cell day = row.getCell(0);
            String first = daily && day != null && day.getCellType() == CellType.NUMERIC
                    ? day.getLocalDateTimeCellValue().format(DAY)
                    : display(day, evaluator);
            String label = first.replaceAll("\\s+", "");
            if (label.equals("날짜")) daily = true;
            if (label.equals("합계")) daily = false;
            if (label.equals("품목별매출")) {
                var amounts = sheet.getRow(row.getRowNum() + 1);
                for (int c = 1; c <= 3; c++) {
                    breakdown.add(display(row.getCell(c), evaluator) + "  "
                            + display(amounts.getCell(c), evaluator) + "원");
                }
                break;
            }
            // Omit internal payer/contact notes below the account line.
            if (ended) continue;
            while (rows.size() < row.getRowNum()) rows.add(List.of());
            var values = new ArrayList<String>();
            values.add(first);
            for (int c = 1; c < 12; c++) values.add(display(row.getCell(c), evaluator));
            rows.add(values);
            ended = label.startsWith("입금계좌");
        }
        if (!ended) throw new IllegalArgumentException(sheet.getSheetName()
                + " 명세서에 입금계좌 행이 없습니다. 양식을 확인해 주세요.");
        var merges = new ArrayList<int[]>();
        for (var region : sheet.getMergedRegions()) {
            if (region.getFirstRow() < rows.size() && region.getLastColumn() < 12) {
                merges.add(new int[]{region.getFirstRow(), region.getFirstColumn(),
                        Math.min(rows.size() - 1, region.getLastRow()), region.getLastColumn()});
            }
        }
        return new Page(sheet.getSheetName(), rows, merges, breakdown);
    }

    private static String display(Cell cell, FormulaEvaluator evaluator) {
        if (cell == null || cell.getCellType() == CellType.BLANK) return "";
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().format(DAY);
        }
        var value = evaluator.evaluate(cell);
        if (value == null) return "";
        return switch (value.getCellType()) {
            case NUMERIC -> String.format(Locale.US, "%,.0f", value.getNumberValue());
            case STRING -> value.getStringValue().strip();
            case BOOLEAN -> Boolean.toString(value.getBooleanValue());
            case ERROR -> "확인 필요";
            default -> "";
        };
    }
}
