package com.harf29.commerce.catalog.admin;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Dependency-free, streaming CSV and XLSX writers for catalog exports. Neither holds more than one row in
 * memory, so a six-figure SKU export costs the same as a small one.
 *
 * <ul>
 *   <li><b>CSV</b> follows the admin panel's existing exports: UTF-8 with BOM, {@code ;} separator, every
 *       cell quoted, CRLF, decimal comma. Text that a spreadsheet could evaluate as a formula (leading
 *       {@code = + - @}, full-width variants, or a leading tab/CR/LF) is prefixed with an apostrophe.</li>
 *   <li><b>XLSX</b> stores text as inline strings with the "@" (text) number format and numbers as real
 *       numbers, so SKU/barcode values keep leading zeros and are never formula objects.</li>
 * </ul>
 */
final class SpreadsheetWriters {
    private SpreadsheetWriters() {}

    /** A cell value: {@code String} (text), {@code BigDecimal}/{@code Number} (number) or {@code null} (empty). */
    interface TableWriter extends AutoCloseable {
        void header(List<String> titles) throws IOException;
        void row(List<?> cells) throws IOException;
        @Override void close() throws IOException;
    }

    // ---- CSV ---------------------------------------------------------------------------------

    static TableWriter csv(OutputStream out) throws IOException {
        return new CsvWriter(out);
    }

    /** Neutralises spreadsheet formula triggers without changing text that is already harmless. */
    static String formulaSafe(String value) {
        if (value == null || value.isEmpty()) return value;
        int i = 0;
        // Excel ignores leading whitespace/control characters before deciding whether a cell is a formula.
        while (i < value.length() && (Character.isWhitespace(value.charAt(i)) || value.charAt(i) < 0x20)) i++;
        char first = value.charAt(0);
        boolean controlStart = first == '\t' || first == '\r' || first == '\n';
        boolean trigger = i < value.length() && "=+-@＝＋－＠".indexOf(value.charAt(i)) >= 0;
        return trigger || controlStart ? "'" + value : value;
    }

    private static final class CsvWriter implements TableWriter {
        private final Writer out;

        CsvWriter(OutputStream stream) throws IOException {
            this.out = new OutputStreamWriter(stream, StandardCharsets.UTF_8);
            out.write('﻿');
        }

        @Override public void header(List<String> titles) throws IOException { row(titles); }

        @Override public void row(List<?> cells) throws IOException {
            for (int i = 0; i < cells.size(); i++) {
                if (i > 0) out.write(';');
                out.write('"');
                Object value = cells.get(i);
                if (value instanceof Number number) {
                    out.write(plain(number).replace('.', ','));
                } else if (value != null) {
                    out.write(formulaSafe(value.toString()).replace("\"", "\"\""));
                }
                out.write('"');
            }
            out.write("\r\n");
        }

        @Override public void close() throws IOException { out.flush(); }
    }

    private static String plain(Number number) {
        return number instanceof BigDecimal decimal ? decimal.stripTrailingZeros().toPlainString().replaceFirst("^-0$", "0")
            : number.toString();
    }

    // ---- XLSX --------------------------------------------------------------------------------

    /** Number formats of the numeric columns; text columns always use the "@" format. */
    enum NumberStyle { PRICE, QUANTITY, INTEGER }

    static TableWriter xlsx(OutputStream out, String sheetName, double[] columnWidths, List<NumberStyle> numberStyles)
        throws IOException {
        return new XlsxWriter(out, sheetName, columnWidths, numberStyles);
    }

    private static final String NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";

    private static final class XlsxWriter implements TableWriter {
        private final ZipOutputStream zip;
        private final Writer sheet;
        private final List<NumberStyle> numberStyles; // by column index; null entry = text
        private int columns;
        private int rowNumber;
        private boolean closed;

