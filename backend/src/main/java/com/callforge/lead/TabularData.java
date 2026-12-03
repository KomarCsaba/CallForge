package com.callforge.lead;

import com.callforge.shared.BadRequestException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A header row plus data rows, parsed from CSV/TSV, XLSX or pasted spreadsheet text. */
record TabularData(List<String> headers, List<List<String>> rows) {

    static final int MAX_ROWS = 20_000;

    static TabularData parse(String filename, InputStream in) throws IOException {
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xlsx")) return parseXlsx(in);
        if (lower.endsWith(".xls")) throw new BadRequestException("Legacy .xls files are not supported, save as .xlsx");
        byte[] bytes = in.readAllBytes();
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '﻿') text = text.substring(1); // Excel UTF-8 BOM
        return parseText(text);
    }

    /** Delimited text; the delimiter is detected from the header line (tab, semicolon or comma). */
    static TabularData parseText(String text) throws IOException {
        if (text == null || text.isBlank()) throw new BadRequestException("The file is empty");
        String firstLine = text.lines().findFirst().orElse("");
        char delimiter = detectDelimiter(firstLine);
        CSVFormat format = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setIgnoreEmptyLines(true)
                .setTrim(true).get();
        List<String> headers = null;
        List<List<String>> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), format)) {
            for (CSVRecord record : parser) {
                List<String> values = new ArrayList<>(record.size());
                record.forEach(values::add);
                if (headers == null) {
                    headers = values;
                } else if (values.stream().anyMatch(v -> !v.isBlank())) {
                    rows.add(values);
                    checkLimit(rows);
                }
            }
        }
        if (headers == null) throw new BadRequestException("The file has no header row");
        return new TabularData(headers, rows);
    }

    private static TabularData parseXlsx(InputStream in) throws IOException {
        DataFormatter formatter = new DataFormatter(Locale.ROOT);
        try (Workbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getSheetAt(0);
            List<String> headers = null;
            List<List<String>> rows = new ArrayList<>();
            for (Row row : sheet) {
                int last = Math.max(row.getLastCellNum(), 0);
                List<String> values = new ArrayList<>(last);
                for (int i = 0; i < last; i++) {
                    Cell cell = row.getCell(i, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                    values.add(cell == null ? "" : formatter.formatCellValue(cell).trim());
                }
                if (headers == null) {
                    if (values.stream().anyMatch(v -> !v.isBlank())) headers = values;
                } else if (values.stream().anyMatch(v -> !v.isBlank())) {
                    rows.add(values);
                    checkLimit(rows);
                }
            }
            if (headers == null) throw new BadRequestException("The spreadsheet has no header row");
            return new TabularData(headers, rows);
        }
    }

    private static void checkLimit(List<?> rows) {
        if (rows.size() > MAX_ROWS) {
            throw new BadRequestException("Too many rows: at most " + MAX_ROWS + " per import");
        }
    }

    private static char detectDelimiter(String line) {
        long tabs = line.chars().filter(c -> c == '\t').count();
        long semis = line.chars().filter(c -> c == ';').count();
        long commas = line.chars().filter(c -> c == ',').count();
        if (tabs >= semis && tabs >= commas && tabs > 0) return '\t';
        return semis > commas ? ';' : ',';
    }

    static String cell(List<String> row, Integer index) {
        if (index == null || index < 0 || index >= row.size()) return null;
        String v = row.get(index);
        return v == null || v.isBlank() ? null : v.trim();
    }
}
