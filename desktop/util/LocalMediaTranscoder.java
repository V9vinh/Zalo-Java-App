package desktop.util;

import desktop.state.Models;
import desktop.util.FilePreviewParser.ZipItem;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ chuyển mã & kết xuất cục bộ giúp ZChat mở trực tiếp Video, Âm thanh, Ảnh (.webp/...)
 * và tài liệu PDF / Archive ngay bên trong cửa sổ ứng dụng JavaFX.
 */
public final class LocalMediaTranscoder {
    private static final ConcurrentHashMap<String, Object> CACHE_LOCKS = new ConcurrentHashMap<>();
    private static volatile String resolvedFfmpeg = null;
    private static volatile boolean ffmpegChecked = false;

    private static final Set<String> PROACTIVE_VIDEO_EXTS = Set.of(
            "mkv", "webm", "avi", "flv", "wmv", "ts", "m2ts", "3gp", "ogv"
    );
    private static final Set<String> PROACTIVE_AUDIO_EXTS = Set.of(
            "webm", "opus", "ogg", "oga", "flac", "wma", "amr", "mka", "aac"
    );

    public record PdfRenderResult(int totalPages, List<Path> pagePngs, String error) {}

    private LocalMediaTranscoder() {}

    public static boolean needsProactiveVideoTranscode(String filename) {
        return PROACTIVE_VIDEO_EXTS.contains(Models.getExtension(Objects.toString(filename, "")));
    }

    public static boolean needsProactiveAudioTranscode(String filename) {
        return PROACTIVE_AUDIO_EXTS.contains(Models.getExtension(Objects.toString(filename, "")));
    }

    public static String findFfmpegExecutable() {
        if (ffmpegChecked) return resolvedFfmpeg;
        synchronized (LocalMediaTranscoder.class) {
            if (ffmpegChecked) return resolvedFfmpeg;
            List<String> candidates = new ArrayList<>();
            candidates.add("ffmpeg");
            String localApp = System.getenv("LOCALAPPDATA");
            if (localApp != null && !localApp.isBlank()) {
                Path winget = Path.of(localApp, "Microsoft", "WinGet", "Packages");
                if (Files.isDirectory(winget)) {
                    try (var stream = Files.walk(winget, 4)) {
                        stream.filter(p -> p.getFileName().toString().equalsIgnoreCase("ffmpeg.exe"))
                                .findFirst()
                                .ifPresent(p -> candidates.add(p.toAbsolutePath().toString()));
                    } catch (IOException ignored) { }
                }
            }
            candidates.add("C:\\ffmpeg\\bin\\ffmpeg.exe");
            String prog = System.getenv("ProgramFiles");
            if (prog != null) candidates.add(Path.of(prog, "ffmpeg", "bin", "ffmpeg.exe").toString());

            for (String cand : candidates) {
                if (probeExecutable(cand, "-version")) {
                    resolvedFfmpeg = cand;
                    break;
                }
            }
            ffmpegChecked = true;
            return resolvedFfmpeg;
        }
    }

