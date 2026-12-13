package com.askpath.resume.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import static org.junit.jupiter.api.Assertions.*;

/** 验证常见文档格式的文字提取和不支持格式的提示。 */
class ResumeTextExtractorTest {
    private final ResumeTextExtractor extractor = new ResumeTextExtractor();

    @Test
    void extractsPdfText() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 700);
                stream.showText("Java Developer");
                stream.endText();
            }
            doc.save(out);
            assertEquals("Java Developer", extractor.extract(new MockMultipartFile("file", "resume.pdf", "application/pdf", out.toByteArray())));
        }
    }

    @Test
    void extractsDocxText() throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("Project Experience");
            doc.write(out);
            assertTrue(extractor.extract(new MockMultipartFile("file", "resume.docx", null, out.toByteArray())).contains("Project Experience"));
        }
    }

    @Test
    void rejectsUnsupportedFile() {
        MockMultipartFile file = new MockMultipartFile("file", "resume.txt", null, new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> extractor.extract(file));
    }
}