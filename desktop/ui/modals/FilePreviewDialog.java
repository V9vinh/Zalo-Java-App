package desktop.ui.modals;

import desktop.net.ZChatNetworkClient;
import desktop.state.Models.MessageItem;
import desktop.ui.ZaloIcons;
import desktop.util.FilePreviewParser;
import desktop.util.FilePreviewParser.*;
import desktop.util.LocalMediaTranscoder;
import desktop.util.LocalMediaTranscoder.PdfRenderResult;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.awt.Desktop;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hộp thoại xem trước nội dung tệp trực tiếp trên Desktop (Word A4, Excel Grid + fx, PowerPoint Slides, ZIP, Code/Text, PDF).
 */
public final class FilePreviewDialog {
    private FilePreviewDialog() {}

    public interface Actions {
        void onSaveFileAs(MessageItem msg);
        void onDownloadFileDirect(MessageItem msg);
        void onToast(String text, String type);
    }

    public static void open(ModalSupport modals, ZChatNetworkClient net, MessageItem msg, Actions actions) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;

        String filename = Objects.toString(msg.filename, "Tệp đính kèm");
        String mime = Objects.toString(msg.mimeType, "").toLowerCase(Locale.ROOT);
        String ext = desktop.state.Models.getExtension(filename);

        String themeClass;
        String toolBadge;
        boolean darkHeader = true;
        if (Set.of("docx", "doc", "rtf").contains(ext)) {
            themeClass = "preview-hdr-word";
            toolBadge = "Công cụ Microsoft Word";
        } else if (Set.of("xlsx", "xls", "csv", "tsv").contains(ext)) {
            themeClass = "preview-hdr-excel";
            toolBadge = "Công cụ Microsoft Excel";
        } else if (Set.of("pptx", "ppt").contains(ext)) {
            themeClass = "preview-hdr-ppt";
            toolBadge = "Công cụ PowerPoint";
        } else if ("pdf".equals(ext) || "application/pdf".equals(mime)) {
            themeClass = "preview-hdr-pdf";
            toolBadge = "Trình đọc PDF trực tiếp";
        } else if (Set.of("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "jar", "apk").contains(ext)) {
            themeClass = "preview-hdr-code";
            toolBadge = "Trình xem Gói nén";
        } else if (("webm".equals(ext) && mime.startsWith("audio/"))
                || mime.startsWith("audio/")
                || Set.of("mp3", "wav", "ogg", "oga", "opus", "m4a", "aac", "flac", "wma", "amr", "mka").contains(ext)) {
            themeClass = "preview-hdr-code";
            toolBadge = "Trình phát Âm thanh";
        } else if (mime.startsWith("video/")
                || Set.of("mp4", "m4v", "webm", "mov", "mkv", "avi", "flv", "wmv", "3gp", "ts", "ogv").contains(ext)) {
            themeClass = "preview-hdr-code";
            toolBadge = "Trình phát Video";
        } else if (mime.startsWith("image/")
                || Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif", "heic", "tif", "tiff", "ico").contains(ext)) {
            themeClass = "preview-hdr-word";
            toolBadge = "Trình xem Hình ảnh";
        } else {
            themeClass = "preview-hdr-code";
            toolBadge = "Trình xem Mã nguồn & Tệp";
        }

        StackPane backdrop = new StackPane();
        backdrop.getStyleClass().add("modal-backdrop");
        backdrop.setPadding(new Insets(18));

        VBox modalBox = new VBox();
        modalBox.getStyleClass().add("modal-card");
        modalBox.setMaxWidth(1100);
        modalBox.setPrefWidth(1020);
        modalBox.setMaxHeight(780);
        modalBox.setPrefHeight(700);

        // Header
        HBox hdr = new HBox(12);
        hdr.getStyleClass().add(themeClass);
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setPadding(new Insets(12, 18, 12, 18));

        Node icon = ZaloIcons.fileTypeBadge(mime, filename, 34, 40);
        VBox titleCol = new VBox(2);
        HBox.setHgrow(titleCol, Priority.ALWAYS);
        Label tLbl = new Label(filename);
        tLbl.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-text-fill: " + (darkHeader ? "#ffffff;" : "#081c36;"));
        List<String> metaParts = new ArrayList<>();
        metaParts.add(toolBadge);
        if (msg.fileSize != null && !msg.fileSize.isBlank()) metaParts.add(msg.fileSize);
        if (msg.from != null && !msg.from.isBlank()) metaParts.add("Người gửi: " + msg.from);
        Label subLbl = new Label(String.join(" · ", metaParts));
        subLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: " + (darkHeader ? "rgba(255,255,255,0.82);" : "#758398;"));
        titleCol.getChildren().addAll(tLbl, subLbl);

        final String[] copyableText = {""};
        Button copyBtn = new Button("Sao chép nội dung");
        copyBtn.getStyleClass().add("gm-btn");
        copyBtn.setVisible(false);
        copyBtn.setManaged(false);
        copyBtn.setOnAction(e -> {
            if (!copyableText[0].isEmpty()) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(copyableText[0]);
                Clipboard.getSystemClipboard().setContent(cc);
                actions.onToast("Đã sao chép nội dung tệp vào bộ nhớ tạm!", "success");
            }
        });

        Button saveAsBtn = new Button("Lưu vào...");
        saveAsBtn.getStyleClass().add("gm-btn");
        saveAsBtn.setOnAction(e -> actions.onSaveFileAs(msg));

        Button dlBtn = new Button("Tải xuống");
        dlBtn.getStyleClass().add("btn-primary");
        dlBtn.setStyle("-fx-padding: 5px 12px; -fx-font-size: 12px;");
        dlBtn.setOnAction(e -> actions.onDownloadFileDirect(msg));

        final MediaPlayer[] activePlayer = {null};
        final boolean[] closedFlag = {false};
        Runnable closeAndDispose = () -> {
            closedFlag[0] = true;
            if (activePlayer[0] != null) {
                try { activePlayer[0].stop(); activePlayer[0].dispose(); } catch (Exception ignored) { }
                activePlayer[0] = null;
            }
            modals.closeLayer(backdrop);
        };

        Button closeBtn = new Button("×");
        closeBtn.setStyle("-fx-background-color: transparent; -fx-font-size: 22px; -fx-text-fill: #ffffff; -fx-cursor: hand;");
        closeBtn.setOnAction(e -> closeAndDispose.run());

        hdr.getChildren().addAll(icon, titleCol, copyBtn, saveAsBtn, dlBtn, closeBtn);

        StackPane bodyWrap = new StackPane();
        bodyWrap.setStyle("-fx-background-color: #e8ecf2;");
        VBox.setVgrow(bodyWrap, Priority.ALWAYS);
        Label loading = new Label("Đang khởi tạo công cụ xem tệp...");
        loading.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #334155;");
        bodyWrap.getChildren().add(loading);

        modalBox.getChildren().addAll(hdr, bodyWrap);
        backdrop.getChildren().add(modalBox);
        backdrop.setOnMouseClicked(e -> {
            if (e.getTarget() == backdrop) closeAndDispose.run();
        });
        modals.showNodeOverlay(backdrop);

