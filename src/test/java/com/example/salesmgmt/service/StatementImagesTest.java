package com.example.salesmgmt.service;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatementImagesTest {
    @Test
    void exportsRankedSheetsWithCalculatedAmountsAndNoInternalNotes() throws Exception {
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            book.createSheet("전체 매출 요약");
            for (var name : List.of("동해", "영원")) {
                var sheet = book.createSheet(name);
                sheet.createRow(0).createCell(0).setCellValue(name);
                sheet.addMergedRegion(CellRangeAddress.valueOf("A1:L2"));
                sheet.createRow(2).createCell(0).setCellValue("날짜");
                var row = sheet.createRow(3);
                row.createCell(0).setCellValue(name.equals("동해") ? 46357 : 46387);
                row.createCell(2).setCellValue(name.equals("동해") ? 70 : 0);
                row.createCell(11).setCellFormula("C4*1900");
                sheet.createRow(4).createCell(0).setCellValue("입금 계좌");
                sheet.createRow(5).createCell(0).setCellValue("담당자");
            }
            book.write(out);
            var pages = StatementImages.fromRanked(out.toByteArray());
            assertEquals(List.of("동해", "영원"), pages.stream().map(StatementImages.Page::name).toList());
            assertEquals(5, pages.getFirst().rows().size());
            assertEquals("12월 01일", pages.getFirst().rows().get(3).getFirst());
            assertEquals("12월 31일", pages.getLast().rows().get(3).getFirst());
            assertEquals("133,000", pages.getFirst().rows().get(3).get(11));
            assertEquals("0", pages.getLast().rows().get(3).get(11));
            assertArrayEquals(new int[]{0, 0, 1, 11}, pages.getFirst().merges().getFirst());
        }
    }
}
