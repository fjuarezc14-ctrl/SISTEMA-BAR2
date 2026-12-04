package com.percy.cursos.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ReportData(
        String title,
        LocalDateTime from,
        LocalDateTime to,
        String cashRegister,
        LocalDateTime generatedAt,
        List<String> notes,
        List<Metric> metrics,
        List<Section> sections) {

    public enum Format { TEXT, NUMBER, DECIMAL, MONEY, PERCENT }

    public record Column(String label, Format format) {}

    public record Metric(Column column, Object value) {}

    public record Section(String title, List<Column> columns, List<List<Object>> rows) {}
}
