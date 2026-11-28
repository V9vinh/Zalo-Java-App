package desktop.util;

import desktop.state.Models;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Bộ giải mã tệp xem trước phía client (Word .docx, Excel .xlsx/.csv/.tsv, PowerPoint .pptx, ZIP, Code/Text).
 * Tái hiện đầy đủ logic giải mã của parseFilePreviewClientSide trong app.js bằng JDK chuẩn.
 */
public final class FilePreviewParser {
    private FilePreviewParser() {}

    public enum PreviewMode {
        WORD, EXCEL, PPT, ZIP, TEXT, PDF, AUDIO, IMAGE, VIDEO, UNSUPPORTED
    }

    public record TextRun(String text, boolean bold, boolean italic, boolean underline, String hexColor) {}
    public record WordParagraph(String headingTag, String align, List<TextRun> runs) {}
    public record WordTable(List<List<List<WordParagraph>>> rows) {}
    public sealed interface WordBlock permits WordParagraphBlock, WordTableBlock {}
    public record WordParagraphBlock(WordParagraph paragraph) implements WordBlock {}
    public record WordTableBlock(WordTable table) implements WordBlock {}

    public record ExcelSheet(String name, List<List<String>> rows, int maxCols) {}
    public record PptSlide(String title, List<String> lines) {}
    public record ZipItem(String name, boolean dir, String size) {}

    public static class ParsedPreview {
        public PreviewMode mode = PreviewMode.UNSUPPORTED;
        public String filename = "";
        public String ext = "";
        public String mimeType = "";
        public String plainText = "";
        public boolean truncated = false;
        public int paraCount = 0;
        public List<WordBlock> wordBlocks = List.of();
        public List<ExcelSheet> excelSheets = List.of();
        public List<PptSlide> pptSlides = List.of();
        public List<ZipItem> zipEntries = List.of();
    }

    public static ParsedPreview parse(byte[] rawBytes, String filename, String mimeType) throws Exception {
        String fname = Objects.toString(filename, "file");
        String ext = Models.getExtension(fname);
        String mime = Objects.toString(mimeType, "").toLowerCase(Locale.ROOT);

        ParsedPreview out = new ParsedPreview();
        out.filename = fname;
        out.ext = ext;
        out.mimeType = mime;

        if (mime.startsWith("image/") || Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif", "heic", "tif", "tiff", "ico").contains(ext)) {
            out.mode = PreviewMode.IMAGE;
            return out;
        }
        if ("webm".equals(ext) && mime.startsWith("audio/")) {
            out.mode = PreviewMode.AUDIO;
            return out;
        }
        if (mime.startsWith("video/") || Set.of("mp4", "m4v", "webm", "mov", "mkv", "avi", "flv", "wmv", "3gp", "ts", "ogv").contains(ext)) {
            out.mode = PreviewMode.VIDEO;
            return out;
        }
        if (mime.startsWith("audio/") || Set.of("mp3", "wav", "ogg", "oga", "opus", "m4a", "aac", "flac", "wma", "amr", "mka").contains(ext)) {
            out.mode = PreviewMode.AUDIO;
            return out;
        }
        if ("pdf".equals(ext) || "application/pdf".equals(mime)) {
            out.mode = PreviewMode.PDF;
            return out;
        }

        if ("docx".equals(ext)) {
            Map<String, byte[]> entries = readZipEntries(rawBytes, null);
            byte[] docXml = entries.get("word/document.xml");
            if (docXml != null) {
                return parseDocx(docXml, out);
            }
        }
        if ("xlsx".equals(ext)) {
            Map<String, byte[]> entries = readZipEntries(rawBytes, null);
            return parseXlsx(entries, out);
        }
        if ("pptx".equals(ext)) {
            Map<String, byte[]> entries = readZipEntries(rawBytes, null);
            return parsePptx(entries, out);
        }
        if ("csv".equals(ext) || "tsv".equals(ext)) {
            return parseDelimited(rawBytes, "tsv".equals(ext) ? "\t" : ",", out);
        }
        if (Set.of("zip", "jar", "war", "ear", "apk").contains(ext)) {
            List<ZipItem> list = new ArrayList<>();
            readZipEntries(rawBytes, list);
            out.mode = PreviewMode.ZIP;
            out.zipEntries = list;
            return out;
        }
        if (Set.of("rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "tbz2", "txz", "iso").contains(ext)) {
            List<ZipItem> list = LocalMediaTranscoder.listArchiveEntriesWithTar(rawBytes, fname);
            if (!list.isEmpty()) {
                out.mode = PreviewMode.ZIP;
                out.zipEntries = list;
                return out;
            }
        }

        int maxBytes = 512 * 1024;
        boolean truncated = rawBytes.length > maxBytes;
        byte[] slice = truncated ? Arrays.copyOf(rawBytes, maxBytes) : rawBytes;
        int nullBytes = 0;
        int sampleLen = Math.min(slice.length, 4096);
        for (int i = 0; i < sampleLen; i++) {
            if (slice[i] == 0) nullBytes++;
        }
        Set<String> textExts = Set.of(
                "txt", "md", "log", "csv", "tsv", "json", "xml", "yaml", "yml", "properties", "ini", "conf", "env", "cfg", "toml",
                "java", "js", "jsx", "ts", "tsx", "py", "c", "cpp", "h", "hpp", "cs", "go", "rs", "php", "rb", "kt", "swift",
                "vue", "svelte", "dart", "lua", "scala", "groovy", "r", "m", "asm",
                "html", "htm", "css", "scss", "sql", "sh", "bat", "cmd", "ps1", "psm1", "gradle", "gitignore", "pom", "lock", "srt", "vtt", "eml"
        );
        Set<String> explicitBinaryExts = Set.of("exe", "dll", "bin", "so", "dylib", "class", "obj", "dat", "msi", "sys", "doc", "xls", "ppt");
        if (explicitBinaryExts.contains(ext) || (!textExts.contains(ext) && nullBytes > 2)) {
            out.mode = PreviewMode.UNSUPPORTED;
            out.plainText = formatBinaryInspector(rawBytes);
            return out;
        }
        out.mode = PreviewMode.TEXT;
        out.truncated = truncated;
        out.plainText = new String(slice, StandardCharsets.UTF_8);
        return out;
    }

    private static String formatBinaryInspector(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) return "(Tệp nhị phân rỗng 0 byte)";
        StringBuilder sb = new StringBuilder();
        int hexLimit = Math.min(rawBytes.length, 2048);
        for (int off = 0; off < hexLimit; off += 16) {
            sb.append(String.format("%06X  ", off));
            int lineLen = Math.min(16, hexLimit - off);
            for (int i = 0; i < 16; i++) {
                if (i < lineLen) sb.append(String.format("%02X ", rawBytes[off + i] & 0xFF));
                else sb.append("   ");
                if (i == 7) sb.append(' ');
            }
            sb.append(" |");
            for (int i = 0; i < lineLen; i++) {
                int b = rawBytes[off + i] & 0xFF;
                sb.append((b >= 32 && b < 127) ? (char) b : '.');
            }
            sb.append("|\n");
        }
        if (rawBytes.length > hexLimit) {
            sb.append("\n... (Đã hiển thị ").append(hexLimit).append(" / ").append(rawBytes.length).append(" bytes)");
        }
        return sb.toString();
    }

