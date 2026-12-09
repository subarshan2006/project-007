package com.tutorflow.report.service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * Generates styled `.xlsx` (Apache POI) and `.csv` report exports with
 * `#0F2744` Deep Navy column headers, native numeric formatting, and OWASP formula sanitization.
 */
@Component
public class ExcelReportExporter {

    private static final byte[] NAVY_900_RGB = new byte[]{(byte) 15, (byte) 39, (byte) 68};
    private static final byte[] BLUE_50_RGB = new byte[]{(byte) 239, (byte) 246, (byte) 255};
    private static final byte[] WHITE_RGB = new byte[]{(byte) 255, (byte) 255, (byte) 255};

    public byte[] exportXlsx(ReportDtos.ExportTableModel model) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Report");

            CellStyle titleStyle = workbook.createCellStyle();
            Font titleFont = workbook.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 13);
            titleStyle.setFont(titleFont);

            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFillForegroundColor(new XSSFColor(NAVY_900_RGB, null));
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            XSSFFont headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(new XSSFColor(WHITE_RGB, null));
            headerStyle.setFont(headerFont);
            headerStyle.setBorderBottom(BorderStyle.THIN);

            CellStyle zebraStyle = workbook.createCellStyle();
            zebraStyle.setFillForegroundColor(new XSSFColor(BLUE_50_RGB, null));
            zebraStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            int rowIdx = 0;
            Row r0 = sheet.createRow(rowIdx++);
            Cell titleCell = r0.createCell(0);
            titleCell.setCellValue(SpreadsheetSanitizer.sanitizeCellText(model.centreName() + " — " + model.title()));
            titleCell.setCellStyle(titleStyle);

            Row r1 = sheet.createRow(rowIdx++);
            r1.createCell(0).setCellValue(SpreadsheetSanitizer.sanitizeCellText(
                    model.subtitle() + " (Timezone: " + model.timezone() + ")"));

            for (String sum : model.summaryLines()) {
                Row sr = sheet.createRow(rowIdx++);
                sr.createCell(0).setCellValue(SpreadsheetSanitizer.sanitizeCellText(sum));
            }
            rowIdx++; // spacer

            Row headerRow = sheet.createRow(rowIdx++);
            for (int c = 0; c < model.headers().size(); c++) {
                Cell hc = headerRow.createCell(c);
                hc.setCellValue(SpreadsheetSanitizer.sanitizeCellText(model.headers().get(c)));
                hc.setCellStyle(headerStyle);
            }

            if (model.rows().isEmpty()) {
                Row emptyRow = sheet.createRow(rowIdx);
                emptyRow.createCell(0).setCellValue("No records matched the selected report filters.");
            } else {
                for (int r = 0; r < model.rows().size(); r++) {
                    List<Object> data = model.rows().get(r);
                    Row dr = sheet.createRow(rowIdx++);
                    boolean zebra = r % 2 == 1;
                    for (int c = 0; c < model.headers().size(); c++) {
                        Cell cell = dr.createCell(c);
                        if (zebra) {
                            cell.setCellStyle(zebraStyle);
                        }
                        Object val = c < data.size() ? data.get(c) : "";
                        if (val instanceof BigDecimal bd) {
                            cell.setCellValue(bd.doubleValue());
                        } else if (val instanceof Number num) {
                            cell.setCellValue(num.doubleValue());
                        } else {
                            cell.setCellValue(SpreadsheetSanitizer.sanitizeCellText(val != null ? val.toString() : ""));
                        }
                    }
                }
            }

            for (int c = 0; c < model.headers().size(); c++) {
                sheet.setColumnWidth(c, 5200);
            }

            workbook.write(baos);
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to generate Excel workbook: " + ex.getMessage());
        }
    }

    public byte[] exportCsv(ReportDtos.ExportTableModel model) {
        StringBuilder sb = new StringBuilder();
        sb.append(SpreadsheetSanitizer.escapeCsvField(model.centreName() + " — " + model.title())).append('\n');
        sb.append(SpreadsheetSanitizer.escapeCsvField(model.subtitle())).append('\n');
        for (int c = 0; c < model.headers().size(); c++) {
            if (c > 0) sb.append(',');
            sb.append(SpreadsheetSanitizer.escapeCsvField(model.headers().get(c)));
        }
        sb.append('\n');
        for (List<Object> row : model.rows()) {
            for (int c = 0; c < model.headers().size(); c++) {
                if (c > 0) sb.append(',');
                Object val = c < row.size() ? row.get(c) : "";
                if (val instanceof Number) {
                    sb.append(val);
                } else {
                    sb.append(SpreadsheetSanitizer.escapeCsvField(val != null ? val.toString() : ""));
                }
            }
            sb.append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
