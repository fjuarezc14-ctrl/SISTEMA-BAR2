package com.percy.cursos.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.percy.cursos.dto.ReportData;
import com.percy.cursos.dto.ReportData.Column;
import com.percy.cursos.dto.ReportData.Format;
import com.percy.cursos.dto.ReportData.Section;
import com.percy.cursos.exception.StorageException;
import com.percy.cursos.model.BusinessProfile;
import com.percy.cursos.repository.BusinessProfileRepository;

@Service
public class ReportExportService {
    private static final Logger log = LoggerFactory.getLogger(ReportExportService.class);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Locale REPORT_LOCALE = Locale.forLanguageTag("es-PE");
    private static final Color INK = new Color(38, 41, 49);
    private static final Color PALE = new Color(246, 243, 238);
    private static final Color TOTAL_BG = new Color(230, 236, 245);

    private final BusinessProfileRepository businessProfiles;

    public ReportExportService() {
        this(null);
    }

    @Autowired
    public ReportExportService(BusinessProfileRepository businessProfiles) {
        this.businessProfiles = businessProfiles;
    }

    private String businessHeader() {
        if (businessProfiles == null) return "TAITA DISCO / VT VALETEC";
        return businessProfiles.findById(BusinessProfile.SINGLETON_ID)
                .map(BusinessProfile::getBusinessName)
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .orElse("TAITA DISCO / VT VALETEC");
    }

    public byte[] workbook(ReportData data) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CellStyle header = workbook.createCellStyle();
            var headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            header.setFont(headerFont);
            header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setWrapText(true);
            Map<Format, CellStyle> styles = workbookStyles(workbook, false);
            Map<Format, CellStyle> totalStyles = workbookStyles(workbook, true);
            String brand = businessHeader();

            Sheet summary = workbook.createSheet("Resumen");
            summary.createRow(0).createCell(0).setCellValue(brand);
            summary.createRow(1).createCell(0).setCellValue(data.title());
            summary.createRow(2).createCell(0).setCellValue(periodLabel(data));
            summary.createRow(3).createCell(0).setCellValue("Emisión: " + DATE_TIME.format(data.generatedAt()));
            int nextRow = 5;
            for (var metric : data.metrics()) {
                var row = summary.createRow(nextRow++);
                row.createCell(0).setCellValue(metric.column().label());
                writeCell(row.createCell(1), metric.value(), metric.column().format(), styles);
            }
            for (String note : data.notes()) {
                var row = summary.createRow(nextRow++);
                Cell cell = row.createCell(0);
                cell.setCellStyle(styles.get(Format.TEXT));
                cell.setCellValue(note);
                row.setHeightInPoints(38);
            }
            summary.setColumnWidth(0, 70 * 256);
            summary.setColumnWidth(1, 18 * 256);

