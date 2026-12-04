package com.percy.cursos.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.ReportData;
import com.percy.cursos.service.ReportPeriod;
import com.percy.cursos.service.ReportService;
import com.percy.cursos.service.ReportType;

@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize("hasRole('ADMIN')")
public class ReportController {
    private final ReportService reports;

    public ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/{type}")
    public ReportData show(@PathVariable String type, @RequestParam String from, @RequestParam String to,
            @RequestParam(required = false) Integer cashRegisterId) {
        return reports.generate(ReportType.fromKey(type), ReportPeriod.parse(from, to), cashRegisterId);
    }
}
