package com.percy.cursos.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.ReportData;
import com.percy.cursos.service.ReportExportService;
import com.percy.cursos.service.ReportPeriod;
import com.percy.cursos.service.ReportService;
import com.percy.cursos.service.ReportType;

@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize("hasRole('ADMIN')")
public class ReportExportController {
    private static final MediaType EXCEL = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ReportService reports;
    private final ReportExportService exports;

    public ReportExportController(ReportService reports, ReportExportService exports) {
        this.reports = reports;
        this.exports = exports;
    }

    @GetMapping("/{type}.xlsx")
    public ResponseEntity<byte[]> workbook(@PathVariable String type, @RequestParam String from, @RequestParam String to,
            @RequestParam(required = false) Integer cashRegisterId) {
        ReportData report = reports.generate(ReportType.fromKey(type), ReportPeriod.parse(from, to), cashRegisterId);
        return attachment(type, "xlsx", EXCEL, report, exports.workbook(report));
    }

    @GetMapping("/{type}.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String type, @RequestParam String from, @RequestParam String to,
            @RequestParam(required = false) Integer cashRegisterId) {
        ReportData report = reports.generate(ReportType.fromKey(type), ReportPeriod.parse(from, to), cashRegisterId);
        return attachment(type, "pdf", MediaType.APPLICATION_PDF, report, exports.pdf(report));
    }

    private ResponseEntity<byte[]> attachment(String type, String extension, MediaType mediaType, ReportData report, byte[] body) {
        String filename = "jaranabar-" + type + "-" + report.from().toLocalDate() + "." + extension;
        return ResponseEntity.ok()
                .contentType(mediaType)
                .contentLength(body.length)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(body);
    }
}