        PreviewMode quickMode = detectQuickStreamMode(ext, mime);
        if (quickMode != null) {
            ParsedPreview quick = new ParsedPreview();
            quick.mode = quickMode;
            quick.filename = filename;
            quick.ext = ext;
            quick.mimeType = mime;
            bodyWrap.getChildren().setAll(renderPreviewBody(quick, msg, net, actions, copyableText, activePlayer, closedFlag));
            return;
        }

        net.fetchFileBytes(msg.fileId).thenAccept(bytes -> {
            try {
                ParsedPreview parsed = FilePreviewParser.parse(bytes, filename, mime);
                javafx.application.Platform.runLater(() -> {
                    if (closedFlag[0]) return;
                    copyableText[0] = Objects.toString(parsed.plainText, "");
                    if (!copyableText[0].isEmpty() && (parsed.mode == PreviewMode.WORD
                            || parsed.mode == PreviewMode.EXCEL
                            || parsed.mode == PreviewMode.PPT
                            || parsed.mode == PreviewMode.TEXT
                            || parsed.mode == PreviewMode.UNSUPPORTED)) {
                        copyBtn.setVisible(true);
                        copyBtn.setManaged(true);
                    }
                    bodyWrap.getChildren().setAll(renderPreviewBody(parsed, msg, net, actions, copyableText, activePlayer, closedFlag));
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> {
                    if (closedFlag[0]) return;
                    Label err = new Label("Lỗi giải mã tệp: " + ex.getMessage());
                    err.setStyle("-fx-text-fill: #ef4444; -fx-font-weight: 600;");
                    bodyWrap.getChildren().setAll(err);
                });
            }
        }).exceptionally(ex -> {
            javafx.application.Platform.runLater(() -> {
                if (closedFlag[0]) return;
                Label err = new Label("Lỗi tải xem trước: " + ex.getMessage());
                err.setStyle("-fx-text-fill: #ef4444; -fx-font-weight: 600;");
                bodyWrap.getChildren().setAll(err);
            });
            return null;
        });
    }

    private static PreviewMode detectQuickStreamMode(String ext, String mime) {
        if ("pdf".equals(ext) || "application/pdf".equals(mime)) return PreviewMode.PDF;
        if (mime.startsWith("image/") || Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif", "heic", "tif", "tiff", "ico").contains(ext)) {
            return PreviewMode.IMAGE;
        }
        if ("webm".equals(ext) && mime.startsWith("audio/")) return PreviewMode.AUDIO;
        if (mime.startsWith("video/") || Set.of("mp4", "m4v", "webm", "mov", "mkv", "avi", "flv", "wmv", "3gp", "ts", "ogv").contains(ext)) {
            return PreviewMode.VIDEO;
        }
        if (mime.startsWith("audio/") || Set.of("mp3", "wav", "ogg", "oga", "opus", "m4a", "aac", "flac", "wma", "amr", "mka").contains(ext)) {
            return PreviewMode.AUDIO;
        }
        return null;
    }

    // [CHAT - File] Điều phối xem trước đa định dạng: Word / Excel / PowerPoint / Archive / Code / PDF / Audio / Image / Video
    private static Node renderPreviewBody(ParsedPreview parsed, MessageItem msg, ZChatNetworkClient net,
                                          Actions actions, String[] copyableText, MediaPlayer[] activePlayer,
                                          boolean[] closedFlag) {
        return switch (parsed.mode) {
            case WORD -> buildWordView(parsed);
            case EXCEL -> buildExcelView(parsed, copyableText);
            case PPT -> buildPptView(parsed);
            case ZIP -> buildZipView(parsed);
            case TEXT -> buildCodeView(parsed);
            case PDF -> buildPdfView(msg, net, actions, closedFlag);
            case AUDIO -> buildAudioView(msg, net, actions, activePlayer, closedFlag);
            case IMAGE -> buildImageView(msg, net);
            case VIDEO -> buildVideoView(msg, net, actions, activePlayer, closedFlag);
            default -> buildUnsupportedView(msg, parsed, actions);
        };
    }

