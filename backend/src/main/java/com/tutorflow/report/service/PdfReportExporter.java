package com.tutorflow.report.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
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
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.springframework.stereotype.Component;

/**
 * Renders branded `#0F2744` Deep Navy PDF reports with repeating multi-page table headers,
 * zebra `#EFF6FF` rows, centre timezone footer, and explicit empty-state handling.
 */
@Component
public class PdfReportExporter {

    private static final Color BRAND_NAVY_900 = new Color(15, 39, 68);   // #0F2744
    private static final Color BRAND_NAVY_800 = new Color(30, 58, 95);   // #1E3A5F
    private static final Color BLUE_50_ZEBRA = new Color(239, 246, 255); // #EFF6FF
    private static final Color BORDER_SLATE = new Color(203, 213, 225);  // #CBD5E1
    private static final Color TEXT_DARK = new Color(15, 23, 42);        // #0F172A
    private static final Color TEXT_MUTED = new Color(71, 85, 105);      // #475569

    public byte[] export(ReportDtos.ExportTableModel model) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Rectangle pageSize = model.headers().size() > 7 ? PageSize.A4.rotate() : PageSize.A4;
            Document document = new Document(pageSize, 28, 28, 36, 40);
            PdfWriter writer = PdfWriter.getInstance(document, baos);
            writer.setPageEvent(new FooterPageEvent(model.centreName(), model.timezone()));
            document.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, Color.WHITE);
            Font brandFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, new Color(191, 219, 254));
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9, BRAND_NAVY_800);
            Font summaryFont = FontFactory.getFont(FontFactory.HELVETICA, 9, TEXT_DARK);
            Font thFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
            Font tdFont = FontFactory.getFont(FontFactory.HELVETICA, 8, TEXT_DARK);

            // Branded #0F2744 Top Header Banner
            PdfPTable banner = new PdfPTable(1);
            banner.setWidthPercentage(100);
            PdfPCell bannerCell = new PdfPCell();
            bannerCell.setBackgroundColor(BRAND_NAVY_900);
            bannerCell.setPadding(12);
            bannerCell.setBorder(Rectangle.NO_BORDER);
            bannerCell.addElement(new Phrase(model.centreName() + " • TutorFlow Reports", brandFont));
            bannerCell.addElement(new Phrase(model.title(), titleFont));
            banner.addCell(bannerCell);
            banner.setSpacingAfter(8f);
            document.add(banner);

            Paragraph meta = new Paragraph(model.subtitle() + " (Timezone: " + model.timezone() + ")", subFont);
            meta.setSpacingAfter(6f);
            document.add(meta);

            for (String line : model.summaryLines()) {
                Paragraph p = new Paragraph("• " + line, summaryFont);
                p.setSpacingAfter(2f);
                document.add(p);
            }
            Paragraph spacer = new Paragraph(" ");
            spacer.setSpacingAfter(4f);
            document.add(spacer);

            if (model.rows().isEmpty()) {
                PdfPTable emptyBox = new PdfPTable(1);
                emptyBox.setWidthPercentage(100);
                PdfPCell cell = new PdfPCell(new Phrase("No records matched the selected report filters.", subFont));
                cell.setBackgroundColor(BLUE_50_ZEBRA);
                cell.setBorderColor(BORDER_SLATE);
                cell.setPadding(14);
                cell.setHorizontalAlignment(Element.ALIGN_CENTER);
                emptyBox.addCell(cell);
                document.add(emptyBox);
            } else {
                PdfPTable table = new PdfPTable(model.headers().size());
                table.setWidthPercentage(100);
                table.setHeaderRows(1); // Repeats #0F2744 header cleanly on multi-page overflow

                for (String header : model.headers()) {
                    PdfPCell hCell = new PdfPCell(new Phrase(header, thFont));
                    hCell.setBackgroundColor(BRAND_NAVY_900);
                    hCell.setBorderColor(BRAND_NAVY_800);
                    hCell.setPadding(6);
                    table.addCell(hCell);
                }

                for (int r = 0; r < model.rows().size(); r++) {
                    List<Object> row = model.rows().get(r);
                    Color rowBg = (r % 2 == 1) ? BLUE_50_ZEBRA : Color.WHITE;
                    for (int c = 0; c < model.headers().size(); c++) {
                        Object raw = c < row.size() ? row.get(c) : "";
                        String text = raw != null ? raw.toString() : "";
                        PdfPCell dCell = new PdfPCell(new Phrase(text, tdFont));
                        dCell.setBackgroundColor(rowBg);
                        dCell.setBorderColor(BORDER_SLATE);
                        dCell.setPadding(5);
                        table.addCell(dCell);
                    }
                }
                document.add(table);
            }

            document.close();
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to render PDF report: " + ex.getMessage());
        }
    }

    private static final class FooterPageEvent extends PdfPageEventHelper {
        private final String centreName;
        private final String timezone;
        private final Font footerFont = FontFactory.getFont(FontFactory.HELVETICA, 7.5f, TEXT_MUTED);

        FooterPageEvent(String centreName, String timezone) {
            this.centreName = centreName;
            this.timezone = timezone;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfPTable footer = new PdfPTable(2);
            footer.setTotalWidth(document.right() - document.left());
            PdfPCell left = new PdfPCell(new Phrase(
                    centreName + " | Generated " + Instant.now() + " (" + timezone + ")", footerFont));
            left.setBorder(Rectangle.TOP);
            left.setBorderColor(BORDER_SLATE);
            left.setPaddingTop(4);

            PdfPCell right = new PdfPCell(new Phrase("Page " + writer.getPageNumber(), footerFont));
            right.setBorder(Rectangle.TOP);
            right.setBorderColor(BORDER_SLATE);
            right.setHorizontalAlignment(Element.ALIGN_RIGHT);
            right.setPaddingTop(4);

            footer.addCell(left);
            footer.addCell(right);
            footer.writeSelectedRows(0, -1, document.left(), document.bottom() - 8, writer.getDirectContent());
        }
    }
}