            for (Section section : data.sections()) {
                writeSheet(workbook.createSheet(section.title()), section, header, styles, totalStyles);
            }
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException | RuntimeException exception) {
            log.error("event=report_export_failed format=xlsx report={}", data.title(), exception);
            throw new StorageException("No se pudo generar el reporte Excel", exception);
        }
    }

    public byte[] pdf(ReportData data) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Font title = new Font(Font.HELVETICA, 18, Font.BOLD, INK);
        Font heading = new Font(Font.HELVETICA, 12, Font.BOLD, INK);
        Font body = new Font(Font.HELVETICA, 9, Font.NORMAL, INK);
        Font bodyBold = new Font(Font.HELVETICA, 9, Font.BOLD, INK);
        Font tableHeader = new Font(Font.HELVETICA, 9, Font.BOLD, Color.WHITE);
        String brand = businessHeader();
        try (Document document = new Document(PageSize.A4.rotate(), 36, 36, 34, 34)) {
            PdfWriter.getInstance(document, output);
            document.addTitle(data.title());
            document.addAuthor(brand);
            document.open();
            document.add(new Paragraph(brand, heading));
            document.add(new Paragraph(data.title(), title));
            document.add(new Paragraph(periodLabel(data), body));
            document.add(new Paragraph("Emisión: " + DATE_TIME.format(data.generatedAt()), body));

            PdfPTable metrics = new PdfPTable(2);
            metrics.setWidthPercentage(100);
            metrics.setSpacingBefore(12);
            metrics.setSpacingAfter(8);
            metrics.addCell(pdfCell("Indicador", tableHeader, INK, false));
            metrics.addCell(pdfCell("Total", tableHeader, INK, true));
            for (var metric : data.metrics()) {
                metrics.addCell(pdfCell(metric.column().label(), body, PALE, false));
                metrics.addCell(pdfCell(display(metric.value(), metric.column().format()), body, PALE, true));
            }
            document.add(metrics);
            for (String note : data.notes()) document.add(new Paragraph(note, body));
            for (Section section : data.sections()) {
                writePdfSection(document, section, heading, body, bodyBold, tableHeader);
            }
        } catch (RuntimeException exception) {
            log.error("event=report_export_failed format=pdf report={}", data.title(), exception);
            throw new StorageException("No se pudo generar el reporte PDF", exception);
        }
        return output.toByteArray();
    }

    private Map<Format, CellStyle> workbookStyles(XSSFWorkbook workbook, boolean bold) {
        Map<Format, CellStyle> styles = new EnumMap<>(Format.class);
        var formats = workbook.createDataFormat();
        var boldFont = bold ? workbook.createFont() : null;
        if (boldFont != null) boldFont.setBold(true);
        for (Format format : Format.values()) {
            CellStyle style = workbook.createCellStyle();
            if (boldFont != null) {
                style.setFont(boldFont);
                style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
                style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            if (format == Format.TEXT) style.setWrapText(true);
            else style.setDataFormat(formats.getFormat(switch (format) {
                case MONEY -> "\"S/ \"#,##0.00";
                case PERCENT -> "0.00%";
                case DECIMAL -> "#,##0.00";
                default -> "#,##0";
            }));
            styles.put(format, style);
        }
        return styles;
    }

    private static boolean isTotalRow(List<Object> row) {
        return !row.isEmpty() && "TOTAL GENERAL".equals(row.get(0));
    }

    private void writeSheet(Sheet sheet, Section section, CellStyle header,
            Map<Format, CellStyle> styles, Map<Format, CellStyle> totalStyles) {
        int[] widths = new int[section.columns().size()];
        var labels = sheet.createRow(0);
        for (int column = 0; column < widths.length; column++) {
            String label = section.columns().get(column).label();
            Cell cell = labels.createCell(column);
            cell.setCellValue(label);
            cell.setCellStyle(header);
            widths[column] = label.length();
        }
        int rowNumber = 1;
        for (List<Object> values : section.rows()) {
            var row = sheet.createRow(rowNumber++);
            Map<Format, CellStyle> rowStyles = isTotalRow(values) ? totalStyles : styles;
            for (int column = 0; column < widths.length; column++) {
                Object value = values.get(column);
                Format format = section.columns().get(column).format();
                writeCell(row.createCell(column), value, format, rowStyles);
                widths[column] = Math.max(widths[column], display(value, format).length());
            }
        }
        // Ajusta las columnas a los datos sin depender de fuentes del sistema dentro de Docker.
        for (int column = 0; column < widths.length; column++) {
            sheet.setColumnWidth(column, Math.min(54, Math.max(12, widths[column] + 3)) * 256);
        }
        sheet.createFreezePane(0, 1);
    }

    private void writeCell(Cell cell, Object value, Format format, Map<Format, CellStyle> styles) {
        cell.setCellStyle(styles.get(format));
        if (value instanceof Number number && format != Format.TEXT) {
            double numeric = number.doubleValue();
            cell.setCellValue(format == Format.PERCENT ? numeric / 100 : numeric);
        } else if (value != null) {
            cell.setCellValue(value.toString());
        }
    }

    private void writePdfSection(Document document, Section section, Font heading, Font body, Font bodyBold, Font header) {
        var label = new Paragraph(section.title(), heading);
        label.setSpacingBefore(12);
        document.add(label);
        if (section.rows().isEmpty()) {
            document.add(new Paragraph("Sin registros para este rango.", body));
            return;
        }
        PdfPTable table = new PdfPTable(section.columns().size());
        table.setWidthPercentage(100);
        table.setSpacingBefore(5);
        table.setHeaderRows(1);
        for (Column column : section.columns()) {
            table.addCell(pdfCell(column.label(), header, INK, column.format() != Format.TEXT));
        }
        for (int rowIndex = 0; rowIndex < section.rows().size(); rowIndex++) {
            List<Object> row = section.rows().get(rowIndex);
            boolean totalRow = isTotalRow(row);
            Color bg = totalRow ? TOTAL_BG : (rowIndex % 2 == 0 ? Color.WHITE : PALE);
            Font font = totalRow ? bodyBold : body;
            for (int column = 0; column < row.size(); column++) {
                Format format = section.columns().get(column).format();
                table.addCell(pdfCell(display(row.get(column), format), font, bg, format != Format.TEXT));
            }
        }
        document.add(table);
    }

    private PdfPCell pdfCell(String value, Font font, Color background, boolean numeric) {
        PdfPCell cell = new PdfPCell(new Phrase(value, font));
        cell.setBackgroundColor(background);
        cell.setBorderWidth(0);
        cell.setPadding(5);
        if (numeric) cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
        return cell;
    }

    private String periodLabel(ReportData data) {
        return DATE_TIME.format(data.from()) + " a " + DATE_TIME.format(data.to()) + " · " + data.cashRegister();
    }

    private String display(Object value, Format format) {
        if (value == null) return "—";
        if (!(value instanceof Number number) || format == Format.TEXT) return value.toString();
        NumberFormat formatter = switch (format) {
            case MONEY -> NumberFormat.getCurrencyInstance(REPORT_LOCALE);
            case PERCENT -> NumberFormat.getPercentInstance(REPORT_LOCALE);
            case NUMBER -> NumberFormat.getIntegerInstance(REPORT_LOCALE);
            default -> NumberFormat.getNumberInstance(REPORT_LOCALE);
        };
        formatter.setMaximumFractionDigits(format == Format.NUMBER ? 0 : 2);
        return formatter.format(format == Format.PERCENT ? number.doubleValue() / 100 : number);
    }
}