    private static Node buildWordView(ParsedPreview parsed) {
        VBox root = new VBox();
        int wordCount = parsed.plainText.isBlank() ? 0 : parsed.plainText.trim().split("\\s+").length;

        VBox pageBox = new VBox(8);
        pageBox.getStyleClass().add("word-page");
        pageBox.setMaxWidth(820);
        pageBox.setPrefWidth(820);

        for (WordBlock block : parsed.wordBlocks) {
            if (block instanceof WordParagraphBlock pb) {
                WordParagraph p = pb.paragraph();
                TextFlow flow = new TextFlow();
                flow.setLineSpacing(4);
                double baseSize = switch (p.headingTag()) {
                    case "h1" -> 22;
                    case "h2" -> 18;
                    case "h3" -> 15.5;
                    default -> 14.5;
                };
                for (TextRun r : p.runs()) {
                    Text t = new Text(r.text());
                    StringBuilder st = new StringBuilder();
                    st.append("-fx-font-family: 'Times New Roman', serif; -fx-font-size: ").append(baseSize).append("px;");
                    if (r.bold() || !"p".equals(p.headingTag())) st.append(" -fx-font-weight: bold;");
                    if (r.italic()) st.append(" -fx-font-style: italic;");
                    if (r.underline()) st.append(" -fx-underline: true;");
                    String col = r.hexColor() != null ? r.hexColor()
                            : switch (p.headingTag()) {
                        case "h1" -> "#1e3a8a";
                        case "h2" -> "#1e40af";
                        case "h3" -> "#1d4ed8";
                        default -> "#111827";
                    };
                    st.append(" -fx-fill: ").append(col).append(";");
                    t.setStyle(st.toString());
                    flow.getChildren().add(t);
                }
                if ("center".equals(p.align())) flow.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
                else if ("right".equals(p.align())) flow.setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
                else if ("justify".equals(p.align())) flow.setTextAlignment(javafx.scene.text.TextAlignment.JUSTIFY);
                pageBox.getChildren().add(flow);
            } else if (block instanceof WordTableBlock tb) {
                GridPane gp = new GridPane();
                gp.setStyle("-fx-border-color: #94a3b8; -fx-border-width: 1px;");
                int rIdx = 0;
                for (List<List<WordParagraph>> row : tb.table().rows()) {
                    int cIdx = 0;
                    for (List<WordParagraph> cell : row) {
                        VBox cellBox = new VBox(2);
                        cellBox.setPadding(new Insets(6, 10, 6, 10));
                        cellBox.setStyle("-fx-border-color: #94a3b8; -fx-border-width: 0.5px;");
                        for (WordParagraph cp : cell) {
                            StringBuilder sb = new StringBuilder();
                            cp.runs().forEach(r -> sb.append(r.text()));
                            Label cl = new Label(sb.toString());
                            cl.setWrapText(true);
                            cellBox.getChildren().add(cl);
                        }
                        gp.add(cellBox, cIdx++, rIdx);
                    }
                    rIdx++;
                }
                pageBox.getChildren().add(gp);
            }
        }
        if (pageBox.getChildren().isEmpty()) {
            Label empty = new Label("(Tài liệu Word trống)");
            empty.setStyle("-fx-text-fill: #94a3b8;");
            pageBox.getChildren().add(empty);
        }

        StackPane holder = new StackPane(pageBox);
        holder.setPadding(new Insets(22, 18, 28, 18));
        holder.setStyle("-fx-background-color: #e3e7ee;");
        ScrollPane canvas = new ScrollPane(holder);
        canvas.setFitToWidth(true);
        VBox.setVgrow(canvas, Priority.ALWAYS);

        HBox toolbar = new HBox(10);
        toolbar.getStyleClass().add("office-toolbar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        Label infoLbl = new Label("Chế độ Tài liệu Word (Document View)  |  " + parsed.paraCount + " đoạn văn · " + wordCount + " từ");
        infoLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #4a586e; -fx-font-weight: 600;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Button z85 = toolBtn("85%", () -> { pageBox.setScaleX(0.85); pageBox.setScaleY(0.85); });
        Button z100 = toolBtn("100%", () -> { pageBox.setScaleX(1.0); pageBox.setScaleY(1.0); });
        Button z120 = toolBtn("120%", () -> { pageBox.setScaleX(1.2); pageBox.setScaleY(1.2); });
        Button printBtn = toolBtn("In tài liệu", () -> {
            PrinterJob job = PrinterJob.createPrinterJob();
            if (job != null && job.showPrintDialog(pageBox.getScene().getWindow())) {
                if (job.printPage(pageBox)) job.endJob();
            }
        });
        toolbar.getChildren().addAll(infoLbl, sp, new Label("Thu phóng:"), z85, z100, z120, printBtn);

        root.getChildren().addAll(toolbar, canvas);
        return root;
    }

    private static Node buildExcelView(ParsedPreview parsed, String[] copyableText) {
        VBox root = new VBox();
        List<ExcelSheet> sheets = parsed.excelSheets;
        if (sheets.isEmpty()) {
            Label empty = new Label("Bảng tính Excel trống");
            empty.setStyle("-fx-padding: 32px; -fx-text-fill: #64748b;");
            return empty;
        }

        // Formula bar
        HBox formulaBar = new HBox(8);
        formulaBar.setAlignment(Pos.CENTER_LEFT);
        formulaBar.setPadding(new Insets(6, 12, 6, 12));
        formulaBar.setStyle("-fx-background-color: #f9fbfd; -fx-border-color: #d5dde8; -fx-border-width: 0 0 1px 0;");
        Label cellRefLbl = new Label("A1");
        cellRefLbl.setMinWidth(58);
        cellRefLbl.setAlignment(Pos.CENTER);
        cellRefLbl.setStyle("-fx-background-color: #fff; -fx-border-color: #cbd5e1; -fx-border-radius: 4px; -fx-padding: 3px 8px; -fx-font-weight: 700; -fx-font-family: 'Consolas', monospace;");
        Label fxLbl = new Label("fx");
        fxLbl.setStyle("-fx-font-style: italic; -fx-font-weight: 700; -fx-text-fill: #107c41; -fx-font-family: serif;");
        Label formulaValLbl = new Label("");
        formulaValLbl.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(formulaValLbl, Priority.ALWAYS);
        formulaValLbl.setStyle("-fx-background-color: #fff; -fx-border-color: #cbd5e1; -fx-border-radius: 4px; -fx-padding: 3px 10px; -fx-min-height: 25px;");
        Label dimsLbl = new Label("");
        dimsLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #64748b;");
        formulaBar.getChildren().addAll(cellRefLbl, fxLbl, formulaValLbl, dimsLbl);

        ScrollPane gridScroll = new ScrollPane();
        VBox.setVgrow(gridScroll, Priority.ALWAYS);
        HBox sheetTabsBar = new HBox(4);
        sheetTabsBar.setPadding(new Insets(6, 12, 6, 12));
        sheetTabsBar.setStyle("-fx-background-color: #f1f3f6; -fx-border-color: #d0d7e2; -fx-border-width: 1px 0 0 0;");

        final int[] activeIdx = {0};
        final Label[] selectedCellRef = {null};

        Runnable[] renderSheet = new Runnable[1];
        renderSheet[0] = () -> {
            ExcelSheet sheet = sheets.get(activeIdx[0]);
            List<List<String>> rows = sheet.rows();
            int maxCols = Math.max(8, sheet.maxCols());
            int totalRows = Math.max(20, rows.size());

            StringBuilder tsv = new StringBuilder();
            for (List<String> r : rows) tsv.append(String.join("\t", r)).append("\n");
            copyableText[0] = tsv.toString();

            dimsLbl.setText(rows.size() + " hàng × " + Math.max(sheet.maxCols(), maxCols) + " cột");
            String firstVal = (!rows.isEmpty() && !rows.get(0).isEmpty()) ? rows.get(0).get(0) : "";
            cellRefLbl.setText("A1");
            formulaValLbl.setText(firstVal);

            GridPane gp = new GridPane();
            gp.setStyle("-fx-background-color: #ffffff;");
            Label corner = new Label("");
            corner.setMinSize(44, 26);
            corner.setPrefSize(44, 26);
            corner.setStyle("-fx-background-color: #e2e8f0; -fx-border-color: #d4d8df; -fx-border-width: 0.5px;");
            gp.add(corner, 0, 0);

            for (int c = 0; c < maxCols; c++) {
                Label ch = new Label(FilePreviewParser.excelColName(c));
                ch.setMinSize(105, 26);
                ch.setPrefSize(105, 26);
                ch.setAlignment(Pos.CENTER);
                ch.setStyle("-fx-background-color: #f1f3f6; -fx-border-color: #d4d8df; -fx-border-width: 0.5px; -fx-font-weight: 700; -fx-text-fill: #334155;");
                gp.add(ch, c + 1, 0);
            }

            for (int r = 0; r < totalRows; r++) {
                Label rh = new Label(String.valueOf(r + 1));
                rh.setMinSize(44, 26);
                rh.setPrefSize(44, 26);
                rh.setAlignment(Pos.CENTER);
                rh.setStyle("-fx-background-color: #f1f3f6; -fx-border-color: #d4d8df; -fx-border-width: 0.5px; -fx-font-weight: 600; -fx-text-fill: #475569;");
                gp.add(rh, 0, r + 1);

                List<String> rowData = r < rows.size() ? rows.get(r) : List.of();
                for (int c = 0; c < maxCols; c++) {
                    String val = c < rowData.size() ? Objects.toString(rowData.get(c), "") : "";
                    String ref = FilePreviewParser.excelColName(c) + (r + 1);
                    boolean isNum = !val.isEmpty() && val.matches("-?\\d+(\\.\\d+)?");

                    Label cell = new Label(val);
                    cell.setMinSize(105, 26);
                    cell.setPrefSize(105, 26);
                    cell.setPadding(new Insets(3, 8, 3, 8));
                    cell.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                    String baseStyle = "-fx-background-color: #ffffff; -fx-border-color: #d4d8df; -fx-border-width: 0.5px; -fx-font-size: 12.5px; -fx-text-fill: "
                            + (isNum ? "#0369a1;" : "#0f172a;");
                    cell.setStyle(baseStyle);
                    cell.setOnMouseClicked(e -> {
                        if (selectedCellRef[0] != null) {
                            selectedCellRef[0].setStyle((String) selectedCellRef[0].getUserData());
                        }
                        selectedCellRef[0] = cell;
                        cell.setUserData(baseStyle);
                        cell.setStyle("-fx-background-color: #ecfdf5; -fx-border-color: #107c41; -fx-border-width: 1.8px; -fx-font-size: 12.5px; -fx-text-fill: "
                                + (isNum ? "#0369a1;" : "#0f172a;"));
                        cellRefLbl.setText(ref);
                        formulaValLbl.setText(val);
                    });
                    gp.add(cell, c + 1, r + 1);
                }
            }
            gridScroll.setContent(gp);

            sheetTabsBar.getChildren().clear();
            for (int i = 0; i < sheets.size(); i++) {
                final int idx = i;
                boolean act = idx == activeIdx[0];
                Button tb = new Button(sheets.get(i).name());
                tb.setStyle(act
                        ? "-fx-background-color: #ffffff; -fx-text-fill: #107c41; -fx-font-weight: 700; -fx-font-size: 12px; -fx-border-color: #d0d7e2 #d0d7e2 #107c41 #d0d7e2; -fx-border-width: 1px 1px 2px 1px; -fx-padding: 5px 14px; -fx-cursor: hand;"
                        : "-fx-background-color: transparent; -fx-text-fill: #475569; -fx-font-weight: 600; -fx-font-size: 12px; -fx-padding: 5px 14px; -fx-cursor: hand;");
                tb.setOnAction(e -> {
                    activeIdx[0] = idx;
                    renderSheet[0].run();
                });
                sheetTabsBar.getChildren().add(tb);
            }
        };
        renderSheet[0].run();

        root.getChildren().addAll(formulaBar, gridScroll, sheetTabsBar);
        return root;
    }

    private static Node buildPptView(ParsedPreview parsed) {
        VBox root = new VBox();
        List<PptSlide> slides = parsed.pptSlides;
        if (slides.isEmpty()) {
            Label empty = new Label("Bản trình chiếu PowerPoint trống");
            empty.setStyle("-fx-padding: 32px; -fx-text-fill: #64748b;");
            return empty;
        }

        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(8, 16, 8, 16));
        toolbar.setStyle("-fx-background-color: #1f1f1f; -fx-border-color: #383838; -fx-border-width: 0 0 1px 0;");
        Label slideCounter = new Label("Slide 1 / " + slides.size());
        slideCounter.setStyle("-fx-text-fill: #e5e5e5; -fx-font-weight: 700;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        Button prevBtn = new Button("◀ Slide trước");
        prevBtn.setStyle("-fx-background-color: #2d2d2d; -fx-text-fill: #fff; -fx-border-color: #444; -fx-border-radius: 5px; -fx-cursor: hand;");
        Button nextBtn = new Button("Slide tiếp ▶");
        nextBtn.setStyle("-fx-background-color: #2d2d2d; -fx-text-fill: #fff; -fx-border-color: #444; -fx-border-radius: 5px; -fx-cursor: hand;");
        toolbar.getChildren().addAll(slideCounter, sp, prevBtn, nextBtn);

        HBox workspace = new HBox();
        workspace.setStyle("-fx-background-color: #262626;");
        VBox.setVgrow(workspace, Priority.ALWAYS);

        VBox thumbsBox = new VBox(8);
        thumbsBox.setPadding(new Insets(12));
        thumbsBox.setStyle("-fx-background-color: #1f1f1f;");
        ScrollPane sideScroll = new ScrollPane(thumbsBox);
        sideScroll.setFitToWidth(true);
        sideScroll.setPrefWidth(200);
        sideScroll.setMinWidth(200);
        sideScroll.setStyle("-fx-background: #1f1f1f; -fx-background-color: #1f1f1f;");

        VBox slideCard = new VBox(12);
        slideCard.setAlignment(Pos.CENTER_LEFT);
        slideCard.setMaxWidth(760);
        slideCard.setPrefSize(760, 428);
        slideCard.setPadding(new Insets(40, 52, 40, 52));
        slideCard.setStyle("-fx-background-color: linear-gradient(to bottom right, #ffffff, #f8fafc); -fx-background-radius: 10px; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.45), 32, 0.1, 0, 10);");

        StackPane stage = new StackPane(slideCard);
        stage.setPadding(new Insets(24));
        HBox.setHgrow(stage, Priority.ALWAYS);

        final int[] activeIdx = {0};
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            int idx = activeIdx[0];
            slideCounter.setText("Slide " + (idx + 1) + " / " + slides.size());
            prevBtn.setDisable(idx <= 0);
            nextBtn.setDisable(idx >= slides.size() - 1);

            thumbsBox.getChildren().clear();
            for (int i = 0; i < slides.size(); i++) {
                final int target = i;
                PptSlide s = slides.get(i);
                VBox th = new VBox(3);
                th.setPadding(new Insets(9));
                th.setStyle(i == idx
                        ? "-fx-background-color: #3a2a22; -fx-border-color: #f97316; -fx-border-width: 2px; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;"
                        : "-fx-background-color: #2d2d2d; -fx-border-color: transparent; -fx-border-width: 2px; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;");
                Label num = new Label("Slide " + (i + 1));
                num.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #fb923c;");
                Label ttl = new Label(s.title());
                ttl.setStyle("-fx-font-size: 11.5px; -fx-font-weight: 600; -fx-text-fill: #e5e5e5;");
                th.getChildren().addAll(num, ttl);
                th.setOnMouseClicked(e -> { activeIdx[0] = target; render[0].run(); });
                thumbsBox.getChildren().add(th);
            }

            PptSlide cur = slides.get(idx);
            slideCard.getChildren().clear();
            Label title = new Label(cur.title());
            title.setWrapText(true);
            title.setStyle("-fx-font-size: 26px; -fx-font-weight: 800; -fx-text-fill: #c2410c;");
            slideCard.getChildren().add(title);
            if (cur.lines().isEmpty()) {
                Label emptyLine = new Label("(Slide không có văn bản)");
                emptyLine.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 15px;");
                slideCard.getChildren().add(emptyLine);
            } else {
                for (String line : cur.lines()) {
                    Label bl = new Label("• " + line);
                    bl.setWrapText(true);
                    bl.setStyle("-fx-font-size: 16px; -fx-text-fill: #1e293b;");
                    slideCard.getChildren().add(bl);
                }
            }
        };
        prevBtn.setOnAction(e -> { if (activeIdx[0] > 0) { activeIdx[0]--; render[0].run(); } });
        nextBtn.setOnAction(e -> { if (activeIdx[0] < slides.size() - 1) { activeIdx[0]++; render[0].run(); } });
        render[0].run();

        workspace.getChildren().addAll(sideScroll, stage);
        root.getChildren().addAll(toolbar, workspace);
        return root;
    }

