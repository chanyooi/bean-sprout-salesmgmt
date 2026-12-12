package com.example.salesmgmt.service;

import com.example.salesmgmt.domain.ItemCatalog;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.util.Locale;

/** 원호노점의 기존 별도 양식 대신 일반 거래처 양식을 다운로드에 사용합니다. */
final class WonhoStatementTemplate {

    private static final String WONHO = "원호노점";
    private static final String PREFERRED_STANDARD = "VIP마트";

    private WonhoStatementTemplate() {}

    static XSSFSheet apply(XSSFWorkbook workbook, XSSFSheet target) {
        if (target == null || !WONHO.equals(target.getSheetName().trim())) {
            return target;
        }

        DataFormatter formatter = new DataFormatter(Locale.KOREA);
        XSSFSheet source = workbook.getSheet(PREFERRED_STANDARD);
        if (source == null || score(source, formatter) < 0) {
            source = null;
            int best = -1;
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                XSSFSheet candidate = workbook.getSheetAt(i);
                int score = score(candidate, formatter);
                if (score > best) {
                    best = score;
                    source = candidate;
                }
            }
        }
        // 일반 거래처가 없는 사용자 업로드 양식은 기존 시트를 보존합니다.
        if (source == null) {
            return target;
        }

        String sourceName = source.getSheetName();
        String targetName = target.getSheetName();
        int targetIndex = workbook.getSheetIndex(target);
        XSSFSheet replacement = workbook.cloneSheet(workbook.getSheetIndex(source));

        // 제목뿐 아니라 양식 안의 거래처명도 바꿉니다.
        for (Row row : replacement) {
            for (Cell cell : row) {
                if (cell.getCellType() == CellType.STRING
                        && cell.getStringCellValue().contains(sourceName)) {
                    cell.setCellValue(cell.getStringCellValue().replace(sourceName, targetName));
                }
            }
        }
        clearCopiedSummaryPrices(replacement, formatter);

        workbook.removeSheetAt(targetIndex);
        workbook.setSheetName(workbook.getSheetIndex(replacement), targetName);
        workbook.setSheetOrder(targetName, targetIndex);
        return replacement;
    }

    private static int score(XSSFSheet sheet, DataFormatter formatter) {
        String name = sheet.getSheetName().trim();
        if (WONHO.equals(name) || "선산식자재마트".equals(name) || name.startsWith("생성확인")) {
            return -1;
        }
        boolean summary = false;
        for (int i = 0; i <= Math.min(sheet.getLastRowNum(), 50); i++) {
            Row row = sheet.getRow(i);
            if (row == null) {
                continue;
            }
            String label = label(row.getCell(0), formatter);
            if ("콩나물품목".equals(label)) {
                summary = true;
            }
            if ("날짜".equals(label) && summary) {
                int count = 0;
                for (Cell cell : row) {
                    if (ItemCatalog.normalizeTemplateLabel(formatter.formatCellValue(cell)) != null) {
                        count++;
                    }
                }
                return count > 0 ? count : -1;
            }
        }
        return -1;
    }

    private static void clearCopiedSummaryPrices(XSSFSheet sheet, DataFormatter formatter) {
        int priceColumn = -1;
        for (Row row : sheet) {
            String first = label(row.getCell(0), formatter);
            if ("날짜".equals(first)) {
                break;
            }
            if ("콩나물품목".equals(first)) {
                for (Cell cell : row) {
                    if ("단가".equals(label(cell, formatter))) {
                        priceColumn = cell.getColumnIndex();
                    }
                }
            } else if (priceColumn >= 0) {
                Cell cell = row.getCell(priceColumn);
                if (cell != null && (cell.getCellType() == CellType.NUMERIC
                        || cell.getCellType() == CellType.FORMULA)) {
                    // 판매가 없는 품목에 원본 거래처의 단가가 남지 않도록 합니다.
                    cell.setBlank();
                }
            }
        }
    }

    private static String label(Cell cell, DataFormatter formatter) {
        return cell == null ? "" : formatter.formatCellValue(cell).replaceAll("\\s+", "");
    }
}
