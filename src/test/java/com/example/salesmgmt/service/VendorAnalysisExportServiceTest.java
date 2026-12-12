package com.example.salesmgmt.service;

import com.example.salesmgmt.entity.*;
import com.example.salesmgmt.repository.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class VendorAnalysisExportServiceTest {
    @Autowired VendorAnalysisExportService service;
    @Autowired VendorRepository vendors;
    @Autowired VendorHistoricalMonthlySpendRepository history;
    @Autowired SalesOrderRepository orders;
    @Autowired SalesItemRepository items;

    @Test void exportsHistoryAndRealOrdersWithoutDoubleCountingAndKeepsUnknownBlank() throws Exception {
        var v = vendors.save(new VendorEntity("AI-export-test", "AI-export-test", true));
        history.save(new VendorHistoricalMonthlySpendEntity(v, LocalDate.of(2026,6,1), new BigDecimal("1000")));
        history.save(new VendorHistoricalMonthlySpendEntity(v, LocalDate.of(2026,7,1), new BigDecimal("9999")));
        var order = orders.save(new SalesOrderEntity("ai-export-order", LocalDate.of(2026,7,1), v,null,null,null,"test",1));
        items.save(new SalesItemEntity(order,"콩나물",BigDecimal.valueOf(2),new BigDecimal("750")));
        items.save(new SalesItemEntity(order,"숙주",BigDecimal.ONE,null));
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(service.export()))) {
            var trend = book.getSheet("02_거래처월별추이");
            boolean june = false, july = false;
            for (var row : trend) {
                if (row.getRowNum()==0 || !v.getId().toString().equals(row.getCell(0).getStringCellValue())) continue;
                String month = row.getCell(2).getStringCellValue();
                if ("2026-06".equals(month)) {
                    june=true;
                    assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(1000d);
                }
                if ("2026-07".equals(month)) {
                    july=true;
                    assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(1500d);
                    assertThat(row.getCell(7).getNumericCellValue()).isEqualTo(0.5d);
                    assertThat(row.getCell(12).getNumericCellValue()).isEqualTo(9999d);
                    assertThat(row.getCell(16).getNumericCellValue()).isEqualTo(1d);
                }
            }
            assertThat(june && july).isTrue();
            var raw = book.getSheet("05_판매원본");
            boolean missing=false;
            for (var row : raw) {
                if (row.getRowNum()==0 || !v.getId().toString().equals(row.getCell(3).getStringCellValue())) continue;
                if ("숙주".equals(row.getCell(7).getStringCellValue())) {
                    missing=true;
                    assertThat(row.getCell(9)).isNull();
                    assertThat(row.getCell(10)).isNull();
                    assertThat(row.getCell(13).getBooleanCellValue()).isTrue();
                }
            }
            assertThat(missing).isTrue();
        }
    }

    @Test void growthUsesSignedPayableDirectionAndDoesNotInventZeroBaseline() {
        assertThat(VendorAnalysisExportService.growth(new BigDecimal("-150"),new BigDecimal("-100"),true)).isEqualByComparingTo("0.5");
        assertThat(VendorAnalysisExportService.growth(BigDecimal.ONE,BigDecimal.ZERO,false)).isNull();
    }
}
