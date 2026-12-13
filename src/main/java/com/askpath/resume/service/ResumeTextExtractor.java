package com.askpath.resume.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;

/** 提取 PDF 和 Word 文档中的文字。 */
@Component
public class ResumeTextExtractor {
    public String extract(MultipartFile file) throws IOException {
        String name = file.getOriginalFilename();
        if (name == null) throw new IllegalArgumentException("文件名不能为空");
        String lower = name.toLowerCase(Locale.ROOT);
        String text;
        if (lower.endsWith(".pdf")) {
            try (PDDocument document = Loader.loadPDF(file.getBytes())) {
                text = new PDFTextStripper().getText(document);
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