        XlsxWriter(OutputStream stream, String sheetName, double[] widths, List<NumberStyle> numberStyles) throws IOException {
            this.zip = new ZipOutputStream(stream, StandardCharsets.UTF_8);
            this.numberStyles = numberStyles;
            this.columns = widths.length;
            put("[Content_Types].xml", XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "</Types>");
            put("_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "</Relationships>");
            put("xl/workbook.xml", XML + "<workbook xmlns=\"" + NS + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"" + escape(sheetName) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            put("xl/_rels/workbook.xml.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "</Relationships>");
            // cellXfs: 0 default, 1 text (@), 2 header, 3 price #,##0.00, 4 quantity 0.###, 5 integer 0
            put("xl/styles.xml", XML + "<styleSheet xmlns=\"" + NS + "\">"
                + "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"#,##0.###\"/></numFmts>"
                + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF382778\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"6\">"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"49\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\"><alignment vertical=\"center\" wrapText=\"1\"/></xf>"
                + "<xf numFmtId=\"4\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>");

            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            this.sheet = new OutputStreamWriter(new NoCloseStream(zip), StandardCharsets.UTF_8);
            sheet.write(XML + "<worksheet xmlns=\"" + NS + "\"><sheetViews><sheetView workbookViewId=\"0\">"
                + "<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>"
                + "<sheetFormatPr defaultRowHeight=\"15\"/><cols>");
            for (int i = 0; i < widths.length; i++) {
                sheet.write("<col min=\"" + (i + 1) + "\" max=\"" + (i + 1) + "\" width=\"" + widths[i] + "\" customWidth=\"1\"/>");
            }
            sheet.write("</cols><sheetData>");
        }

        @Override public void header(List<String> titles) throws IOException {
            writeRow(titles, true);
        }

        @Override public void row(List<?> cells) throws IOException {
            writeRow(cells, false);
        }

        private void writeRow(List<?> cells, boolean header) throws IOException {
            if (cells.size() > columns) throw new IllegalArgumentException("Too many cells in row.");
            rowNumber++;
            sheet.write("<row r=\"" + rowNumber + "\">");
            for (int i = 0; i < cells.size(); i++) {
                Object value = cells.get(i);
                if (value == null) continue;
                String ref = columnName(i) + rowNumber;
                if (!header && value instanceof Number number) {
                    NumberStyle style = i < numberStyles.size() ? numberStyles.get(i) : null;
                    int index = style == null ? 3 : switch (style) { case PRICE -> 3; case QUANTITY -> 4; case INTEGER -> 5; };
                    sheet.write("<c r=\"" + ref + "\" s=\"" + index + "\"><v>" + plainNumber(number) + "</v></c>");
                } else {
                    sheet.write("<c r=\"" + ref + "\" s=\"" + (header ? 2 : 1) + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"
                        + escape(value.toString()) + "</t></is></c>");
                }
            }
            sheet.write("</row>");
        }

        @Override public void close() throws IOException {
            if (closed) return;
            closed = true;
            sheet.write("</sheetData>");
            if (rowNumber > 1) {
                sheet.write("<autoFilter ref=\"A1:" + columnName(columns - 1) + rowNumber + "\"/>");
            }
            sheet.write("</worksheet>");
            sheet.flush();
            zip.closeEntry();
            zip.finish();
            zip.flush();
        }

        private void put(String name, String content) throws IOException {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    /** Lets the sheet Writer be flushed without closing the shared zip stream. */
    private static final class NoCloseStream extends OutputStream {
        private final OutputStream delegate;
        NoCloseStream(OutputStream delegate) { this.delegate = delegate; }
        @Override public void write(int b) throws IOException { delegate.write(b); }
        @Override public void write(byte[] b, int off, int len) throws IOException { delegate.write(b, off, len); }
        @Override public void flush() throws IOException { delegate.flush(); }
        @Override public void close() throws IOException { delegate.flush(); }
    }

    private static String plainNumber(Number number) {
        return number instanceof BigDecimal decimal ? decimal.toPlainString() : number.toString();
    }

    static String columnName(int index) {
        StringBuilder name = new StringBuilder();
        for (int n = index; n >= 0; n = n / 26 - 1) name.insert(0, (char) ('A' + n % 26));
        return name.toString();
    }

    /** XML 1.0 text escape that also drops characters XML cannot carry at all. */
    static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        value.codePoints().forEach(cp -> {
            if (cp == '&') out.append("&amp;");
            else if (cp == '<') out.append("&lt;");
            else if (cp == '>') out.append("&gt;");
            else if (cp == '"') out.append("&quot;");
            else if (cp == 0x9 || cp == 0xA || cp == 0xD || (cp >= 0x20 && cp <= 0xD7FF)
                || (cp >= 0xE000 && cp <= 0xFFFD) || (cp >= 0x10000 && cp <= 0x10FFFF)) out.appendCodePoint(cp);
            // else: invalid in XML 1.0, dropped
        });
        return out.toString();
    }
}
