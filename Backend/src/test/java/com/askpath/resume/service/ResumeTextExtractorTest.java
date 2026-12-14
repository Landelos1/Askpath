package com.askpath.resume.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 验证常见文档格式的文字提取和不支持格式的提示。 */
class ResumeTextExtractorTest {
    private final ResumeTextExtractor extractor = new ResumeTextExtractor();
    private final ResumeAiClient ai = mock(ResumeAiClient.class);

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
            assertEquals("Java Developer", extractor.extract(new MockMultipartFile("file", "resume.pdf", "application/pdf", out.toByteArray()), ai));
            verifyNoInteractions(ai);
        }
    }

    @Test
    void extractsDocxText() throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("Project Experience");
            doc.write(out);
            assertTrue(extractor.extract(new MockMultipartFile("file", "resume.docx", null, out.toByteArray()), ai).contains("Project Experience"));
        }
    }

    @Test
    void rejectsUnsupportedFile() {
        MockMultipartFile file = new MockMultipartFile("file", "resume.txt", null, new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> extractor.extract(file, ai));
    }

    @Test
    void extractsBothTextAndImagePages() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage textPage = new PDPage();
            doc.addPage(textPage);
            try (PDPageContentStream stream = new PDPageContentStream(doc, textPage)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 700);
                stream.showText("Java Developer");
                stream.endText();
            }
            PDPage imagePage = new PDPage();
            doc.addPage(imagePage);
            try (PDPageContentStream stream = new PDPageContentStream(doc, imagePage)) {
                stream.drawImage(LosslessFactory.createFromImage(doc, new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB)), 0, 0);
            }
            doc.save(out);
            when(ai.extractImageBytes(any(byte[].class))).thenReturn("图片中的项目经历");
            String text = extractor.extract(new MockMultipartFile("file", "resume.pdf", "application/pdf", out.toByteArray()), ai);
            assertTrue(text.contains("Java Developer"));
            assertTrue(text.contains("图片中的项目经历"));
            verify(ai, times(1)).extractImageBytes(any(byte[].class));
        }
    }
}
