package com.askpath.resume.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.util.Locale;
import javax.imageio.ImageIO;

/** 提取 PDF 和 Word 文档中的文字；图片型 PDF 使用视觉模型识别。 */
@Component
public class ResumeTextExtractor {
    public String extract(MultipartFile file, ResumeAiClient ai) throws IOException {
        String name = file.getOriginalFilename();
        if (name == null) throw new IllegalArgumentException("文件名不能为空");
        String lower = name.toLowerCase(Locale.ROOT);
        String text;
        if (lower.endsWith(".pdf")) {
            try (PDDocument document = Loader.loadPDF(file.getBytes())) {
                if (document.getNumberOfPages() > 10) throw new IllegalArgumentException("PDF 简历最多支持 10 页");
                PDFTextStripper stripper = new PDFTextStripper();
                PDFRenderer renderer = new PDFRenderer(document);
                StringBuilder result = new StringBuilder();
                for (int page = 0; page < document.getNumberOfPages(); page++) {
                    stripper.setStartPage(page + 1);
                    stripper.setEndPage(page + 1);
                    String pageText = stripper.getText(document);
                    // 图片型页面没有文字层，转换为图片后交给视觉模型。
                    if (pageText.isBlank()) {
                        try (ByteArrayOutputStream image = new ByteArrayOutputStream()) {
                            ImageIO.write(renderer.renderImageWithDPI(page, 150), "jpeg", image);
                            pageText = ai.extractImageBytes(image.toByteArray());
                        }
                    }
                    result.append(pageText).append('\n');
                    if (result.length() > 50000) throw new IllegalArgumentException("简历内容过长，请控制在 5 万字以内");
                }
                text = result.toString();
            }
        } else if (lower.endsWith(".docx")) {
            try (XWPFDocument document = new XWPFDocument(file.getInputStream());
                 XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
                text = extractor.getText();
            }
        } else {
            throw new IllegalArgumentException("请上传 PDF、DOCX、JPG 或 PNG 格式的简历");
        }
        if (text.isBlank()) throw new IllegalArgumentException("文档中未提取到文字，请上传文字版文件或图片");
        if (text.length() > 50000) throw new IllegalArgumentException("简历内容过长，请控制在 5 万字以内");
        return text.trim();
    }
}