    private static Node buildZipView(ParsedPreview parsed) {
        VBox box = new VBox(4);
        box.setPadding(new Insets(16, 22, 16, 22));
        box.setStyle("-fx-background-color: #ffffff;");
        Label title = new Label("Danh sách tệp bên trong gói nén (" + parsed.zipEntries.size() + " mục):");
        title.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #4a586e; -fx-padding: 0 0 8px 0;");
        box.getChildren().add(title);

        if (parsed.zipEntries.isEmpty()) {
            box.getChildren().add(new Label("Tệp ZIP rỗng"));
        } else {
            for (ZipItem item : parsed.zipEntries) {
                HBox row = new HBox(10);
                row.setPadding(new Insets(7, 10, 7, 10));
                row.setStyle("-fx-border-color: #f0f3f8; -fx-border-width: 0 0 1px 0;");
                Label n = new Label((item.dir() ? "[Thư mục] " : "") + item.name());
                n.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 13px; -fx-text-fill: #172033;");
                HBox.setHgrow(n, Priority.ALWAYS);
                Label s = new Label(item.dir() ? "Thư mục" : item.size());
                s.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 12.5px; -fx-text-fill: #758398;");
                row.getChildren().addAll(n, s);
                box.getChildren().add(row);
            }
        }
        ScrollPane sp = new ScrollPane(box);
        sp.setFitToWidth(true);
        return sp;
    }

