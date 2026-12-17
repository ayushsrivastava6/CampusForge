package com.campusforge.resumes;

import com.campusforge.api.ApiException;
import com.campusforge.recruiting.SkillModel;
import com.campusforge.skills.SkillCatalog;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
class ResumeParser {
    private static final int MAX_FILE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_DOCUMENT_BYTES = 4 * 1024 * 1024;
    private static final int MAX_TEXT = 60_000;
    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private final Semaphore workers = new Semaphore(2);
    private final List<SkillPattern> skillPatterns;

    ResumeParser(SkillModel model) {
        skillPatterns = model.examples().stream().map(SkillCatalog::normalize).sorted()
            .map(skill -> new SkillPattern(skill, Pattern.compile(
                "(?<![\\p{L}\\p{N}+#])" + Pattern.quote(skill) + "(?![\\p{L}\\p{N}+#])")))
            .toList();
    }

    List<String> parse(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_FILE_BYTES) {
            throw invalid("Choose a non-empty resume up to 2 MB.");
        }
        if (!workers.tryAcquire()) {
            throw new ApiException(429, "RESUME_PARSER_BUSY", "Resume analysis is busy. Try again in a moment.");
        }
        try {
            String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
            byte[] bytes = file.getBytes();
            String text;
            if (filename.endsWith(".pdf")) text = pdf(bytes);
            else if (filename.endsWith(".docx")) text = docx(bytes);
            else if (filename.endsWith(".txt")) text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            else throw invalid("Choose a PDF, DOCX, or UTF-8 TXT resume.");
            if (text.length() > MAX_TEXT || text.indexOf(0) >= 0) throw invalid("The resume text exceeds the supported limits.");
            if (text.isBlank()) throw invalid("No selectable text was found. Upload a text-based resume.");
            String normalized = SkillCatalog.normalize(text);
            return skillPatterns.stream().filter(skill -> skill.pattern().matcher(normalized).find())
                .map(SkillPattern::name).toList();
        } catch (IOException | XMLStreamException exception) {
            throw invalid("The resume could not be read. Use an unlocked, text-based PDF, DOCX, or UTF-8 TXT file.");
        } finally {
            workers.release();
        }
    }

    private static String pdf(byte[] bytes) throws IOException {
        try (var document = Loader.loadPDF(bytes)) {
            if (document.isEncrypted() || document.getNumberOfPages() > 12) {
                throw invalid("Use an unlocked PDF with up to 12 pages.");
            }
            var text = new BoundedText();
            new PDFTextStripper().writeText(document, text);
            return text.value.toString();
        }
    }

    private static String docx(byte[] bytes) throws IOException, XMLStreamException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int remaining = MAX_DOCUMENT_BYTES;
            for (int count = 0; count < 120; count++) {
                var entry = zip.getNextEntry();
                if (entry == null) break;
                byte[] data = zip.readNBytes(remaining + 1);
                remaining -= data.length;
                if (remaining < 0) throw invalid("The Word document exceeds the expanded size limit.");
                if ("word/document.xml".equals(entry.getName())) {
                    return documentText(data);
                }
            }
        }
        throw invalid("This file is missing a readable Word document.");
    }

    private static String documentText(byte[] data) throws XMLStreamException, IOException {
        XMLInputFactory xml = XMLInputFactory.newFactory();
        xml.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        xml.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var reader = xml.createXMLStreamReader(new ByteArrayInputStream(data));
        var text = new BoundedText();
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.DTD) throw invalid("The Word document has an unsupported XML declaration.");
                if (event == XMLStreamConstants.START_ELEMENT && WORD_NS.equals(reader.getNamespaceURI())
                        && "t".equals(reader.getLocalName())) {
                    text.write(reader.getElementText());
                }
                if (event == XMLStreamConstants.END_ELEMENT && WORD_NS.equals(reader.getNamespaceURI())
                        && "p".equals(reader.getLocalName())) {
                    text.write('\n');
                }
            }
            return text.value.toString();
        } finally {
            reader.close();
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(400, "INVALID_RESUME", message);
    }

    private record SkillPattern(String name, Pattern pattern) {}

    private static final class BoundedText extends Writer {
        private final StringBuilder value = new StringBuilder();

        @Override
        public void write(char[] chars, int offset, int length) {
            if (value.length() + length > MAX_TEXT) throw invalid("The resume contains too much text.");
            value.append(chars, offset, length);
        }

        @Override public void flush() {}
        @Override public void close() {}
    }
}
