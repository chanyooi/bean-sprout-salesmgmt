package com.example.salesmgmt.service;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WonhoStatementTemplateTest {

    @Test
    void replacesOnlyWonhoWithStandardLayoutAndClearsSourcePrices() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet wonho = workbook.createSheet("원호노점");
            wonho.createRow(0).createCell(0).setCellValue("기존 양식");
            XSSFSheet standard = workbook.createSheet("VIP마트");
            standard.createRow(0).createCell(0).setCellValue("VIP마트 거래명세서");
            standard.addMergedRegion(new CellRangeAddress(0, 0, 0, 3));
            standard.setColumnWidth(0, 5000);
            var header = standard.createRow(3);
            header.createCell(0).setCellValue("콩나물품목");
            header.createCell(1).setCellValue("수량");
            header.createCell(2).setCellValue("단가");
            header.createCell(3).setCellValue("금액");
            var product = standard.createRow(4);
            product.createCell(0).setCellValue("일반콩나물");
            product.createCell(2).setCellValue(1200);
            var dates = standard.createRow(8);
            dates.createCell(0).setCellValue("날짜");
            dates.createCell(1).setCellValue("일반콩나물");

            XSSFSheet replacement = WonhoStatementTemplate.apply(workbook, wonho);
            assertSame(replacement, workbook.getSheetAt(0));
            assertEquals("원호노점 거래명세서", replacement.getRow(0).getCell(0).getStringCellValue());
            assertEquals(standard.getColumnWidth(0), replacement.getColumnWidth(0));
            assertEquals(1, replacement.getNumMergedRegions());
            assertEquals(CellType.BLANK, replacement.getRow(4).getCell(2).getCellType());
            assertEquals(1200d, standard.getRow(4).getCell(2).getNumericCellValue());
            assertSame(standard, WonhoStatementTemplate.apply(workbook, standard));
            assertEquals(2, workbook.getNumberOfSheets());
        }
    }

    @Test
    void keepsExistingSheetWhenNoStandardLayoutIsAvailable() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet wonho = workbook.createSheet("원호노점");
            assertSame(wonho, WonhoStatementTemplate.apply(workbook, wonho));
        }
    }
}
