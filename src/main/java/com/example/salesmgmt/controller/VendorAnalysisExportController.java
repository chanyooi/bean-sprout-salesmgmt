package com.example.salesmgmt.controller;

import com.example.salesmgmt.service.VendorAnalysisExportService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;

@Controller
public class VendorAnalysisExportController {
    private final VendorAnalysisExportService service;

    public VendorAnalysisExportController(VendorAnalysisExportService service) {
        this.service = service;
    }

    // /admin/** is protected by the existing ROLE_ADMIN security rule.
    @GetMapping("/admin/vendor-analysis/export")
    public ResponseEntity<byte[]> export() throws IOException {
        byte[] workbook = service.export();
        String filename = "송천_AI분석_전체데이터_" + LocalDate.now(ZoneId.of("Asia/Seoul")) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(workbook);
    }
}