    private static Map<String, byte[]> readZipEntries(byte[] zipBytes, List<ZipItem> itemsOut) throws IOException {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            int count = 0;
            while ((entry = zis.getNextEntry()) != null) {
                byte[] content = entry.isDirectory() ? new byte[0] : zis.readAllBytes();
                map.put(entry.getName(), content);
                if (itemsOut != null && count < 300) {
                    boolean dir = entry.isDirectory() || entry.getName().endsWith("/");
                    long sz = entry.getSize() >= 0 ? entry.getSize() : content.length;
                    itemsOut.add(new ZipItem(entry.getName(), dir, dir ? "" : Models.formatBytesHuman(sz)));
                    count++;
                }
                zis.closeEntry();
            }
        }
        return map;
    }

    private static Document parseXml(byte[] xmlBytes) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setNamespaceAware(false);
        DocumentBuilder b = f.newDocumentBuilder();
        return b.parse(new ByteArrayInputStream(xmlBytes));
    }

    private static ParsedPreview parseDocx(byte[] xmlBytes, ParsedPreview out) throws Exception {
        Document doc = parseXml(xmlBytes);
        NodeList bodyNodes = doc.getElementsByTagName("w:body");
        Element body = bodyNodes.getLength() > 0 ? (Element) bodyNodes.item(0) : doc.getDocumentElement();
        List<WordBlock> blocks = new ArrayList<>();
        List<String> plainLines = new ArrayList<>();
        int[] paraCounter = {0};

        for (Node child = body.getFirstChild(); child != null; child = child.getNextSibling()) {
            if ("w:p".equals(child.getNodeName()) && child instanceof Element pEl) {
                WordParagraph p = parseWordParagraph(pEl, plainLines, paraCounter);
                if (p != null) blocks.add(new WordParagraphBlock(p));
            } else if ("w:tbl".equals(child.getNodeName()) && child instanceof Element tblEl) {
                blocks.add(new WordTableBlock(parseWordTable(tblEl, plainLines, paraCounter)));
            }
        }
        if (blocks.isEmpty()) {
            NodeList allP = doc.getElementsByTagName("w:p");
            for (int i = 0; i < allP.getLength(); i++) {
                if (allP.item(i) instanceof Element pEl) {
                    WordParagraph p = parseWordParagraph(pEl, plainLines, paraCounter);
                    if (p != null) blocks.add(new WordParagraphBlock(p));
                }
            }
        }
        out.mode = PreviewMode.WORD;
        out.wordBlocks = blocks;
        out.plainText = String.join("\n", plainLines);
        out.paraCount = Math.max(1, paraCounter[0]);
        return out;
    }

    private static WordParagraph parseWordParagraph(Element pEl, List<String> plainLines, int[] paraCounter) {
        String align = "left";
        String heading = "p";
        NodeList pPrList = pEl.getElementsByTagName("w:pPr");
        if (pPrList.getLength() > 0 && pPrList.item(0) instanceof Element pPr) {
            NodeList jcList = pPr.getElementsByTagName("w:jc");
            if (jcList.getLength() > 0 && jcList.item(0) instanceof Element jc) {
                String val = jc.getAttribute("w:val");
                if ("center".equals(val)) align = "center";
                else if ("right".equals(val) || "end".equals(val)) align = "right";
                else if ("both".equals(val)) align = "justify";
            }
            NodeList pStyleList = pPr.getElementsByTagName("w:pStyle");
            if (pStyleList.getLength() > 0 && pStyleList.item(0) instanceof Element ps) {
                String sv = Objects.toString(ps.getAttribute("w:val"), "").toLowerCase(Locale.ROOT);
                if (sv.contains("heading1") || "1".equals(sv) || sv.contains("title")) heading = "h1";
                else if (sv.contains("heading2") || "2".equals(sv)) heading = "h2";
                else if (sv.contains("heading3") || "3".equals(sv)) heading = "h3";
            }
        }
        List<TextRun> runs = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        NodeList rNodes = pEl.getElementsByTagName("w:r");
        for (int i = 0; i < rNodes.getLength(); i++) {
            if (!(rNodes.item(i) instanceof Element r)) continue;
            NodeList rPrList = r.getElementsByTagName("w:rPr");
            Element rPr = rPrList.getLength() > 0 && rPrList.item(0) instanceof Element el ? el : null;
            boolean bold = rPr != null && rPr.getElementsByTagName("w:b").getLength() > 0;
            boolean italic = rPr != null && rPr.getElementsByTagName("w:i").getLength() > 0;
            boolean underline = rPr != null && rPr.getElementsByTagName("w:u").getLength() > 0;
            String color = null;
            if (rPr != null) {
                NodeList colList = rPr.getElementsByTagName("w:color");
                if (colList.getLength() > 0 && colList.item(0) instanceof Element ce) {
                    String hex = ce.getAttribute("w:val");
                    if (hex != null && !"auto".equalsIgnoreCase(hex) && hex.matches("[0-9A-Fa-f]{6}")) {
                        color = "#" + hex;
                    }
                }
            }
            StringBuilder rt = new StringBuilder();
            for (Node c = r.getFirstChild(); c != null; c = c.getNextSibling()) {
                String nn = c.getNodeName();
                if ("w:t".equals(nn)) rt.append(Objects.toString(c.getTextContent(), ""));
                else if ("w:tab".equals(nn)) rt.append("    ");
                else if ("w:br".equals(nn)) rt.append("\n");
            }
            if (rt.length() == 0) continue;
            plain.append(rt);
            runs.add(new TextRun(rt.toString(), bold, italic, underline, color));
        }
        if (plain.toString().trim().isEmpty()) return null;
        paraCounter[0]++;
        plainLines.add(plain.toString());
        return new WordParagraph(heading, align, runs);
    }

    private static WordTable parseWordTable(Element tblEl, List<String> plainLines, int[] paraCounter) {
        List<List<List<WordParagraph>>> rows = new ArrayList<>();
        NodeList trList = tblEl.getElementsByTagName("w:tr");
        for (int r = 0; r < trList.getLength(); r++) {
            if (!(trList.item(r) instanceof Element tr)) continue;
            List<List<WordParagraph>> cells = new ArrayList<>();
            List<String> rowPlain = new ArrayList<>();
            for (Node c = tr.getFirstChild(); c != null; c = c.getNextSibling()) {
                if ("w:tc".equals(c.getNodeName()) && c instanceof Element tc) {
                    List<WordParagraph> cellParas = new ArrayList<>();
                    List<String> cellTexts = new ArrayList<>();
                    NodeList pNodes = tc.getElementsByTagName("w:p");
                    for (int p = 0; p < pNodes.getLength(); p++) {
                        if (pNodes.item(p) instanceof Element pe) {
                            WordParagraph wp = parseWordParagraph(pe, new ArrayList<>(), paraCounter);
                            if (wp != null) cellParas.add(wp);
                            cellTexts.add(Objects.toString(pe.getTextContent(), ""));
                        }
                    }
                    rowPlain.add(String.join(" ", cellTexts).trim());
                    cells.add(cellParas);
                }
            }
            if (!rowPlain.isEmpty()) plainLines.add(String.join("\t", rowPlain));
            rows.add(cells);
        }
        return new WordTable(rows);
    }

    private static int excelColLettersToIndex(String letters) {
        int col = 0;
        for (int i = 0; i < letters.length(); i++) {
            col = col * 26 + (letters.charAt(i) - 'A' + 1);
        }
        return col - 1;
    }

    private static ParsedPreview parseXlsx(Map<String, byte[]> entries, ParsedPreview out) throws Exception {
        List<String> sharedStrings = new ArrayList<>();
        byte[] ssBytes = entries.get("xl/sharedStrings.xml");
        if (ssBytes != null) {
            Document ssDoc = parseXml(ssBytes);
            NodeList siList = ssDoc.getElementsByTagName("si");
            for (int i = 0; i < siList.getLength(); i++) {
                if (!(siList.item(i) instanceof Element si)) continue;
                NodeList tList = si.getElementsByTagName("t");
                StringBuilder s = new StringBuilder();
                for (int j = 0; j < tList.getLength(); j++) {
                    s.append(Objects.toString(tList.item(j).getTextContent(), ""));
                }
                sharedStrings.add(s.toString());
            }
        }

        List<String> sheetNames = new ArrayList<>();
        byte[] wbBytes = entries.get("xl/workbook.xml");
        if (wbBytes != null) {
            Document wbDoc = parseXml(wbBytes);
            NodeList sNodes = wbDoc.getElementsByTagName("sheet");
            for (int i = 0; i < sNodes.getLength(); i++) {
                if (sNodes.item(i) instanceof Element se) {
                    String n = se.getAttribute("name");
                    sheetNames.add(n == null || n.isEmpty() ? "Sheet" + (i + 1) : n);
                }
            }
        }

        List<String> sheetKeys = entries.keySet().stream()
                .filter(k -> k.matches("(?i)^xl/worksheets/sheet\\d+\\.xml$"))
                .sorted(Comparator.comparingInt(k -> {
                    String digits = k.replaceAll("\\D+", "");
                    return digits.isEmpty() ? 0 : Integer.parseInt(digits);
                }))
                .toList();

        List<ExcelSheet> sheets = new ArrayList<>();
        for (int idx = 0; idx < sheetKeys.size(); idx++) {
            Document sDoc = parseXml(entries.get(sheetKeys.get(idx)));
            NodeList rowNodes = sDoc.getElementsByTagName("row");
            List<List<String>> rows = new ArrayList<>();
            int maxCols = 0;
            for (int r = 0; r < Math.min(rowNodes.getLength(), 300); r++) {
                if (!(rowNodes.item(r) instanceof Element rowEl)) continue;
                String rAttr = rowEl.getAttribute("r");
                int rowNum = r + 1;
                if (rAttr != null && !rAttr.isBlank()) {
                    try { rowNum = Integer.parseInt(rAttr); } catch (NumberFormatException ignored) { }
                }
                int rowIndex = Math.max(0, Math.min(299, rowNum - 1));
                while (rows.size() <= rowIndex) rows.add(new ArrayList<>());
                List<String> currentRow = rows.get(rowIndex);

                NodeList cells = rowEl.getElementsByTagName("c");
                for (int c = 0; c < cells.getLength(); c++) {
                    if (!(cells.item(c) instanceof Element cell)) continue;
                    String ref = Objects.toString(cell.getAttribute("r"), "");
                    String letters = ref.replaceAll("[^A-Za-z].*", "").toUpperCase(Locale.ROOT);
                    int colIdx = !letters.isEmpty() ? excelColLettersToIndex(letters) : c;
                    String type = Objects.toString(cell.getAttribute("t"), "");
                    String val = "";
                    if ("inlineStr".equals(type)) {
                        NodeList tNodes = cell.getElementsByTagName("t");
                        StringBuilder sb = new StringBuilder();
                        for (int j = 0; j < tNodes.getLength(); j++) {
                            sb.append(Objects.toString(tNodes.item(j).getTextContent(), ""));
                        }
                        val = sb.toString();
                    } else {
                        NodeList vNodes = cell.getElementsByTagName("v");
                        String rawVal = vNodes.getLength() > 0 ? Objects.toString(vNodes.item(0).getTextContent(), "") : "";
                        if ("s".equals(type)) {
                            try {
                                int sIdx = Integer.parseInt(rawVal);
                                val = (sIdx >= 0 && sIdx < sharedStrings.size()) ? sharedStrings.get(sIdx) : rawVal;
                            } catch (NumberFormatException e) {
                                val = rawVal;
                            }
                        } else if ("b".equals(type)) {
                            val = "1".equals(rawVal) ? "TRUE" : "FALSE";
                        } else {
                            val = rawVal;
                        }
                    }
                    while (currentRow.size() <= colIdx) currentRow.add("");
                    currentRow.set(colIdx, val);
                    if (colIdx + 1 > maxCols) maxCols = colIdx + 1;
                }
            }
            String sName = idx < sheetNames.size() ? sheetNames.get(idx) : "Sheet" + (idx + 1);
            sheets.add(new ExcelSheet(sName, rows, maxCols));
        }

        out.mode = PreviewMode.EXCEL;
        out.excelSheets = sheets;
        if (!sheets.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (List<String> row : sheets.get(0).rows()) {
                sb.append(String.join("\t", row)).append("\n");
            }
            out.plainText = sb.toString();
        }
        return out;
    }

    private static ParsedPreview parseDelimited(byte[] rawBytes, String sep, ParsedPreview out) {
        String text = new String(rawBytes, StandardCharsets.UTF_8);
        String[] rawLines = text.split("\\r?\\n");
        List<List<String>> rows = new ArrayList<>();
        int maxCols = 0;
        for (String line : rawLines) {
            if (line.trim().isEmpty()) continue;
            if (rows.size() >= 300) break;
            String[] parts = line.split(java.util.regex.Pattern.quote(sep), -1);
            List<String> cols = new ArrayList<>();
            for (String p : parts) cols.add(p.replaceAll("^\"|\"$", ""));
            maxCols = Math.max(maxCols, cols.size());
            rows.add(cols);
        }
        out.mode = PreviewMode.EXCEL;
        out.excelSheets = List.of(new ExcelSheet(out.filename, rows, maxCols));
        out.plainText = text;
        return out;
    }

    private static ParsedPreview parsePptx(Map<String, byte[]> entries, ParsedPreview out) throws Exception {
        List<String> slideKeys = entries.keySet().stream()
                .filter(k -> k.matches("(?i)^ppt/slides/slide\\d+\\.xml$"))
                .sorted(Comparator.comparingInt(k -> {
                    String digits = k.replaceAll("\\D+", "");
                    return digits.isEmpty() ? 0 : Integer.parseInt(digits);
                }))
                .toList();

        List<PptSlide> slides = new ArrayList<>();
        List<String> allText = new ArrayList<>();
        for (int i = 0; i < slideKeys.size(); i++) {
            Document sDoc = parseXml(entries.get(slideKeys.get(i)));
            NodeList pNodes = sDoc.getElementsByTagName("a:p");
            List<String> paragraphs = new ArrayList<>();
            for (int p = 0; p < pNodes.getLength(); p++) {
                if (!(pNodes.item(p) instanceof Element pEl)) continue;
                NodeList tNodes = pEl.getElementsByTagName("a:t");
                StringBuilder line = new StringBuilder();
                for (int t = 0; t < tNodes.getLength(); t++) {
                    line.append(Objects.toString(tNodes.item(t).getTextContent(), ""));
                }
                String trimmed = line.toString().trim();
                if (!trimmed.isEmpty()) paragraphs.add(trimmed);
            }
            String title = paragraphs.isEmpty() ? "Slide " + (i + 1) : paragraphs.get(0);
            List<String> bullets = paragraphs.size() > 1 ? paragraphs.subList(1, paragraphs.size()) : List.of();
            slides.add(new PptSlide(title, new ArrayList<>(bullets)));
            allText.add("--- Slide " + (i + 1) + ": " + title + " ---\n" + String.join("\n", bullets));
        }

        out.mode = PreviewMode.PPT;
        out.pptSlides = slides;
        out.plainText = String.join("\n\n", allText);
        return out;
    }

    public static String excelColName(int index) {
        StringBuilder name = new StringBuilder();
        int n = index;
        while (n >= 0) {
            name.insert(0, (char) ((n % 26) + 'A'));
            n = (n / 26) - 1;
        }
        return name.toString();
    }
}
