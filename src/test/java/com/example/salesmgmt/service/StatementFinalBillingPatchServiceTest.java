package com.example.salesmgmt.service;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatementFinalBillingPatchServiceTest {

    @Test
    void removesBackgroundFillsFromEveryVendorWhilePreservingOtherFormatting() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var colored = workbook.createCellStyle();
            colored.setFillForegroundColor(IndexedColors.ORANGE.getIndex());
            colored.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            colored.setBorderBottom(BorderStyle.THIN);
            colored.setDataFormat(workbook.createDataFormat().getFormat("#,##0"));

            var otherColor = workbook.createCellStyle();
            otherColor.setFillForegroundColor(IndexedColors.GREEN.getIndex());
            otherColor.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            for (String vendor : new String[]{"선산식자재마트", "VIP마트"}) {
                var sheet = workbook.createSheet(vendor);
                var row = sheet.createRow(0);
                row.createCell(0).setCellValue(190000);
                row.getCell(0).setCellStyle(colored);
                row.createCell(1).setCellFormula("A1*2");
                row.getCell(1).setCellStyle(otherColor);
                row.createCell(2).setCellStyle(colored);
                sheet.setDefaultColumnStyle(3, otherColor);
                sheet.addMergedRegion(new CellRangeAddress(1, 1, 0, 1));
            }

            int originalStyleCount = workbook.getNumCellStyles();
            StatementFinalBillingPatchService.removeStatementBackgroundFills(workbook);
            assertEquals(originalStyleCount, workbook.getNumCellStyles());
            workbook.write(output);

            try (XSSFWorkbook reopened = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
                for (int i = 0; i < reopened.getNumCellStyles(); i++) {
                    assertEquals(FillPatternType.NO_FILL, reopened.getCellStyleAt(i).getFillPattern());
                }
                for (int i = 0; i < reopened.getNumberOfSheets(); i++) {
                    var sheet = reopened.getSheetAt(i);
                    var row = sheet.getRow(0);
                    assertEquals(190000d, row.getCell(0).getNumericCellValue());
                    assertEquals(BorderStyle.THIN, row.getCell(0).getCellStyle().getBorderBottom());
                    assertEquals("#,##0", row.getCell(0).getCellStyle().getDataFormatString());
                    assertEquals("A1*2", row.getCell(1).getCellFormula());
                    assertEquals(FillPatternType.NO_FILL, row.getCell(2).getCellStyle().getFillPattern());
                    assertEquals(FillPatternType.NO_FILL, sheet.getColumnStyle(3).getFillPattern());
                    assertEquals(1, sheet.getNumMergedRegions());
                }
            }
        }
    }

    @Test
    void templateContainsDetectableFinalBillingCell() throws Exception {
        ClassPathResource resource = new ClassPathResource("template.xlsx");

        int detected = 0;
        try (
                InputStream input = resource.getInputStream();
                XSSFWorkbook workbook = new XSSFWorkbook(input)
        ) {
            for (int index = 0; index < workbook.getNumberOfSheets(); index++) {
                if (StatementFinalBillingPatchService.writeFinalBillingAmount(
                        workbook.getSheetAt(index),
                        new BigDecimal("123456")
                )) {
                    detected++;
                }
            }
        }

        assertTrue(
                detected > 0,
                "template.xlsx에서 '최종 청구금액' 셀을 찾지 못했습니다."
        );
    }
    @Test
    void patchesMonthlyTotalAndFinalBillingValueBelowMergedLabel() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet("VIP마트");

            var monthlyRow = sheet.createRow(4);
            monthlyRow.createCell(0).setCellValue("회수통 금액을 차감한\n이달 합계금");
            monthlyRow.createCell(4).setCellValue(1_997_000);
            sheet.addMergedRegion(new CellRangeAddress(4, 4, 0, 3));

            var finalLabelRow = sheet.createRow(6);
            finalLabelRow.createCell(4).setCellValue("최종 청구금액");
            sheet.addMergedRegion(new CellRangeAddress(6, 6, 4, 7));

            var finalAmountRow = sheet.createRow(7);
            finalAmountRow.createCell(4).setCellFormula("SUM(A1:A4)");
            sheet.addMergedRegion(new CellRangeAddress(7, 7, 4, 7));

            assertTrue(StatementFinalBillingPatchService.writeFinalBillingAmount(
                    sheet, new BigDecimal("1851000")
            ));

            assertEquals(1_851_000d, monthlyRow.getCell(4).getNumericCellValue());
            assertEquals(CellType.NUMERIC, finalAmountRow.getCell(4).getCellType());
            assertEquals(1_851_000d, finalAmountRow.getCell(4).getNumericCellValue());
            assertNull(finalLabelRow.getCell(8),
                    "청구금액은 제목 옆에 새로 쓰지 않고 실제 표시 셀을 고쳐야 합니다.");
        }
    }

    @Test
    void stillSupportsFinalBillingValueOnSameRow() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet("기존양식");
            var row = sheet.createRow(2);
            row.createCell(0).setCellValue("최종청구금액");
            row.createCell(3).setCellValue(1_997_000);
            sheet.addMergedRegion(new CellRangeAddress(2, 2, 0, 2));

            assertTrue(StatementFinalBillingPatchService.writeFinalBillingAmount(
                    sheet, new BigDecimal("1851000")
            ));
            assertEquals(1_851_000d, row.getCell(3).getNumericCellValue());
        }
    }

    @Test
    void updatesProductTotalsUsingActualOrderAmountInsteadOfTemplateUnitPrice() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet("VIP마트");

            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("콩나물품목");
            header.createCell(1).setCellValue("수량");
            header.createCell(2).setCellValue("단가");
            header.createCell(3).setCellValue("금액");

            var general = sheet.createRow(1);
            general.createCell(0).setCellValue("일반콩나물");
            general.createCell(1).setCellValue(39);
            general.createCell(2).setCellValue(13000);
            general.createCell(3).setCellFormula("B2*C2");

            var returnLabel = sheet.createRow(2);
            returnLabel.createCell(0).setCellValue("회수통 현황");
            var returnRow = sheet.createRow(3);
            returnRow.createCell(1).setCellValue(65);
            returnRow.createCell(2).setCellValue(3000);
            returnRow.createCell(3).setCellFormula("B4*C4");
            sheet.createRow(4).createCell(0).setCellValue("날짜");

            assertTrue(StatementFinalBillingPatchService.writeItemSummaryValues(
                    sheet,
                    Map.of("일반콩나물", new BigDecimal("39"), "회수통", new BigDecimal("65")),
                    Map.of("일반콩나물", new BigDecimal("450000"), "회수통", new BigDecimal("-195000"))
            ));
            assertEquals(CellType.NUMERIC, general.getCell(3).getCellType());
            assertEquals(450_000d, general.getCell(3).getNumericCellValue());
            assertEquals(450_000d / 39, general.getCell(2).getNumericCellValue(), 0.01);
            assertEquals(195_000d, returnRow.getCell(3).getNumericCellValue());
            assertEquals(3000d, returnRow.getCell(2).getNumericCellValue());
        }
    }

    @Test
    void writesMergedSunsanLayoutAndAllTotalsWithoutExcelRecalculation() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet("선산식자재마트");
            var header = sheet.createRow(4);
            header.createCell(0).setCellValue("콩나물품목");
            header.createCell(2).setCellValue("수량");
            header.createCell(3).setCellValue("단가");
            header.createCell(4).setCellValue("금액");
            sheet.addMergedRegion(new CellRangeAddress(4, 5, 0, 1));
            var general = sheet.createRow(8);
            general.createCell(0).setCellValue("일반콩나물");
            general.createCell(2).setCellFormula("SUM(D29:D59)");
            general.createCell(3).setCellValue(13000);
            general.createCell(4).setCellFormula("C9*D9");
            var returnHeader = sheet.createRow(18);
            returnHeader.createCell(0).setCellValue("회수통현황");
            returnHeader.createCell(2).setCellValue("수량");
            sheet.addMergedRegion(new CellRangeAddress(18, 21, 0, 1));
            sheet.addMergedRegion(new CellRangeAddress(18, 19, 2, 2));
            var returns = sheet.createRow(20);
            returns.createCell(2).setCellFormula("SUM(F29:F59)");
            returns.createCell(3).setCellValue(3000);
            returns.createCell(4).setCellFormula("C21*D21");
            var net = sheet.createRow(22);
            net.createCell(3).setCellFormula("E9-E21");
            sheet.addMergedRegion(new CellRangeAddress(22, 25, 3, 5));
            var label = sheet.createRow(24);
            label.createCell(0).setCellValue("이달 합계금");
            sheet.addMergedRegion(new CellRangeAddress(24, 25, 0, 2));
            var daily = sheet.createRow(27);
            daily.createCell(0).setCellValue("날짜");
            daily.createCell(3).setCellValue("일반콩나물");
            daily.createCell(5).setCellValue("회수통");
            daily.createCell(11).setCellValue("합계");
            var total = sheet.createRow(59);
            total.createCell(0).setCellValue("합계");
            total.createCell(3).setCellFormula("SUM(D29:D59)");
            total.createCell(5).setCellFormula("SUM(F29:F59)");
            total.createCell(11).setCellFormula("SUM(L29:L59)");

            assertTrue(StatementFinalBillingPatchService.writeItemSummaryValues(
                    sheet, Map.of("일반콩나물", new BigDecimal("64"), "회수통", new BigDecimal("84")),
                    Map.of("일반콩나물", new BigDecimal("832000"), "회수통", new BigDecimal("-252000"))
            ));
            StatementFinalBillingPatchService.writeFinalBillingAmount(sheet, new BigDecimal("580000"));
            assertEquals(64d, general.getCell(2).getNumericCellValue());
            assertEquals(832000d, general.getCell(4).getNumericCellValue());
            assertEquals(84d, returns.getCell(2).getNumericCellValue());
            assertEquals(252000d, returns.getCell(4).getNumericCellValue());
            assertEquals(580000d, net.getCell(3).getNumericCellValue());
            assertEquals(CellType.NUMERIC, total.getCell(11).getCellType());
            assertEquals(64d, total.getCell(3).getNumericCellValue());
            assertEquals(84d, total.getCell(5).getNumericCellValue());
            assertEquals(580000d, total.getCell(11).getNumericCellValue());
        }
    }

    @Test
    void finalBillingUsesExportedDailyAmountsRatherThanDatabaseTotal() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet("선산식자재마트");
            var monthly = sheet.createRow(13);
            monthly.createCell(6).setCellValue("이달 합계금");
            monthly.createCell(8).setCellValue(703000);
            var label = sheet.createRow(20);
            label.createCell(6).setCellValue("최종청구금액");
            sheet.addMergedRegion(new CellRangeAddress(20, 21, 6, 11));
            var billing = sheet.createRow(22);
            billing.createCell(6).setCellValue(703000);
            sheet.addMergedRegion(new CellRangeAddress(22, 25, 6, 11));

            var header = sheet.createRow(27);
            header.createCell(0).setCellValue("날짜");
            header.createCell(3).setCellValue("일반콩나물");
            header.createCell(11).setCellValue("합계");
            sheet.createRow(28).createCell(11).setCellValue(196000);
            sheet.createRow(37).createCell(11).setCellValue(109000);
            sheet.createRow(44).createCell(11).setCellFormula("202000");
            sheet.createRow(50).createCell(11).setCellValue(190000);
            var totalRow = sheet.createRow(59);
            totalRow.createCell(0).setCellValue("합계");
            totalRow.createCell(11).setCellValue(703000);

            BigDecimal total = StatementFinalBillingPatchService.writeDailyAmountTotal(sheet);
            assertEquals(697000d, total.doubleValue());
            assertTrue(StatementFinalBillingPatchService.writeFinalBillingAmount(sheet, total));
            assertEquals(697000d, totalRow.getCell(11).getNumericCellValue());
            assertEquals(697000d, monthly.getCell(8).getNumericCellValue());
            assertEquals(697000d, billing.getCell(6).getNumericCellValue());
        }
    }
}
