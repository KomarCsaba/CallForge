package com.callforge.lead;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImportParsingTest {

    @Test
    void parsesSemicolonCsvWithBomAndQuotes() throws Exception {
        String csv = "﻿Cégnév;Telefonszám;Város\n\"Alfa; Kft.\";06 30 123 4567;Budapest\n\n;;\nBeta Bt.;+3612345678;Győr\n";
        TabularData data = TabularData.parse("lista.csv", new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertThat(data.headers()).containsExactly("Cégnév", "Telefonszám", "Város");
        assertThat(data.rows()).hasSize(2);
        assertThat(data.rows().getFirst().getFirst()).isEqualTo("Alfa; Kft.");
    }

    @Test
    void parsesPastedSpreadsheetText() throws Exception {
        TabularData data = TabularData.parseText("Company name\tPhone\nAcme\t+14155552671\n");
        assertThat(data.rows()).containsExactly(List.of("Acme", "+14155552671"));
    }

    @Test
    void parsesXlsx() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            var sheet = wb.createSheet();
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("Cégnév");
            header.createCell(1).setCellValue("Telefon");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("Gamma Kft.");
            row.createCell(1).setCellValue(36301234567d); // numbers typed into Excel arrive as numeric cells
            wb.write(out);
        }
        TabularData data = TabularData.parse("lista.xlsx", new ByteArrayInputStream(out.toByteArray()));
        assertThat(data.rows()).containsExactly(List.of("Gamma Kft.", "36301234567"));
    }

    @Test
    void suggestsMappingFromHungarianAndEnglishHeaders() {
        var mapping = LeadImporter.suggestMapping(List.of("Cégnév", "Telefonszám", "Honlap", "Település", "E-mail"));
        assertThat(mapping).containsEntry(ImportField.COMPANY_NAME, 0).containsEntry(ImportField.PHONE, 1)
                .containsEntry(ImportField.WEBSITE, 2).containsEntry(ImportField.CITY, 3)
                .containsEntry(ImportField.EMAIL, 4);
        assertThat(LeadImporter.suggestMapping(List.of("Company name", "Phone number")))
                .containsEntry(ImportField.COMPANY_NAME, 0).containsEntry(ImportField.PHONE, 1);
    }

    @Test
    void parsesAmountsWithLocalSeparators() {
        assertThat(LeadImporter.parseAmount("250 000 Ft")).isEqualByComparingTo("250000");
        assertThat(LeadImporter.parseAmount("250.000")).isEqualByComparingTo("250000");
        assertThat(LeadImporter.parseAmount("1,250,000")).isEqualByComparingTo("1250000");
        assertThat(LeadImporter.parseAmount("99,90")).isEqualByComparingTo(new BigDecimal("99.90"));
        assertThat(LeadImporter.parseAmount("n/a")).isNull();
    }
}
