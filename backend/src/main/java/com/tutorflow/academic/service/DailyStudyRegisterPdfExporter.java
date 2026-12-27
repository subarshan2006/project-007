package com.tutorflow.academic.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.List;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Generates printable structured Daily Study Register Sheets (fixed columns optimized for OCR scanning).
 */
@Component
public class DailyStudyRegisterPdfExporter {

    private static final Color HEADER_INDIGO = new Color(79, 70, 229);
    private static final Color HEADER_TEXT = Color.WHITE;
    private static final Color ZEBRA_BG = new Color(248, 250, 252);
    private static final Color BORDER_SLATE = new Color(203, 213, 225);
    private static final Color DARK_TEXT = new Color(15, 23, 42);
    private static final Color MUTED_TEXT = new Color(100, 116, 139);

    public record StudentRow(String admissionNumber, String fullName) {
    }

    public byte[] renderTemplatePdf(
            String centreName,
            String batchName,
            LocalDate date,
            List<StudentRow> roster
    ) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 24, 24, 28, 28);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, DARK_TEXT);
            Font metaFont = FontFactory.getFont(FontFactory.HELVETICA, 9, MUTED_TEXT);
            Font thFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, HEADER_TEXT);
            Font tdFont = FontFactory.getFont(FontFactory.HELVETICA, 9, DARK_TEXT);

            String title = (StringUtils.hasText(centreName) ? centreName : "TutorFlow Centre")
                    + " — Daily Study Register Sheet";
            Paragraph heading = new Paragraph(title, titleFont);
            heading.setSpacingAfter(4f);
            doc.add(heading);

            String batchLabel = StringUtils.hasText(batchName) ? batchName : "All / Custom Batch";
            String dateLabel = date != null ? date.toString() : "Date: _______________";
            Paragraph meta = new Paragraph(
                    "Batch: " + batchLabel + "    |    Date: " + dateLabel
                            + "    |    Write clearly in block letters for fast scanner extraction.",
                    metaFont
            );
            meta.setSpacingAfter(10f);
            doc.add(meta);

            PdfPTable table = new PdfPTable(new float[]{0.6f, 2.5f, 1.6f, 2.4f, 1.8f, 2.4f});
            table.setWidthPercentage(100);
            table.setHeaderRows(1);

            for (String h : List.of("#", "Student Name & ID", "Subject", "Topic / Chapter", "Completed (Qty & Unit)", "Homework / Remarks")) {
                PdfPCell cell = new PdfPCell(new Phrase(h, thFont));
                cell.setBackgroundColor(HEADER_INDIGO);
                cell.setPadding(6f);
                cell.setBorderColor(HEADER_INDIGO);
                cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                table.addCell(cell);
            }

            int minRows = Math.max(12, roster != null ? roster.size() + 3 : 12);
            for (int i = 0; i < minRows; i++) {
                StudentRow s = (roster != null && i < roster.size()) ? roster.get(i) : null;
                Color bg = (i % 2 == 1) ? ZEBRA_BG : Color.WHITE;

                String numCol = String.valueOf(i + 1);
                String studentCol = s != null
                        ? s.fullName() + (StringUtils.hasText(s.admissionNumber()) ? " (" + s.admissionNumber() + ")" : "")
                        : "";

                addCell(table, numCol, tdFont, bg, 26f);
                addCell(table, studentCol, tdFont, bg, 26f);
                addCell(table, "", tdFont, bg, 26f);
                addCell(table, "", tdFont, bg, 26f);
                addCell(table, "", tdFont, bg, 26f);
                addCell(table, "", tdFont, bg, 26f);
            }

            doc.add(table);

            Paragraph footer = new Paragraph(
                    "Tutor Signature: ______________________        Verified & Reviewed Before Parent Dispatch: [  ] Yes",
                    metaFont
            );
            footer.setSpacingBefore(12f);
            doc.add(footer);

            doc.close();
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to render printable Daily Study Register PDF.");
        }
    }

    private static void addCell(PdfPTable table, String text, Font font, Color bg, float minHeight) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setBackgroundColor(bg);
        c.setPadding(6f);
        c.setMinimumHeight(minHeight);
        c.setBorderColor(BORDER_SLATE);
        c.setVerticalAlignment(Element.ALIGN_MIDDLE);
        table.addCell(c);
    }
}