    private static boolean probeExecutable(String cmd, String arg) {
        try {
            Process p = new ProcessBuilder(cmd, arg)
                    .redirectErrorStream(true)
                    .start();
            p.getInputStream().readAllBytes();
            return p.waitFor(4, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static Path ensureJavaFxPlayableVideo(Path src) throws IOException {
        if (src == null || !Files.isRegularFile(src)) throw new IOException("Không tìm thấy tệp video nguồn.");
        String key = fileFingerprint(src);
        Path dir = src.getParent() != null ? src.getParent() : Path.of(System.getProperty("java.io.tmpdir"));
        Path target = dir.resolve("fx_v_" + key + ".mp4");

        Object lock = CACHE_LOCKS.computeIfAbsent(target.toString(), k -> new Object());
        synchronized (lock) {
            if (Files.isRegularFile(target) && Files.size(target) > 0) return target;
            String ffmpeg = findFfmpegExecutable();
            if (ffmpeg == null) {
                throw new IOException("Không tìm thấy ffmpeg trên hệ thống để chuyển đổi video.");
            }
            Path part = dir.resolve("fx_v_" + key + ".part.mp4");
            try {
                // Profile Main level 3.1 + YUV420p (kích thước chẵn) + AAC 44.1kHz stereo được xác thực chạy trên JavaFX MediaPlayer Windows
                List<String> cmd = List.of(
                        ffmpeg, "-y", "-v", "error",
                        "-i", src.toAbsolutePath().toString(),
                        "-c:v", "libx264", "-preset", "veryfast", "-profile:v", "main", "-level", "3.1",
                        "-pix_fmt", "yuv420p",
                        "-vf", "scale='trunc(min(1920,iw)/2)*2':'trunc(ih*min(1,1920/max(iw,1))/2)*2'",
                        "-r", "30",
                        "-c:a", "aac", "-ar", "44100", "-ac", "2",
                        "-movflags", "+faststart",
                        part.toAbsolutePath().toString()
                );
                runProcessOrThrow(cmd, 180, "Chuyển mã video thất bại");
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return target;
            } finally {
                try { Files.deleteIfExists(part); } catch (IOException ignored) { }
            }
        }
    }

    public static Path ensureJavaFxPlayableAudio(Path src) throws IOException {
        if (src == null || !Files.isRegularFile(src)) throw new IOException("Không tìm thấy tệp âm thanh nguồn.");
        String key = fileFingerprint(src);
        Path dir = src.getParent() != null ? src.getParent() : Path.of(System.getProperty("java.io.tmpdir"));
        // PCM WAV 44.1kHz stereo tương thích 100% với JavaFX MediaPlayer trên Windows
        Path target = dir.resolve("fx_a_" + key + ".wav");

        Object lock = CACHE_LOCKS.computeIfAbsent(target.toString(), k -> new Object());
        synchronized (lock) {
            if (Files.isRegularFile(target) && Files.size(target) > 0) return target;
            String ffmpeg = findFfmpegExecutable();
            if (ffmpeg == null) {
                throw new IOException("Không tìm thấy ffmpeg trên hệ thống để chuyển đổi âm thanh.");
            }
            Path part = dir.resolve("fx_a_" + key + ".part.wav");
            try {
                List<String> cmd = List.of(
                        ffmpeg, "-y", "-v", "error",
                        "-i", src.toAbsolutePath().toString(),
                        "-vn", "-ar", "44100", "-ac", "2",
                        part.toAbsolutePath().toString()
                );
                runProcessOrThrow(cmd, 90, "Chuyển mã audio thất bại");
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return target;
            } finally {
                try { Files.deleteIfExists(part); } catch (IOException ignored) { }
            }
        }
    }

    public static Path extractVideoPosterJpg(Path src) {
        if (src == null || !Files.isRegularFile(src)) return null;
        String ffmpeg = findFfmpegExecutable();
        if (ffmpeg == null) return null;
        try {
            String key = fileFingerprint(src);
            Path dir = src.getParent() != null ? src.getParent() : Path.of(System.getProperty("java.io.tmpdir"));
            Path target = dir.resolve("fx_thumb_" + key + ".jpg");
            Object lock = CACHE_LOCKS.computeIfAbsent(target.toString(), k -> new Object());
            synchronized (lock) {
                if (Files.isRegularFile(target) && Files.size(target) > 0) return target;
                Path part = dir.resolve("fx_thumb_" + key + ".part.jpg");
                try {
                    for (String seekPos : List.of("0.3", "0")) {
                        List<String> cmd = List.of(
                                ffmpeg, "-y", "-v", "error",
                                "-ss", seekPos,
                                "-i", src.toAbsolutePath().toString(),
                                "-frames:v", "1",
                                "-vf", "scale='min(640,iw)':-2",
                                "-q:v", "3",
                                part.toAbsolutePath().toString()
                        );
                        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
                        p.getInputStream().readAllBytes();
                        if (p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0
                                && Files.isRegularFile(part) && Files.size(part) > 0) {
                            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                            return target;
                        }
                    }
                } finally {
                    try { Files.deleteIfExists(part); } catch (IOException ignored) { }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    public static byte[] convertImageBytesToPng(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) return null;
        String ffmpeg = findFfmpegExecutable();
        if (ffmpeg == null) return null;
        Path tmpIn = null;
        Path tmpOut = null;
        try {
            tmpIn = Files.createTempFile("zchat-img-in-", ".bin");
            tmpOut = Files.createTempFile("zchat-img-out-", ".png");
            Files.write(tmpIn, rawBytes);
            List<String> cmd = List.of(
                    ffmpeg, "-y", "-v", "error",
                    "-i", tmpIn.toAbsolutePath().toString(),
                    "-frames:v", "1",
                    tmpOut.toAbsolutePath().toString()
            );
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            if (p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0
                    && Files.isRegularFile(tmpOut) && Files.size(tmpOut) > 0) {
                return Files.readAllBytes(tmpOut);
            }
        } catch (Exception ignored) {
        } finally {
            if (tmpIn != null) try { Files.deleteIfExists(tmpIn); } catch (IOException ignored) { }
            if (tmpOut != null) try { Files.deleteIfExists(tmpOut); } catch (IOException ignored) { }
        }
        return null;
    }

    public static PdfRenderResult renderPdfPages(Path pdfPath, Path baseTempDir, int startPageZeroBased, int pageCountLimit) {
        if (pdfPath == null || !Files.isRegularFile(pdfPath)) {
            return new PdfRenderResult(0, List.of(), "Không tìm thấy tệp PDF nguồn.");
        }
        try {
            String key = fileFingerprint(pdfPath);
            Path cacheRoot = (baseTempDir != null ? baseTempDir : pdfPath.getParent())
                    .resolve("pdf_pages_" + key);
            Files.createDirectories(cacheRoot);

            Path scriptPath = cacheRoot.getParent().resolve("zchat_pdf_winrt_v1.ps1");
            ensureWinRtPdfScript(scriptPath);

            String pdfB64 = Base64.getEncoder().encodeToString(pdfPath.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8));
            String dirB64 = Base64.getEncoder().encodeToString(cacheRoot.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8));

            List<String> cmd = List.of(
                    "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-File", scriptPath.toAbsolutePath().toString(),
                    "-PdfPathB64", pdfB64,
                    "-OutDirB64", dirB64,
                    "-StartPage", String.valueOf(Math.max(0, startPageZeroBased)),
                    "-MaxPages", String.valueOf(Math.max(1, pageCountLimit)),
                    "-TargetWidth", "1120"
            );

            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean finished = p.waitFor(90, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return new PdfRenderResult(0, List.of(), "Hết thời gian kết xuất trang PDF.");
            }
            if (p.exitValue() != 0) {
                return new PdfRenderResult(0, List.of(), "Lỗi kết xuất PDF: " + output.trim());
            }

            int totalPages = 0;
            List<Path> pages = new ArrayList<>();
            for (String line : output.split("\\r?\\n")) {
                if (line.startsWith("TOTAL_PAGES=")) {
                    totalPages = Integer.parseInt(line.substring("TOTAL_PAGES=".length()).trim());
                } else if (line.startsWith("PAGE_FILE=")) {
                    String fname = line.substring("PAGE_FILE=".length()).trim();
                    Path png = cacheRoot.resolve(fname);
                    if (Files.isRegularFile(png)) pages.add(png);
                }
            }
            if (pages.isEmpty() && totalPages > 0) {
                return new PdfRenderResult(totalPages, List.of(), "Không có trang PDF nào được xuất ra.");
            }
            return new PdfRenderResult(totalPages, pages, totalPages == 0 ? "Tệp PDF không có trang nào." : null);
        } catch (Exception ex) {
            return new PdfRenderResult(0, List.of(), ex.getMessage());
        }
    }

    private static void ensureWinRtPdfScript(Path scriptPath) throws IOException {
        if (Files.isRegularFile(scriptPath) && Files.size(scriptPath) > 200) return;
        String ps1 = """
                param(
                    [string]$PdfPathB64,
                    [string]$OutDirB64,
                    [int]$StartPage = 0,
                    [int]$MaxPages = 10,
                    [int]$TargetWidth = 1120
                )
                $ErrorActionPreference = 'Stop'
                $PdfPath = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String($PdfPathB64))
                $OutDir = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String($OutDirB64))
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                $asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
                })[0]
                function AwaitWinRt($WinRtTask, $ResultType) {
                    $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)
                    $netTask = $asTask.Invoke($null, @($WinRtTask))
                    $netTask.Wait(-1) | Out-Null
                    return $netTask.Result
                }
                $asTaskAction = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncAction'
                })[0]
                function AwaitWinRtAction($WinRtAction) {
                    $netTask = $asTaskAction.Invoke($null, @($WinRtAction))
                    $netTask.Wait(-1) | Out-Null
                }
                [Windows.Storage.StorageFile, Windows.Storage, ContentType=WindowsRuntime] | Out-Null
                [Windows.Storage.StorageFolder, Windows.Storage, ContentType=WindowsRuntime] | Out-Null
                [Windows.Data.Pdf.PdfDocument, Windows.Data.Pdf, ContentType=WindowsRuntime] | Out-Null
                [Windows.Data.Pdf.PdfPageRenderOptions, Windows.Data.Pdf, ContentType=WindowsRuntime] | Out-Null

                $file = AwaitWinRt ([Windows.Storage.StorageFile]::GetFileFromPathAsync($PdfPath)) ([Windows.Storage.StorageFile])
                $pdfDoc = AwaitWinRt ([Windows.Data.Pdf.PdfDocument]::LoadFromFileAsync($file)) ([Windows.Data.Pdf.PdfDocument])
                $total = [int]$pdfDoc.PageCount
                Write-Output ("TOTAL_PAGES=" + $total)
                if ($total -le 0 -or $StartPage -ge $total) { exit 0 }

                $outFolder = AwaitWinRt ([Windows.Storage.StorageFolder]::GetFolderFromPathAsync($OutDir)) ([Windows.Storage.StorageFolder])
                $end = [Math]::Min($total, $StartPage + $MaxPages)
                for ($i = $StartPage; $i -lt $end; $i++) {
                    $fname = ("page_{0:D4}.png" -f ($i + 1))
                    $destPath = Join-Path $OutDir $fname
                    if (-not ((Test-Path $destPath) -and ((Get-Item $destPath).Length -gt 0))) {
                        $page = $pdfDoc.GetPage([uint32]$i)
                        $opts = New-Object Windows.Data.Pdf.PdfPageRenderOptions
                        $pw = $page.Size.Width
                        $ph = $page.Size.Height
                        if ($pw -gt 0 -and $ph -gt 0) {
                            $opts.DestinationWidth = [uint32]$TargetWidth
                            $opts.DestinationHeight = [uint32][Math]::Max(1, [Math]::Round($ph * ($TargetWidth / $pw)))
                        }
                        $outFile = AwaitWinRt ($outFolder.CreateFileAsync($fname, [Windows.Storage.CreationCollisionOption]::ReplaceExisting)) ([Windows.Storage.StorageFile])
                        $stream = AwaitWinRt ($outFile.OpenAsync([Windows.Storage.FileAccessMode]::ReadWrite)) ([Windows.Storage.Streams.IRandomAccessStream])
                        try {
                            AwaitWinRtAction ($page.RenderToStreamAsync($stream, $opts))
                        } finally {
                            $stream.Dispose()
                            $page.Dispose()
                        }
                    }
                    Write-Output ("PAGE_FILE=" + $fname)
                }
                """;
        Files.writeString(scriptPath, ps1, StandardCharsets.UTF_8);
    }

    public static List<ZipItem> listArchiveEntriesWithTar(byte[] rawBytes, String filename) {
        if (rawBytes == null || rawBytes.length == 0) return List.of();
        Path tmp = null;
        try {
            String ext = Models.getExtension(Objects.toString(filename, ""));
            String suffix = ext.isEmpty() ? ".archive" : "." + ext;
            tmp = Files.createTempFile("zchat-arc-", suffix);
            Files.write(tmp, rawBytes);
            Process p = new ProcessBuilder("tar", "-tvf", tmp.toAbsolutePath().toString())
                    .redirectErrorStream(true)
                    .start();
            String verboseOut = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(25, TimeUnit.SECONDS) || p.exitValue() != 0) {
                return List.of();
            }
            List<ZipItem> out = new ArrayList<>();
            // bsdtar -tvf output ending with size + date + name; also try -tf if line format varies
            Pattern pat = Pattern.compile("^([d\\-l][^\\s]+)\\s+.*?(\\d+)\\s+[A-Z][a-z]{2}\\s+\\d+\\s+[\\d:]+\\s+(.+)$");
            for (String line : verboseOut.split("\\r?\\n")) {
                if (line.isBlank() || out.size() >= 300) continue;
                Matcher m = pat.matcher(line.trim());
                if (m.find()) {
                    boolean dir = m.group(1).startsWith("d") || m.group(3).endsWith("/");
                    long sz = Long.parseLong(m.group(2));
                    out.add(new ZipItem(m.group(3), dir, dir ? "" : Models.formatBytesHuman(sz)));
                } else {
                    boolean dir = line.trim().endsWith("/");
                    out.add(new ZipItem(line.trim(), dir, ""));
                }
            }
            return out;
        } catch (Exception ignored) {
            return List.of();
        } finally {
            if (tmp != null) try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
        }
    }

    private static void runProcessOrThrow(List<String> cmd, int timeoutSeconds, String errPrefix) throws IOException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException(errPrefix + " (hết thời gian chờ)");
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IOException(errPrefix + " (bị ngắt)");
        }
        if (p.exitValue() != 0) {
            throw new IOException(errPrefix + ": " + out.trim());
        }
    }

    private static String fileFingerprint(Path p) {
        try {
            String raw = p.getFileName() + "|" + Files.size(p) + "|" + Files.getLastModifiedTime(p).toMillis();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format("%02x", dig[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(p.toAbsolutePath().toString().hashCode());
        }
    }
}
