package com.example.salesmgmt.service;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.time.YearMonth;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class RankedStatementsTest {
    @Test void exportsSortedLinkedStatements() throws Exception {
        for (boolean includeZero : new boolean[]{true, false}) {
            var ranking = new RankedStatements(YearMonth.of(2026, 12), includeZero);
            try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
                var formats = new RankedStatements.IntegerFormats(book);
                var decimal = book.createCellStyle();
                decimal.setDataFormat(book.createDataFormat().getFormat("#,##0.0"));
                for (String name : new String[]{"영", "가", "나'점"}) {
                    int amount = book.getNumberOfSheets() * 100;
                    var sheet = book.createSheet(name);
                    var row = sheet.createRow(0);
                    row.createCell(0).setCellValue(amount);
                    row.getCell(0).setCellStyle(decimal);
                    row.createCell(1).setCellFormula("A1*2");
                    row.createCell(2).setCellValue("120.0");
                    formats.apply(sheet);
                    ranking.add(name, BigDecimal.valueOf(amount));
                }
                ranking.finish(book);
                book.write(out);
                try (var result = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
                    assertEquals(includeZero ? 4 : 3, result.getNumberOfSheets());
                    assertEquals("나'점", result.getSheetName(1));
                    var summary = result.getSheetAt(0);
                    assertEquals(300d, summary.getRow(0).getCell(2).getNumericCellValue());
                    assertEquals("'나''점'!A1", summary.getRow(2).getCell(1).getHyperlink().getAddress());
                    var row = result.getSheetAt(1).getRow(0);
                    assertEquals("#,##0", row.getCell(0).getCellStyle().getDataFormatString());
                    assertEquals("A1*2", row.getCell(1).getCellFormula());
                    assertEquals("120", row.getCell(2).getStringCellValue());
                }
            }
        }
    }
}
