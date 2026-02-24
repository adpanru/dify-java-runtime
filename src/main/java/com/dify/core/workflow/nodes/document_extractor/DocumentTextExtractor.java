package com.dify.core.workflow.nodes.document_extractor;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Extracts plain text from document bytes by mime type or extension.
 * Supports: text/plain, application/pdf, docx, xlsx, csv.
 */
public class DocumentTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(DocumentTextExtractor.class);

    public String extract(byte[] content, String mimeType, String extension) {
        if (content == null || content.length == 0) return "";
        String ext = extension != null ? extension.toLowerCase(Locale.ROOT) : "";
        String mime = mimeType != null ? mimeType.toLowerCase(Locale.ROOT) : "";

        try {
            if (isPlainText(mime, ext)) {
                return extractPlainText(content);
            }
            if (isPdf(mime, ext)) {
                return extractPdf(content);
            }
            if (isDocx(mime, ext)) {
                return extractDocx(content);
            }
            if (isCsv(mime, ext)) {
                return extractCsv(content);
            }
            if (isExcel(mime, ext)) {
                return extractExcel(content);
            }
            // fallback: try as UTF-8 text
            return extractPlainText(content);
        } catch (Exception e) {
            log.warn("Text extraction failed (mime={}, ext={}): {}", mime, ext, e.getMessage());
            return "";
        }
    }

    private static boolean isPlainText(String mime, String ext) {
        return "text/plain".equals(mime) || "text/html".equals(mime) || "text/markdown".equals(mime)
            || "text/xml".equals(mime) || ".txt".equals(ext) || ".md".equals(ext) || ".html".equals(ext) || ".xml".equals(ext);
    }

    private static boolean isPdf(String mime, String ext) {
        return "application/pdf".equals(mime) || ".pdf".equals(ext);
    }

    private static boolean isDocx(String mime, String ext) {
        return "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(mime) || ".docx".equals(ext);
    }

    private static boolean isCsv(String mime, String ext) {
        return "text/csv".equals(mime) || ".csv".equals(ext);
    }

    private static boolean isExcel(String mime, String ext) {
        return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".equals(mime)
            || "application/vnd.ms-excel".equals(mime) || ".xlsx".equals(ext) || ".xls".equals(ext);
    }

    private static String extractPlainText(byte[] content) {
        Charset cs = StandardCharsets.UTF_8;
        try {
            return new String(content, cs);
        } catch (Exception e) {
            return new String(content, StandardCharsets.ISO_8859_1);
        }
    }

    private String extractPdf(byte[] content) throws IOException {
        try (PDDocument doc = Loader.loadPDF(content)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(doc);
        }
    }

    private String extractDocx(byte[] content) throws IOException {
        List<String> parts = new ArrayList<>();
        try (ByteArrayInputStream in = new ByteArrayInputStream(content);
             XWPFDocument doc = new XWPFDocument(in)) {
            for (XWPFParagraph p : doc.getParagraphs()) {
                String t = p.getText();
                if (t != null && !t.isBlank()) parts.add(t);
            }
            for (XWPFTable table : doc.getTables()) {
                StringBuilder row = new StringBuilder();
                for (var r : table.getRows()) {
                    row.setLength(0);
                    for (var c : r.getTableCells()) row.append(c.getText()).append("\t");
                    if (row.length() > 0) parts.add(row.toString().trim());
                }
            }
        }
        return String.join("\n", parts);
    }

    private String extractCsv(byte[] content) {
        String raw = extractPlainText(content);
        String[] lines = raw.split("[\r\n]+");
        if (lines.length == 0) return "";
        StringBuilder md = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String[] cells = parseCsvLine(lines[i]);
            md.append("| ").append(String.join(" | ", cells)).append(" |\n");
            if (i == 0 && cells.length > 0) {
                md.append("| ").append(String.join(" | ", java.util.Collections.nCopies(cells.length, "---"))).append(" |\n");
            }
        }
        return md.toString();
    }

    private static String[] parseCsvLine(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if ((c == ',' && !inQuotes) || (c == '\n' && !inQuotes)) {
                out.add(cur.toString().replace("\n", " ").trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString().replace("\n", " ").trim());
        return out.toArray(new String[0]);
    }

    private String extractExcel(byte[] content) throws IOException {
        List<String> sheets = new ArrayList<>();
        try (ByteArrayInputStream in = new ByteArrayInputStream(content);
             Workbook wb = new XSSFWorkbook(in)) {
            for (Sheet sheet : wb) {
                StringBuilder table = new StringBuilder();
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (Cell cell : row) {
                        cells.add(getCellString(cell));
                    }
                    if (!cells.isEmpty()) {
                        table.append("| ").append(String.join(" | ", cells)).append(" |\n");
                    }
                }
                if (table.length() > 0) sheets.add(table.toString());
            }
        }
        return String.join("\n\n", sheets);
    }

    private static String getCellString(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> CellValueHelper.formatNumeric(cell);
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> cell.getCellFormula();
            default -> "";
        };
    }

    /** Avoid dependency on DateUtil in simple case */
    private static class CellValueHelper {
        static String formatNumeric(Cell cell) {
            double v = cell.getNumericCellValue();
            if (v == (long) v) return String.valueOf((long) v);
            return String.valueOf(v);
        }
    }
}
