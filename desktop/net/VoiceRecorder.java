package desktop.net;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import javax.sound.sampled.*;
import java.io.*;
import java.util.function.IntConsumer;

/**
 * Bộ ghi âm giọng nói bằng Java Sound API (PCM 16kHz 16-bit mono WAV),
 * phát trực tiếp được trên cả JavaFX MediaPlayer và trình duyệt web.
 */
public class VoiceRecorder {
    private static final AudioFormat FORMAT = new AudioFormat(16000.0f, 16, 1, true, false);

    private TargetDataLine line;
    private ByteArrayOutputStream pcmBuffer;
    private volatile boolean recording = false;
    private Thread captureThread;
    private Timeline timer;
    private int seconds = 0;

    public boolean isRecording() {
        return recording;
    }

    public void start(IntConsumer onTickSeconds) throws LineUnavailableException {
        if (recording) return;
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, FORMAT);
        if (!AudioSystem.isLineSupported(info)) {
            throw new LineUnavailableException("Microphone không hỗ trợ định dạng PCM 16kHz.");
        }
        line = (TargetDataLine) AudioSystem.getLine(info);
        line.open(FORMAT);
        line.start();

        pcmBuffer = new ByteArrayOutputStream();
        recording = true;
        seconds = 0;
        onTickSeconds.accept(0);

        captureThread = new Thread(() -> {
            byte[] buf = new byte[4096];
            while (recording) {
                int read = line.read(buf, 0, buf.length);
                if (read > 0) {
                    synchronized (pcmBuffer) {
                        pcmBuffer.write(buf, 0, read);
                    }
                }
            }
        }, "zchat-voice-recorder");
        captureThread.setDaemon(true);
        captureThread.start();

        timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            seconds++;
            onTickSeconds.accept(seconds);
        }));
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
    }

    public byte[] stopAndGetWavBytes() {
        stopInternal();
        if (pcmBuffer == null) return new byte[0];
        byte[] pcm;
        synchronized (pcmBuffer) {
            pcm = pcmBuffer.toByteArray();
        }
        if (pcm.length == 0) return new byte[0];

        try (ByteArrayInputStream bais = new ByteArrayInputStream(pcm);
             AudioInputStream ais = new AudioInputStream(bais, FORMAT, pcm.length / FORMAT.getFrameSize());
             ByteArrayOutputStream wavOut = new ByteArrayOutputStream()) {
            AudioSystem.write(ais, AudioFileFormat.Type.WAVE, wavOut);
            return wavOut.toByteArray();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    public void cancel() {
        stopInternal();
        pcmBuffer = null;
    }

    private void stopInternal() {
        recording = false;
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        if (line != null) {
            try { line.stop(); } catch (Exception ignored) { }
            try { line.close(); } catch (Exception ignored) { }
            line = null;
        }
        if (captureThread != null) {
            try { captureThread.join(300); } catch (InterruptedException ignored) { }
            captureThread = null;
        }
    }
}
