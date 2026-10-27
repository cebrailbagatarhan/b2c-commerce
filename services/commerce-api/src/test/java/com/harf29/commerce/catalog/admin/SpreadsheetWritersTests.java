package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.harf29.commerce.catalog.admin.SpreadsheetWriters.NumberStyle;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.TableWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Pure unit tests (no database): the CSV and XLSX writers behind the SKU export. */
class SpreadsheetWritersTests {

    @Test
    void formulaTriggersAreNeutralisedAndHarmlessTextIsUntouched() {
        for (String dangerous : List.of("=1+1", "+SUM(A1)", "-2+3", "@cmd", "＝1", "＋1", "－1", "＠x", "  =1+1", "\t=1", "\r=1", "\n=1")) {
            assertThat(SpreadsheetWriters.formulaSafe(dangerous)).as(dangerous).startsWith("'");
        }
        for (String fine : List.of("0012345", "8690001234567", "Normal ürün", "A=B", "x-1", "", "Ürün (kutu)")) {
            assertThat(SpreadsheetWriters.formulaSafe(fine)).as(fine).isEqualTo(fine);
        }
        assertThat(SpreadsheetWriters.formulaSafe(null)).isNull();
    }

    @Test
    void csvIsBomPrefixedQuotedSemicolonSeparatedAndKeepsLeadingZeros() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TableWriter writer = SpreadsheetWriters.csv(bytes)) {
            writer.header(List.of("SKU", "Barkod", "Fiyat (TRY)", "Not"));
            writer.row(Arrays.asList("0012345", "0086900000012", new BigDecimal("1234.50"), "söyle \"merhaba\"; dünya\nyeni satır"));
            writer.row(Arrays.asList("=1+1", null, new BigDecimal("0.000"), "+90"));
            writer.row(Arrays.asList("X", "Y", 7L, "ş"));
        }
        String csv = bytes.toString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿\"SKU\";\"Barkod\";\"Fiyat (TRY)\";\"Not\"\r\n");
        assertThat(csv).contains("\"0012345\";\"0086900000012\";\"1234,5\";\"söyle \"\"merhaba\"\"; dünya\nyeni satır\"\r\n");
        assertThat(csv).contains("\"'=1+1\";\"\";\"0\";\"'+90\"\r\n");
        assertThat(csv).contains("\"X\";\"Y\";\"7\";\"ş\"\r\n");
    }

    @Test
    void xlsxIsAValidPackageWithTextCellsNumbersAndNoFormulas() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TableWriter writer = SpreadsheetWriters.xlsx(bytes, "SKU listesi", new double[] {20, 20, 12, 10},
            Arrays.asList(null, null, NumberStyle.PRICE, NumberStyle.QUANTITY))) {
            writer.header(List.of("SKU", "Barkod", "Fiyat", "Stok"));
            writer.row(Arrays.asList("0012345", "0086900000012", new BigDecimal("1234.50"), new BigDecimal("12.500")));
            writer.row(Arrays.asList("=HYPERLINK(\"http://x\")", null, new BigDecimal("0.00"), null));
            writer.row(Arrays.asList("Ş & <ü> \u0001 😀", "x", new BigDecimal("1"), new BigDecimal("2")));
        }
        byte[] file = bytes.toByteArray();
        Path out = Path.of("target", "test-xlsx");
        Files.createDirectories(out);
        Files.write(out.resolve("sample.xlsx"), file); // inspected by external readers during development

        Map<String, String> parts = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                parts.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(parts.keySet()).containsExactly("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml");
        for (String xml : parts.values()) parse(xml); // every part is well-formed XML

        Document sheet = parse(parts.get("xl/worksheets/sheet1.xml"));
        NodeList cells = sheet.getElementsByTagName("c");
        assertThat(cells.getLength()).isEqualTo(4 + 4 + 2 + 4); // empty cells are omitted
        assertThat(sheet.getElementsByTagName("f").getLength()).isZero();
        Element sku = cell(sheet, "A2");
        assertThat(sku.getAttribute("t")).isEqualTo("inlineStr");
        assertThat(sku.getAttribute("s")).isEqualTo("1"); // text style ("@")
        assertThat(sku.getTextContent()).isEqualTo("0012345");
        assertThat(cell(sheet, "B2").getTextContent()).isEqualTo("0086900000012");
        Element price = cell(sheet, "C2");
        assertThat(price.getAttribute("t")).isEmpty();
        assertThat(price.getAttribute("s")).isEqualTo("3");
        assertThat(price.getElementsByTagName("v").item(0).getTextContent()).isEqualTo("1234.50");
        assertThat(cell(sheet, "D2").getAttribute("s")).isEqualTo("4");
        assertThat(cell(sheet, "A3").getTextContent()).isEqualTo("=HYPERLINK(\"http://x\")");
        assertThat(cell(sheet, "A4").getTextContent()).isEqualTo("Ş & <ü>  😀"); // control char dropped, rest kept
        assertThat(parts.get("xl/worksheets/sheet1.xml")).contains("<autoFilter ref=\"A1:D4\"/>").contains("state=\"frozen\"");
        assertThat(parts.get("xl/worksheets/sheet1.xml")).contains("<col min=\"1\" max=\"1\" width=\"20.0\" customWidth=\"1\"/>");
        assertThat(parts.get("xl/workbook.xml")).contains("name=\"SKU listesi\"");
    }

    @Test
    void emptyExportStillProducesAValidWorkbookWithoutAutoFilter() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TableWriter writer = SpreadsheetWriters.xlsx(bytes, "Boş", new double[] {10}, Arrays.asList((NumberStyle) null))) {
            writer.header(List.of("SKU"));
        }
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            boolean found = false;
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                parse(xml);
                if (entry.getName().equals("xl/worksheets/sheet1.xml")) {
                    found = true;
                    assertThat(xml).doesNotContain("autoFilter");
                }
            }
            assertThat(found).isTrue();
        }
    }

    @Test
    void xlsxRejectsRowsWiderThanTheHeader() throws Exception {
        try (TableWriter writer = SpreadsheetWriters.xlsx(new ByteArrayOutputStream(), "x", new double[] {10},
            Arrays.asList((NumberStyle) null))) {
            assertThatThrownBy(() -> writer.row(List.of("a", "b"))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void columnNamesFollowSpreadsheetOrder() {
        assertThat(SpreadsheetWriters.columnName(0)).isEqualTo("A");
        assertThat(SpreadsheetWriters.columnName(25)).isEqualTo("Z");
        assertThat(SpreadsheetWriters.columnName(26)).isEqualTo("AA");
        assertThat(SpreadsheetWriters.columnName(19)).isEqualTo("T");
        assertThat(SpreadsheetWriters.columnName(701)).isEqualTo("ZZ");
        assertThat(SpreadsheetWriters.columnName(702)).isEqualTo("AAA");
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static Element cell(Document sheet, String ref) {
        NodeList cells = sheet.getElementsByTagName("c");
        for (int i = 0; i < cells.getLength(); i++) {
            Element element = (Element) cells.item(i);
            if (ref.equals(element.getAttribute("r"))) return element;
        }
        throw new AssertionError("no cell " + ref);
    }
}