    private static Node buildCodeView(ParsedPreview parsed) {
        VBox root = new VBox();
        String content = Objects.toString(parsed.plainText, "");
        String[] lines = content.split("\\r?\\n", -1);
        String lang = (parsed.ext == null || parsed.ext.isEmpty()) ? "TEXT" : parsed.ext.toUpperCase(Locale.ROOT);

        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(8, 16, 8, 16));
        toolbar.setStyle("-fx-background-color: #181825; -fx-border-color: #313244; -fx-border-width: 0 0 1px 0;");

        Label langBadge = new Label(lang);
        langBadge.setStyle("-fx-background-color: #313244; -fx-text-fill: #89b4fa; -fx-padding: 2px 8px; -fx-background-radius: 4px; -fx-font-weight: 700; -fx-font-family: 'Consolas', monospace;");
        Label stats = new Label(lines.length + " dòng · " + content.length() + " ký tự" + (parsed.truncated ? " · Đang hiển thị 512 KB đầu tiên" : ""));
        stats.setStyle("-fx-text-fill: #a6adc8; -fx-font-size: 12px;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        ToggleButton wrapBtn = new ToggleButton("⇄ Tự động xuống dòng");
        wrapBtn.setStyle("-fx-background-color: #313244; -fx-text-fill: #cdd6f4; -fx-border-color: #45475a; -fx-border-radius: 5px; -fx-background-radius: 5px; -fx-font-size: 12px; -fx-cursor: hand;");
        toolbar.getChildren().addAll(langBadge, stats, sp, wrapBtn);

        StringBuilder lineNums = new StringBuilder();
        for (int i = 1; i <= lines.length; i++) {
            lineNums.append(i).append('\n');
        }
        Label lineGutter = new Label(lineNums.toString());
        lineGutter.setAlignment(Pos.TOP_RIGHT);
        lineGutter.setPadding(new Insets(14, 12, 14, 12));
        lineGutter.setStyle("-fx-background-color: #181825; -fx-text-fill: #6c7086; -fx-font-family: 'Consolas', monospace; -fx-font-size: 13px; -fx-border-color: #313244; -fx-border-width: 0 1px 0 0;");

        TextFlow codeFlow = buildSyntaxHighlightedFlow(content, parsed.ext);
        codeFlow.setPadding(new Insets(14, 18, 14, 18));

        HBox codePane = new HBox(lineGutter, codeFlow);
        codePane.setStyle("-fx-background-color: #1e1e2e;");
        HBox.setHgrow(codeFlow, Priority.ALWAYS);

        ScrollPane codeScroll = new ScrollPane(codePane);
        codeScroll.setStyle("-fx-background: #1e1e2e; -fx-background-color: #1e1e2e;");
        VBox.setVgrow(codeScroll, Priority.ALWAYS);
        wrapBtn.setOnAction(e -> codeScroll.setFitToWidth(wrapBtn.isSelected()));

        root.getChildren().addAll(toolbar, codeScroll);
        return root;
    }

    private static TextFlow buildSyntaxHighlightedFlow(String text, String ext) {
        TextFlow flow = new TextFlow();
        flow.setLineSpacing(3.5);
        Set<String> codeExts = Set.of("java","js","jsx","ts","tsx","py","c","cpp","h","hpp","cs","go","rs","php","rb","kt","swift","sql","json","xml","html","css");
        if (!codeExts.contains(Objects.toString(ext, "").toLowerCase(Locale.ROOT))) {
            Text t = new Text(text);
            t.setStyle("-fx-fill: #cdd6f4; -fx-font-family: 'Consolas', monospace; -fx-font-size: 13px;");
            flow.getChildren().add(t);
            return flow;
        }
        Pattern pat = Pattern.compile(
                "(//[^\\n]*|#[^\\n]*)|(@[A-Za-z_][A-Za-z0-9_]*)|\\b(public|private|protected|class|interface|enum|extends|implements|static|final|void|int|long|double|float|boolean|char|byte|String|var|let|const|function|async|await|return|if|else|for|while|do|switch|case|break|continue|try|catch|finally|throw|throws|new|this|super|import|package|from|export|default|null|true|false|SELECT|FROM|WHERE|INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|TABLE|JOIN|LEFT|RIGHT|INNER|ORDER|BY|GROUP|LIMIT)\\b"
        );
        Matcher m = pat.matcher(text);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                Text plain = new Text(text.substring(last, m.start()));
                plain.setStyle("-fx-fill: #cdd6f4; -fx-font-family: 'Consolas', monospace; -fx-font-size: 13px;");
                flow.getChildren().add(plain);
            }
            Text tok = new Text(m.group(0));
            String color = m.group(1) != null ? "#6c7086" : (m.group(2) != null ? "#f9e2af" : "#cba6f7");
            tok.setStyle("-fx-fill: " + color + "; -fx-font-family: 'Consolas', monospace; -fx-font-size: 13px;"
                    + (m.group(3) != null ? " -fx-font-weight: bold;" : ""));
            flow.getChildren().add(tok);
            last = m.end();
        }
        if (last < text.length()) {
            Text plain = new Text(text.substring(last));
            plain.setStyle("-fx-fill: #cdd6f4; -fx-font-family: 'Consolas', monospace; -fx-font-size: 13px;");
            flow.getChildren().add(plain);
        }
        return flow;
    }

    // [CHAT - File] Trình đọc PDF trực tiếp ngay trong ZChat (WinRT PdfDocument -> trang ảnh sắc nét, thu phóng, tải nối tiếp)
    private static Node buildPdfView(MessageItem msg, ZChatNetworkClient net, Actions actions, boolean[] closedFlag) {
        VBox root = new VBox();

        HBox toolbar = new HBox(10);
        toolbar.getStyleClass().add("office-toolbar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        Label infoLbl = new Label("Đang tải và kết xuất các trang PDF...");
        infoLbl.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #4a586e; -fx-font-weight: 600;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        final double[] pageWidth = {760.0};
        final List<ImageView> renderedViews = new ArrayList<>();
        java.util.function.DoubleConsumer applyZoom = w -> {
            pageWidth[0] = w;
            for (ImageView iv : renderedViews) iv.setFitWidth(w);
        };

        Button z75 = toolBtn("75%", () -> applyZoom.accept(600));
        Button z100 = toolBtn("100%", () -> applyZoom.accept(760));
        Button z125 = toolBtn("125%", () -> applyZoom.accept(940));
        Button loadMoreBtn = new Button("Tải thêm trang");
        loadMoreBtn.getStyleClass().add("btn-primary");
        loadMoreBtn.setVisible(false);
        loadMoreBtn.setManaged(false);
        Button openExtBtn = toolBtn("Mở app ngoài", () -> net.fetchToTempFile(msg.fileId, msg.filename).thenAccept(p -> {
            try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(p.toFile()); }
            catch (Exception ex) { javafx.application.Platform.runLater(() -> actions.onToast("Không mở được PDF: " + ex.getMessage(), "error")); }
        }));

        toolbar.getChildren().addAll(infoLbl, sp, new Label("Thu phóng:"), z75, z100, z125, loadMoreBtn, openExtBtn);

        VBox pagesCol = new VBox(16);
        pagesCol.setAlignment(Pos.TOP_CENTER);
        pagesCol.setPadding(new Insets(20, 18, 28, 18));
        Label loadingBanner = new Label("Đang mở tài liệu PDF trực tiếp trong ZChat...");
        loadingBanner.setStyle("-fx-font-size: 13.5px; -fx-text-fill: #334155; -fx-font-weight: 600;");
        pagesCol.getChildren().add(loadingBanner);

        ScrollPane canvas = new ScrollPane(pagesCol);
        canvas.setFitToWidth(true);
        canvas.setStyle("-fx-background: #d9dfe9; -fx-background-color: #d9dfe9;");
        VBox.setVgrow(canvas, Priority.ALWAYS);

        root.getChildren().addAll(toolbar, canvas);

        final int batchSize = 8;
        final int[] loadedCount = {0};
        final int[] totalCount = {0};
        final Path[] cachedPdfPath = {null};
        final boolean[] loadingBatch = {false};

        java.util.function.Consumer<Integer> loadBatch = startIdx -> {
            if (closedFlag[0] || loadingBatch[0] || cachedPdfPath[0] == null) return;
            loadingBatch[0] = true;
            loadMoreBtn.setDisable(true);
            infoLbl.setText("Đang kết xuất trang " + (startIdx + 1) + "...");

            java.util.concurrent.CompletableFuture.supplyAsync(() ->
                    LocalMediaTranscoder.renderPdfPages(cachedPdfPath[0], net.getMediaTempDir(), startIdx, batchSize)
            ).thenAccept(res -> javafx.application.Platform.runLater(() -> {
                loadingBatch[0] = false;
                loadMoreBtn.setDisable(false);
                if (closedFlag[0]) return;
                if (res.error() != null && res.pagePngs().isEmpty()) {
                    infoLbl.setText("Không kết xuất được trang PDF.");
                    Label err = new Label("Không thể hiển thị PDF nội bộ (" + res.error() + "). Bạn có thể bấm \"Mở app ngoài\".");
                    err.setWrapText(true);
                    err.setStyle("-fx-text-fill: #b91c1c; -fx-font-weight: 600;");
                    pagesCol.getChildren().setAll(err, openExtBtn);
                    return;
                }
                if (startIdx == 0) pagesCol.getChildren().clear();
                totalCount[0] = res.totalPages();
                for (int i = 0; i < res.pagePngs().size(); i++) {
                    Path png = res.pagePngs().get(i);
                    int pageNo = startIdx + i + 1;
                    try {
                        Image img = new Image(png.toUri().toString());
                        ImageView iv = new ImageView(img);
                        iv.setPreserveRatio(true);
                        iv.setSmooth(true);
                        iv.setFitWidth(pageWidth[0]);
                        renderedViews.add(iv);

                        VBox pageCard = new VBox(6);
                        pageCard.setAlignment(Pos.CENTER);
                        pageCard.setStyle("-fx-background-color: #ffffff; -fx-padding: 6px; -fx-effect: dropshadow(gaussian, rgba(15,23,42,0.18), 14, 0, 0, 4);");
                        pageCard.getChildren().add(iv);
                        Label pgLbl = new Label("Trang " + pageNo + " / " + totalCount[0]);
                        pgLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #475569; -fx-font-weight: 600;");
                        pagesCol.getChildren().addAll(pageCard, pgLbl);
                    } catch (Exception ignored) { }
                }
                loadedCount[0] = Math.max(loadedCount[0], startIdx + res.pagePngs().size());
                infoLbl.setText("Tài liệu PDF · Đang hiển thị " + loadedCount[0] + " / " + totalCount[0] + " trang");
                int remaining = totalCount[0] - loadedCount[0];
                if (remaining > 0) {
                    loadMoreBtn.setText("Tải thêm " + Math.min(batchSize, remaining) + " trang (còn " + remaining + ")");
                    loadMoreBtn.setVisible(true);
                    loadMoreBtn.setManaged(true);
                } else {
                    loadMoreBtn.setVisible(false);
                    loadMoreBtn.setManaged(false);
                }
            }));
        };

        loadMoreBtn.setOnAction(e -> loadBatch.accept(loadedCount[0]));

        net.fetchToTempFile(msg.fileId, msg.filename).thenAccept(p -> {
            cachedPdfPath[0] = p;
            javafx.application.Platform.runLater(() -> loadBatch.accept(0));
        }).exceptionally(ex -> {
            javafx.application.Platform.runLater(() -> {
                if (closedFlag[0]) return;
                infoLbl.setText("Tải PDF thất bại.");
                pagesCol.getChildren().setAll(new Label("Lỗi tải tệp PDF: " + ex.getMessage()));
            });
            return null;
        });

        return root;
    }

    // [CHAT - Sound] Trình phát Audio trực tiếp trong cửa sổ xem trước tệp (tự chuyển mã Opus/WebM/OGG/FLAC)
    private static Node buildAudioView(MessageItem msg, ZChatNetworkClient net, Actions actions,
                                       MediaPlayer[] activePlayer, boolean[] closedFlag) {
        VBox box = new VBox(14);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(34));
        box.setMaxWidth(540);
        box.setMaxHeight(350);
        box.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 14px; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.08), 16, 0, 0, 4);");

        Node ico = ZaloIcons.strokeIcon(ZaloIcons.P_MUSIC, 44, Color.web("#8b6ff7"), 1.8);
        Label title = new Label(Objects.toString(msg.filename, "Audio"));
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Label timeLbl = new Label("Đang tải âm thanh...");
        timeLbl.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #64748b;");

        Slider seek = new Slider(0, 100, 0);
        seek.setPrefWidth(380);
        Button playBtn = new Button("Phát");
        playBtn.getStyleClass().add("btn-primary");
        Button openExtBtn = new Button("Mở trình phát ngoài");
        openExtBtn.getStyleClass().add("gm-btn");
        HBox ctrlRow = new HBox(10, playBtn, openExtBtn);
        ctrlRow.setAlignment(Pos.CENTER);

        box.getChildren().addAll(ico, title, seek, timeLbl, ctrlRow);

        final java.util.function.BiConsumer<Path, Boolean>[] mountAudio = new java.util.function.BiConsumer[1];
        java.util.function.Consumer<Path> transcodeAndPlay = rawPath -> {
            if (closedFlag[0]) return;
            javafx.application.Platform.runLater(() -> timeLbl.setText("Đang chuẩn hóa codec âm thanh để phát trong ZChat..."));
            java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return LocalMediaTranscoder.ensureJavaFxPlayableAudio(rawPath);
                } catch (Exception ex) {
                    throw new java.util.concurrent.CompletionException(ex);
                }
            }).thenAccept(wavPath -> javafx.application.Platform.runLater(() -> {
                if (!closedFlag[0]) mountAudio[0].accept(wavPath, false);
            })).exceptionally(ex -> {
                javafx.application.Platform.runLater(() -> {
                    if (!closedFlag[0]) timeLbl.setText("Không thể chuyển mã âm thanh — hãy bấm \"Mở trình phát ngoài\".");
                });
                return null;
            });
        };

        mountAudio[0] = (audioPath, allowFallback) -> {
            if (closedFlag[0]) return;
            if (activePlayer[0] != null) {
                try { activePlayer[0].stop(); activePlayer[0].dispose(); } catch (Exception ignored) { }
                activePlayer[0] = null;
            }
            try {
                Media media = new Media(audioPath.toUri().toString());
                MediaPlayer mp = new MediaPlayer(media);
                activePlayer[0] = mp;
                final boolean[] dragging = {false};
                final boolean[] handledErr = {false};
                Runnable failHandler = () -> {
                    if (handledErr[0] || closedFlag[0]) return;
                    handledErr[0] = true;
                    try { mp.dispose(); } catch (Exception ignored) { }
                    if (activePlayer[0] == mp) activePlayer[0] = null;
                    if (allowFallback) transcodeAndPlay.accept(audioPath);
                    else timeLbl.setText("Codec audio không phát trực tiếp được — hãy bấm \"Mở trình phát ngoài\".");
                };
                seek.setOnMousePressed(e -> dragging[0] = true);
                seek.setOnMouseReleased(e -> {
                    dragging[0] = false;
                    if (mp.getTotalDuration() != null) {
                        mp.seek(javafx.util.Duration.millis((seek.getValue() / 100.0) * mp.getTotalDuration().toMillis()));
                    }
                });
                mp.setOnReady(() -> {
                    if (closedFlag[0]) { mp.dispose(); return; }
                    double tot = mp.getTotalDuration().toSeconds();
                    timeLbl.setText("0:00 / " + fmtTimeSec(tot));
                    mp.play();
                    playBtn.setText("Tạm dừng");
                });
                mp.currentTimeProperty().addListener((o, ov, nv) -> {
                    if (mp.getTotalDuration() == null) return;
                    double tot = mp.getTotalDuration().toSeconds();
                    double cur = nv.toSeconds();
                    if (!dragging[0] && tot > 0) seek.setValue((cur / tot) * 100.0);
                    timeLbl.setText(fmtTimeSec(cur) + " / " + fmtTimeSec(tot));
                });
                mp.setOnEndOfMedia(() -> {
                    mp.stop();
                    seek.setValue(0);
                    playBtn.setText("Phát lại");
                });
                media.setOnError(failHandler);
                mp.setOnError(failHandler);
                playBtn.setOnAction(e -> {
                    if (mp.getStatus() == MediaPlayer.Status.PLAYING) {
                        mp.pause();
                        playBtn.setText("Tiếp tục");
                    } else {
                        mp.play();
                        playBtn.setText("Tạm dừng");
                    }
                });
            } catch (Exception ex) {
                if (allowFallback) transcodeAndPlay.accept(audioPath);
                else timeLbl.setText("Không thể phát âm thanh trực tiếp — hãy bấm \"Mở trình phát ngoài\".");
            }
        };

        net.fetchToTempFile(msg.fileId, msg.filename).thenAccept(p -> javafx.application.Platform.runLater(() -> {
            if (closedFlag[0]) return;
            openExtBtn.setOnAction(ev -> {
                try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(p.toFile()); }
                catch (Exception ex) { actions.onToast("Không mở được audio: " + ex.getMessage(), "error"); }
            });
            if (LocalMediaTranscoder.needsProactiveAudioTranscode(msg.filename)) {
                transcodeAndPlay.accept(p);
            } else {
                mountAudio[0].accept(p, true);
            }
        }));
        return box;
    }

    // [CHAT - Image] Xem trước Hình ảnh trực tiếp từ bảng Tài nguyên
    private static Node buildImageView(MessageItem msg, ZChatNetworkClient net) {
        StackPane wrap = new StackPane();
        wrap.setStyle("-fx-background-color: #0f172a; -fx-padding: 18px;");
        Label loading = new Label("Đang tải hình ảnh...");
        loading.setStyle("-fx-text-fill: #cbd5e1;");
        wrap.getChildren().add(loading);
        net.loadImage(msg.fileId).thenAccept(img -> javafx.application.Platform.runLater(() -> {
            if (img == null || img.isError()) {
                loading.setText("Không thể tải hình ảnh.");
                return;
            }
            ImageView iv = new ImageView(img);
            iv.setPreserveRatio(true);
            iv.setFitWidth(940);
            iv.setFitHeight(560);
            wrap.getChildren().setAll(iv);
        }));
        return wrap;
    }

    // [CHAT - Video] Trình phát Video trực tiếp từ bảng Xem trước tệp (tự chuyển mã H.264 Main + AAC)
    private static Node buildVideoView(MessageItem msg, ZChatNetworkClient net, Actions actions,
                                       MediaPlayer[] activePlayer, boolean[] closedFlag) {
        StackPane wrap = new StackPane();
        wrap.setStyle("-fx-background-color: #0f172a; -fx-padding: 16px;");
        Label status = new Label("Đang tải video...");
        status.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 13.5px;");
        wrap.getChildren().add(status);

        final java.util.function.BiConsumer<Path, Boolean>[] mountVideo = new java.util.function.BiConsumer[1];
        java.util.function.Consumer<Path> transcodeAndPlay = rawPath -> {
            if (closedFlag[0]) return;
            javafx.application.Platform.runLater(() -> {
                status.setText("Đang chuẩn hóa codec video để phát trực tiếp trong ZChat...");
                wrap.getChildren().setAll(status);
            });
            java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return LocalMediaTranscoder.ensureJavaFxPlayableVideo(rawPath);
                } catch (Exception ex) {
                    throw new java.util.concurrent.CompletionException(ex);
                }
            }).thenAccept(fxPath -> javafx.application.Platform.runLater(() -> {
                if (!closedFlag[0]) mountVideo[0].accept(fxPath, false);
            })).exceptionally(ex -> {
                javafx.application.Platform.runLater(() -> {
                    if (closedFlag[0]) return;
                    Button extFallback = toolBtn("Mở trình phát ngoài", () -> {
                        try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(rawPath.toFile()); }
                        catch (Exception e2) { actions.onToast("Không mở được video: " + e2.getMessage(), "error"); }
                    });
                    VBox errBox = new VBox(10,
                            new Label("Không phát được video nội bộ (" + Objects.toString(ex.getMessage(), "Codec không hỗ trợ") + ").") {{
                                setStyle("-fx-text-fill: #e2e8f0;");
                                setWrapText(true);
                            }},
                            extFallback);
                    errBox.setAlignment(Pos.CENTER);
                    wrap.getChildren().setAll(errBox);
                });
                return null;
            });
        };

        mountVideo[0] = (vidPath, allowFallback) -> {
            if (closedFlag[0]) return;
            if (activePlayer[0] != null) {
                try { activePlayer[0].stop(); activePlayer[0].dispose(); } catch (Exception ignored) { }
                activePlayer[0] = null;
            }
            try {
                Media media = new Media(vidPath.toUri().toString());
                MediaPlayer mp = new MediaPlayer(media);
                activePlayer[0] = mp;
                MediaView mv = new MediaView(mp);
                mv.setPreserveRatio(true);
                mv.setFitWidth(900);
                mv.setFitHeight(480);

                Button playBtn = new Button("Tạm dừng");
                playBtn.getStyleClass().add("btn-primary");
                Slider seek = new Slider(0, 100, 0);
                HBox.setHgrow(seek, Priority.ALWAYS);
                Label timeLbl = new Label("0:00");
                timeLbl.setStyle("-fx-text-fill: #e2e8f0;");
                Button extBtn = new Button("Mở ngoài");
                extBtn.getStyleClass().add("gm-btn");
                extBtn.setOnAction(e -> {
                    try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(vidPath.toFile()); }
                    catch (Exception ex) { actions.onToast("Không mở được video: " + ex.getMessage(), "error"); }
                });

                final boolean[] dragging = {false};
                final boolean[] handledErr = {false};
                Runnable failHandler = () -> {
                    if (handledErr[0] || closedFlag[0]) return;
                    handledErr[0] = true;
                    try { mp.dispose(); } catch (Exception ignored) { }
                    if (activePlayer[0] == mp) activePlayer[0] = null;
                    if (allowFallback) transcodeAndPlay.accept(vidPath);
                    else wrap.getChildren().setAll(new VBox(10,
                            new Label("Codec video không phát trực tiếp được trên JavaFX.") {{ setStyle("-fx-text-fill: #e2e8f0;"); }},
                            extBtn) {{ setAlignment(Pos.CENTER); }});
                };

                seek.setOnMousePressed(e -> dragging[0] = true);
                seek.setOnMouseReleased(e -> {
                    dragging[0] = false;
                    if (mp.getTotalDuration() != null) {
                        mp.seek(javafx.util.Duration.millis((seek.getValue() / 100.0) * mp.getTotalDuration().toMillis()));
                    }
                });
                playBtn.setOnAction(e -> {
                    if (mp.getStatus() == MediaPlayer.Status.PLAYING) {
                        mp.pause();
                        playBtn.setText("Phát");
                    } else {
                        mp.play();
                        playBtn.setText("Tạm dừng");
                    }
                });
                mp.currentTimeProperty().addListener((o, ov, nv) -> {
                    if (mp.getTotalDuration() == null) return;
                    double tot = mp.getTotalDuration().toSeconds();
                    double cur = nv.toSeconds();
                    if (!dragging[0] && tot > 0) seek.setValue((cur / tot) * 100.0);
                    timeLbl.setText(fmtTimeSec(cur) + " / " + fmtTimeSec(tot));
                });
                mp.setOnEndOfMedia(() -> {
                    mp.stop();
                    seek.setValue(0);
                    playBtn.setText("Phát");
                });
                mp.setOnReady(() -> { if (!closedFlag[0]) mp.play(); });
                media.setOnError(failHandler);
                mp.setOnError(failHandler);

                HBox bar = new HBox(10, playBtn, seek, timeLbl, extBtn);
                bar.setAlignment(Pos.CENTER_LEFT);
                bar.setMaxWidth(860);
                bar.setPadding(new Insets(8, 12, 8, 12));
                bar.setStyle("-fx-background-color: rgba(30,41,59,0.85); -fx-background-radius: 8px;");
                VBox col = new VBox(10, mv, bar);
                col.setAlignment(Pos.CENTER);
                wrap.getChildren().setAll(col);
            } catch (Exception ex) {
                if (allowFallback) transcodeAndPlay.accept(vidPath);
                else status.setText("Không thể phát video trực tiếp: " + ex.getMessage());
            }
        };

        net.fetchToTempFile(msg.fileId, msg.filename).thenAccept(p -> javafx.application.Platform.runLater(() -> {
            if (closedFlag[0]) return;
            if (LocalMediaTranscoder.needsProactiveVideoTranscode(msg.filename)) {
                transcodeAndPlay.accept(p);
            } else {
                mountVideo[0].accept(p, true);
            }
        }));
        return wrap;
    }

    private static String fmtTimeSec(double s) {
        if (Double.isNaN(s) || Double.isInfinite(s) || s < 0) return "0:00";
        int tot = (int) Math.floor(s);
        return (tot / 60) + ":" + String.format("%02d", tot % 60);
    }

    private static Node buildUnsupportedView(MessageItem msg, ParsedPreview parsed, Actions actions) {
        VBox root = new VBox(12);
        root.setPadding(new Insets(18));
        root.setStyle("-fx-background-color: #ffffff;");

        HBox topCard = new HBox(14);
        topCard.setAlignment(Pos.CENTER_LEFT);
        topCard.setPadding(new Insets(14, 16, 14, 16));
        topCard.setStyle("-fx-background-color: #f8fafc; -fx-border-color: #e2e8f0; -fx-border-radius: 10px; -fx-background-radius: 10px;");
        VBox meta = new VBox(3);
        HBox.setHgrow(meta, Priority.ALWAYS);
        Label nameLbl = new Label(Objects.toString(msg.filename, "File"));
        nameLbl.setStyle("-fx-font-size: 15px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Label infoLbl = new Label("Tệp nhị phân (" + Objects.toString(msg.fileSize, "không rõ kích thước") + ") — đang hiển thị bảng kiểm tra Hex & ASCII trực tiếp bên dưới.");
        infoLbl.setWrapText(true);
        infoLbl.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #475569;");
        meta.getChildren().addAll(nameLbl, infoLbl);
        Button dlBtn = new Button("Tải xuống máy");
        dlBtn.getStyleClass().add("btn-primary");
        dlBtn.setOnAction(e -> actions.onDownloadFileDirect(msg));
        topCard.getChildren().addAll(ZaloIcons.fileTypeBadge(msg.mimeType, msg.filename, 42, 48), meta, dlBtn);

        TextArea hexArea = new TextArea(Objects.toString(parsed.plainText, "(Không có dữ liệu xem trước)"));
        hexArea.setEditable(false);
        hexArea.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 12.5px; -fx-control-inner-background: #1e1e2e; -fx-text-fill: #cdd6f4;");
        VBox.setVgrow(hexArea, Priority.ALWAYS);

        root.getChildren().addAll(topCard, hexArea);
        return root;
    }

    private static Button toolBtn(String text, Runnable onClick) {
        Button b = new Button(text);
        b.getStyleClass().add("gm-btn");
        b.setOnAction(e -> onClick.run());
        return b;
    }
}
