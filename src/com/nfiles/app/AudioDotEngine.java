package com.nfiles.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Pure Java zero-permission audio engine for Quick Peek Audio DotMatrix Player.
 * Primary path decodes MP3, M4A/AAC, OPUS, OGG, FLAC, WAV, AMR, MKA, etc. into PCM
 * via MediaExtractor + MediaCodec + AudioTrack and runs a real-time 1024-point Radix-2 FFT
 * directly on the decoded PCM samples (zero RECORD_AUDIO permission required).
 * Automatically falls back to MediaPlayer if a container/codec cannot use raw PCM output.
 */
final class AudioDotEngine {

    static final int FFT_SIZE = 1024;
    static final int BAND_COUNT = 16;

    interface Listener {
        void onPrepared(long durationMs, int sampleRateHz, int bitrateKbps, boolean realFft);
        void onStateChanged(boolean playing);
        void onPosition(long positionMs, long durationMs);
        void onSpectrum(float[] bands16);
        void onCompleted();
        void onError(String message);
    }

    private static final float[] HANN = new float[FFT_SIZE];
    private static final int[] BIT_REV = new int[FFT_SIZE];
    private static final float[] FFT_RE = new float[FFT_SIZE];
    private static final float[] FFT_IM = new float[FFT_SIZE];
    private static final float[] SPECTRUM_TMP = new float[BAND_COUNT];
    private static final Object FFT_LOCK = new Object();

    static {
        for (int i = 0; i < FFT_SIZE; i++) {
            HANN[i] = (float) (0.5 * (1.0 - Math.cos((2.0 * Math.PI * i) / (FFT_SIZE - 1))));
            BIT_REV[i] = Integer.reverse(i) >>> (32 - 10);
        }
    }

    private final Context appCtx;
    private final AudioManager audioManager;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object stateLock = new Object();

    private Thread workerThread;
    private volatile boolean released = false;
    private volatile boolean prepared = false;
    private volatile boolean playing = false;
    private volatile boolean completed = false;
    private volatile boolean useFallbackPlayer = false;
    private volatile long pendingSeekMs = -1L;

    private volatile long durationMs = 0L;
    private volatile long positionMs = 0L;
    private volatile int sampleRateHz = 44100;
    private volatile int bitrateKbps = 0;
    private volatile int channelCount = 2;
    private volatile int pcmEncoding = AudioFormat.ENCODING_PCM_16BIT;

    private AudioFocusRequest focusRequest;
    private AudioTrack activeTrack;
    private MediaPlayer fallbackPlayer;
    private Runnable fallbackPollRunnable;
    private volatile long fallbackTrackOffsetMs = 0L;

    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            mainHandler.post(this::pause);
        }
    };

    AudioDotEngine(Context ctx, Listener listener) {
        this.appCtx = ctx.getApplicationContext();
        this.audioManager = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
        this.listener = listener;
    }

    void prepare(String path) {
        release();
        synchronized (stateLock) {
            released = false;
            prepared = false;
            playing = false;
            completed = false;
            useFallbackPlayer = false;
            pendingSeekMs = -1L;
            durationMs = 0L;
            positionMs = 0L;
        }
        workerThread = new Thread(() -> runEngine(path), "nfiles-audio-fft");
        workerThread.setPriority(Thread.NORM_PRIORITY + 1);
        workerThread.start();
    }

    boolean isPlaying() {
        return playing && !released;
    }

    long getDurationMs() {
        return durationMs;
    }

    long getPositionMs() {
        return positionMs;
    }

    boolean isRealFftActive() {
        return !useFallbackPlayer;
    }

    void togglePlayPause() {
        if (released || !prepared) return;
        if (playing) pause();
        else play();
    }

    void play() {
        if (released || !prepared) return;
        if (!requestAudioFocus()) return;

        if (useFallbackPlayer) {
            MediaPlayer mp = fallbackPlayer;
            if (mp == null) return;
            try {
                if (completed) {
                    completed = false;
                    mp.seekTo(0);
                    positionMs = 0L;
                }
                mp.start();
                playing = true;
                scheduleFallbackPoll();
                notifyStateChanged(true);
            } catch (Throwable t) {
                notifyError(t.getMessage());
            }
            return;
        }

        synchronized (stateLock) {
            if (released) return;
            if (completed) {
                completed = false;
                pendingSeekMs = 0L;
                positionMs = 0L;
            }
            playing = true;
            AudioTrack tr = activeTrack;
            if (tr != null && tr.getState() == AudioTrack.STATE_INITIALIZED) {
                try {
                    tr.play();
                } catch (Throwable ignored) {
                }
            }
            stateLock.notifyAll();
        }
        notifyStateChanged(true);
    }

    void pause() {
        if (!playing) return;
        abandonAudioFocus();

        if (useFallbackPlayer) {
            MediaPlayer mp = fallbackPlayer;
            if (mp != null) {
                try {
                    if (mp.isPlaying()) mp.pause();
                    positionMs = Math.max(0L, mp.getCurrentPosition());
                } catch (Throwable ignored) {
                }
            }
            playing = false;
            mainHandler.removeCallbacksAndMessages(null);
            notifyStateChanged(false);
            notifySpectrumZero();
            return;
        }

        synchronized (stateLock) {
            playing = false;
            AudioTrack tr = activeTrack;
            if (tr != null && tr.getState() == AudioTrack.STATE_INITIALIZED) {
                try {
                    tr.pause();
                } catch (Throwable ignored) {
                }
            }
            stateLock.notifyAll();
        }
        notifyStateChanged(false);
        notifySpectrumZero();
    }

    void seekTo(long targetMs) {
        if (released || !prepared) return;
        long clamped = Math.max(0L, durationMs > 0L ? Math.min(durationMs, targetMs) : targetMs);
        completed = false;
        positionMs = clamped;
        notifyPosition(clamped, durationMs);

        if (useFallbackPlayer) {
            MediaPlayer mp = fallbackPlayer;
            if (mp != null) {
                try {
                    mp.seekTo((int) clamped);
                } catch (Throwable ignored) {
                }
            }
            return;
        }

        synchronized (stateLock) {
            pendingSeekMs = clamped;
            AudioTrack tr = activeTrack;
            if (tr != null && tr.getState() == AudioTrack.STATE_INITIALIZED) {
                try {
                    tr.pause();
                    tr.flush();
                    if (playing) tr.play();
                } catch (Throwable ignored) {
                }
            }
            stateLock.notifyAll();
        }
    }

    void seekBy(long deltaMs) {
        seekTo(positionMs + deltaMs);
    }

    void release() {
        Thread threadToJoin;
        MediaPlayer mp;
        synchronized (stateLock) {
            released = true;
            playing = false;
            prepared = false;
            pendingSeekMs = -1L;
            threadToJoin = workerThread;
            workerThread = null;
            mp = fallbackPlayer;
            fallbackPlayer = null;
            stateLock.notifyAll();
        }
        abandonAudioFocus();
        mainHandler.removeCallbacksAndMessages(null);
        if (mp != null) {
            try { mp.stop(); } catch (Throwable ignored) {}
            try { mp.release(); } catch (Throwable ignored) {}
        }
        if (threadToJoin != null && threadToJoin != Thread.currentThread()) {
            threadToJoin.interrupt();
        }
    }

    // ============================================================
    // PRIMARY PATH: MEDIAEXTRACTOR + MEDIACODEC + AUDIOTRACK + FFT
    // ============================================================
    private void runEngine(String path) {
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        AudioTrack track = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(path);

            int trackIdx = -1;
            MediaFormat inputFormat = null;
            String mime = null;
            int trackCount = extractor.getTrackCount();
            for (int i = 0; i < trackCount; i++) {
                MediaFormat fmt = extractor.getTrackFormat(i);
                String m = fmt.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) {
                    trackIdx = i;
                    inputFormat = fmt;
                    mime = m;
                    break;
                }
            }
            if (trackIdx < 0 || inputFormat == null || mime == null) {
                throw new IllegalStateException("No audio track found");
            }
            extractor.selectTrack(trackIdx);

            sampleRateHz = inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            channelCount = inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                durationMs = Math.max(0L, inputFormat.getLong(MediaFormat.KEY_DURATION) / 1000L);
            }
            if (inputFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                bitrateKbps = Math.max(0, inputFormat.getInteger(MediaFormat.KEY_BIT_RATE) / 1000);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                pcmEncoding = inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING);
            } else {
                pcmEncoding = AudioFormat.ENCODING_PCM_16BIT;
            }

            final boolean rawPcmMode = "audio/raw".equalsIgnoreCase(mime);
            if (!rawPcmMode) {
                codec = MediaCodec.createDecoderByType(mime);
                codec.configure(inputFormat, null, null, 0);
                codec.start();
            } else {
                track = createAudioTrack(sampleRateHz, channelCount);
                synchronized (stateLock) {
                    activeTrack = track;
                }
            }

            if (released) return;
            prepared = true;
            final long prepDur = durationMs;
            final int prepSr = sampleRateHz;
            final int prepBr = bitrateKbps;
            mainHandler.post(() -> {
                if (!released && listener != null) {
                    listener.onPrepared(prepDur, prepSr, prepBr, true);
                }
            });

            if (rawPcmMode) {
                track = decodeRawLoop(extractor, track);
            } else {
                track = decodeCodecLoop(extractor, codec, track);
            }
        } catch (Throwable primaryErr) {
            if (released) return;
            try {
                tryFallbackMediaPlayer(path);
            } catch (Throwable fallbackErr) {
                notifyError(primaryErr.getMessage());
            }
        } finally {
            synchronized (stateLock) {
                if (activeTrack == track) activeTrack = null;
            }
            if (track != null) {
                try { track.pause(); } catch (Throwable ignored) {}
                try { track.flush(); } catch (Throwable ignored) {}
                try { track.release(); } catch (Throwable ignored) {}
            }
            if (codec != null) {
                try { codec.stop(); } catch (Throwable ignored) {}
                try { codec.release(); } catch (Throwable ignored) {}
            }
            if (extractor != null) {
                try { extractor.release(); } catch (Throwable ignored) {}
            }
        }
    }

    private AudioTrack decodeCodecLoop(MediaExtractor extractor, MediaCodec codec, AudioTrack initialTrack) {
        AudioTrack track = initialTrack;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inputEos = false;
        boolean outputEos = false;

        float[] monoRing = new float[FFT_SIZE * 2];
        int monoCount = 0;
        short[] chunkShorts = new short[FFT_SIZE * 2];
        float[] bandsOut = new float[BAND_COUNT];
        long lastPosEmitMs = 0L;
        long lastSpecEmitMs = 0L;

        while (!released) {
            // Handle pause cleanly without burning CPU
            synchronized (stateLock) {
                while (!released && !playing && pendingSeekMs < 0L) {
                    try {
                        stateLock.wait();
                    } catch (InterruptedException ie) {
                        if (released) return track;
                    }
                }
                if (released) return track;
                if (pendingSeekMs >= 0L) {
                    long seekUs = pendingSeekMs * 1000L;
                    pendingSeekMs = -1L;
                    extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                    codec.flush();
                    inputEos = false;
                    outputEos = false;
                    monoCount = 0;
                    if (track != null && track.getState() == AudioTrack.STATE_INITIALIZED) {
                        track.pause();
                        track.flush();
                        if (playing) track.play();
                    }
                    continue;
                }
            }

            if (!playing) continue;

            if (!inputEos) {
                int inIdx = codec.dequeueInputBuffer(8000L);
                if (inIdx >= 0) {
                    ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                    if (inBuf != null) {
                        int size = extractor.readSampleData(inBuf, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEos = true;
                        } else {
                            long ptsUs = extractor.getSampleTime();
                            codec.queueInputBuffer(inIdx, 0, size, ptsUs, 0);
                            extractor.advance();
                        }
                    }
                }
            }

            int outIdx = codec.dequeueOutputBuffer(info, 8000L);
            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat outFmt = codec.getOutputFormat();
                int newSr = outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                        ? outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : sampleRateHz;
                int newCh = outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                        ? outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : channelCount;
                int newEnc = pcmEncoding;
                if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    newEnc = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING);
                }
                if (track == null || newSr != sampleRateHz || newCh != channelCount) {
                    if (track != null) {
                        try { track.pause(); } catch (Throwable ignored) {}
                        try { track.release(); } catch (Throwable ignored) {}
                    }
                    sampleRateHz = Math.max(8000, newSr);
                    channelCount = Math.max(1, newCh);
                    track = createAudioTrack(sampleRateHz, channelCount);
                    synchronized (stateLock) {
                        activeTrack = track;
                    }
                    if (playing) track.play();
                }
                pcmEncoding = newEnc;
            } else if (outIdx >= 0) {
                boolean isEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if (outBuf != null) {
                        if (track == null) {
                            track = createAudioTrack(sampleRateHz, channelCount);
                            synchronized (stateLock) {
                                activeTrack = track;
                            }
                            if (playing) track.play();
                        }

                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        outBuf.order(ByteOrder.LITTLE_ENDIAN);

                        int inCh = Math.max(1, channelCount);
                        int outCh = Math.min(2, inCh);
                        int bytesPerSample = bytesPerSampleForEncoding(pcmEncoding);
                        int totalFrames = info.size / Math.max(1, inCh * bytesPerSample);
                        long frameBasePtsMs = Math.max(0L, info.presentationTimeUs / 1000L);

                        int frameOffset = 0;
                        while (frameOffset < totalFrames && playing && pendingSeekMs < 0L && !released) {
                            int stepFrames = Math.min(FFT_SIZE, totalFrames - frameOffset);
                            int outShortCount = stepFrames * outCh;
                            if (chunkShorts.length < outShortCount) {
                                chunkShorts = new short[outShortCount];
                            }

                            int ringWrite = 0;
                            if (monoRing.length < FFT_SIZE + stepFrames) {
                                monoRing = Arrays.copyOf(monoRing, FFT_SIZE + stepFrames);
                            }

                            extractFrames(outBuf, pcmEncoding, inCh, outCh, stepFrames,
                                    chunkShorts, monoRing, monoCount);
                            monoCount += stepFrames;
                            if (monoCount >= FFT_SIZE) {
                                int excess = monoCount - FFT_SIZE;
                                if (excess > 0) {
                                    System.arraycopy(monoRing, excess, monoRing, 0, FFT_SIZE);
                                    monoCount = FFT_SIZE;
                                }
                                long nowSpec = System.currentTimeMillis();
                                if (nowSpec - lastSpecEmitMs >= 20L) {
                                    lastSpecEmitMs = nowSpec;
                                    computeSpectrumBands(monoRing, sampleRateHz, bandsOut);
                                    float[] copy = Arrays.copyOf(bandsOut, BAND_COUNT);
                                    mainHandler.post(() -> {
                                        if (!released && playing && listener != null) {
                                            listener.onSpectrum(copy);
                                        }
                                    });
                                }
                            }
                            ringWrite = outShortCount;
                            track.write(chunkShorts, 0, ringWrite);

                            frameOffset += stepFrames;
                            long curMs = frameBasePtsMs + ((frameOffset * 1000L) / Math.max(8000, sampleRateHz));
                            if (durationMs > 0L) curMs = Math.min(durationMs, curMs);
                            positionMs = curMs;
                            long nowPos = System.currentTimeMillis();
                            if (nowPos - lastPosEmitMs >= 90L) {
                                lastPosEmitMs = nowPos;
                                final long emitPos = curMs;
                                mainHandler.post(() -> {
                                    if (!released && listener != null) {
                                        listener.onPosition(emitPos, durationMs);
                                    }
                                });
                            }
                        }
                    }
                }
                codec.releaseOutputBuffer(outIdx, false);
                if (isEnd) outputEos = true;
            }

            if (outputEos && pendingSeekMs < 0L) {
                finishPlaybackAndReset(track);
                outputEos = false;
                inputEos = false;
                monoCount = 0;
            }
        }
        return track;
    }

    private AudioTrack decodeRawLoop(MediaExtractor extractor, AudioTrack track) {
        ByteBuffer rawBuf = ByteBuffer.allocateDirect(65536).order(ByteOrder.LITTLE_ENDIAN);
        float[] monoRing = new float[FFT_SIZE * 2];
        int monoCount = 0;
        short[] chunkShorts = new short[FFT_SIZE * 2];
        float[] bandsOut = new float[BAND_COUNT];
        long lastPosEmitMs = 0L;
        long lastSpecEmitMs = 0L;

        while (!released) {
            synchronized (stateLock) {
                while (!released && !playing && pendingSeekMs < 0L) {
                    try {
                        stateLock.wait();
                    } catch (InterruptedException ie) {
                        if (released) return track;
                    }
                }
                if (released) return track;
                if (pendingSeekMs >= 0L) {
                    long seekUs = pendingSeekMs * 1000L;
                    pendingSeekMs = -1L;
                    extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                    monoCount = 0;
                    if (track != null && track.getState() == AudioTrack.STATE_INITIALIZED) {
                        track.pause();
                        track.flush();
                        if (playing) track.play();
                    }
                    continue;
                }
            }

            if (!playing) continue;

            rawBuf.clear();
            int size = extractor.readSampleData(rawBuf, 0);
            if (size < 0) {
                finishPlaybackAndReset(track);
                monoCount = 0;
                continue;
            }

            long ptsMs = Math.max(0L, extractor.getSampleTime() / 1000L);
            extractor.advance();

            rawBuf.position(0);
            rawBuf.limit(size);
            int inCh = Math.max(1, channelCount);
            int outCh = Math.min(2, inCh);
            int bytesPerSample = bytesPerSampleForEncoding(pcmEncoding);
            int totalFrames = size / Math.max(1, inCh * bytesPerSample);
            int frameOffset = 0;

            while (frameOffset < totalFrames && playing && pendingSeekMs < 0L && !released) {
                int stepFrames = Math.min(FFT_SIZE, totalFrames - frameOffset);
                int outShortCount = stepFrames * outCh;
                if (chunkShorts.length < outShortCount) {
                    chunkShorts = new short[outShortCount];
                }
                if (monoRing.length < FFT_SIZE + stepFrames) {
                    monoRing = Arrays.copyOf(monoRing, FFT_SIZE + stepFrames);
                }

                extractFrames(rawBuf, pcmEncoding, inCh, outCh, stepFrames,
                        chunkShorts, monoRing, monoCount);
                monoCount += stepFrames;
                if (monoCount >= FFT_SIZE) {
                    int excess = monoCount - FFT_SIZE;
                    if (excess > 0) {
                        System.arraycopy(monoRing, excess, monoRing, 0, FFT_SIZE);
                        monoCount = FFT_SIZE;
                    }
                    long nowSpec = System.currentTimeMillis();
                    if (nowSpec - lastSpecEmitMs >= 20L) {
                        lastSpecEmitMs = nowSpec;
                        computeSpectrumBands(monoRing, sampleRateHz, bandsOut);
                        float[] copy = Arrays.copyOf(bandsOut, BAND_COUNT);
                        mainHandler.post(() -> {
                            if (!released && playing && listener != null) {
                                listener.onSpectrum(copy);
                            }
                        });
                    }
                }
                track.write(chunkShorts, 0, outShortCount);
                frameOffset += stepFrames;

                long curMs = ptsMs + ((frameOffset * 1000L) / Math.max(8000, sampleRateHz));
                if (durationMs > 0L) curMs = Math.min(durationMs, curMs);
                positionMs = curMs;
                long nowPos = System.currentTimeMillis();
                if (nowPos - lastPosEmitMs >= 90L) {
                    lastPosEmitMs = nowPos;
                    final long emitPos = curMs;
                    mainHandler.post(() -> {
                        if (!released && listener != null) {
                            listener.onPosition(emitPos, durationMs);
                        }
                    });
                }
            }
        }
        return track;
    }

    private void finishPlaybackAndReset(AudioTrack track) {
        if (released) return;
        abandonAudioFocus();
        synchronized (stateLock) {
            playing = false;
            completed = true;
            positionMs = durationMs > 0L ? durationMs : positionMs;
            if (track != null && track.getState() == AudioTrack.STATE_INITIALIZED) {
                try {
                    track.pause();
                    track.flush();
                } catch (Throwable ignored) {
                }
            }
        }
        notifySpectrumZero();
        mainHandler.post(() -> {
            if (!released && listener != null) {
                listener.onPosition(positionMs, durationMs);
                listener.onStateChanged(false);
                listener.onCompleted();
            }
        });
    }

    private AudioTrack createAudioTrack(int sr, int ch) {
        int outChMask = ch <= 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int outCh = ch <= 1 ? 1 : 2;
        int minBuf = AudioTrack.getMinBufferSize(sr, outChMask, AudioFormat.ENCODING_PCM_16BIT);
        int targetBuf = (sr * outCh * 2) / 14; // ~71 ms latency for tight FFT alignment
        int bufBytes = Math.max(Math.max(2048, minBuf), targetBuf);

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat fmt = new AudioFormat.Builder()
                .setSampleRate(sr)
                .setChannelMask(outChMask)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build();
        return new AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufBytes)
                .build();
    }

    private static int bytesPerSampleForEncoding(int encoding) {
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) return 4;
        if (encoding == AudioFormat.ENCODING_PCM_8BIT) return 1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) return 3;
            if (encoding == AudioFormat.ENCODING_PCM_32BIT) return 4;
        }
        return 2;
    }

    private static void extractFrames(ByteBuffer buf, int encoding, int inCh, int outCh, int frames,
                                      short[] outShorts, float[] monoRing, int monoOffset) {
        for (int f = 0; f < frames; f++) {
            float monoSum = 0f;
            float left = 0f;
            float right = 0f;
            for (int c = 0; c < inCh; c++) {
                float sample = readNormalizedSample(buf, encoding);
                monoSum += sample;
                if (c == 0) left = sample;
                else if (c == 1) right = sample;
            }
            float mono = monoSum / inCh;
            monoRing[monoOffset + f] = mono;

            if (outCh == 1) {
                outShorts[f] = floatToPcm16(mono);
            } else {
                outShorts[f * 2] = floatToPcm16(inCh == 1 ? mono : left);
                outShorts[f * 2 + 1] = floatToPcm16(inCh == 1 ? mono : right);
            }
        }
    }

    private static float readNormalizedSample(ByteBuffer buf, int encoding) {
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            float v = buf.getFloat();
            return Math.max(-1f, Math.min(1f, v));
        }
        if (encoding == AudioFormat.ENCODING_PCM_8BIT) {
            int unsigned = buf.get() & 0xFF;
            return (unsigned - 128) / 128.0f;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) {
                int b0 = buf.get() & 0xFF;
                int b1 = buf.get() & 0xFF;
                int b2 = buf.get();
                int v = b0 | (b1 << 8) | (b2 << 16);
                return v / 8388608.0f;
            }
            if (encoding == AudioFormat.ENCODING_PCM_32BIT) {
                int v = buf.getInt();
                return v / 2147483648.0f;
            }
        }
        return buf.getShort() / 32768.0f;
    }

    private static short floatToPcm16(float s) {
        float clamped = Math.max(-1f, Math.min(1f, s));
        int v = Math.round(clamped * 32767.0f);
        if (v > 32767) v = 32767;
        if (v < -32768) v = -32768;
        return (short) v;
    }

    // ============================================================
    // PURE-JAVA 1024-POINT RADIX-2 FFT -> 16 LOG BANDS (BASS -> TREBLE)
    // ============================================================
    static void computeSpectrumBands(float[] mono1024, int sampleRate, float[] out16) {
        if (mono1024 == null || mono1024.length < FFT_SIZE || out16 == null || out16.length < BAND_COUNT) {
            return;
        }

        double energySum = 0.0;
        for (int i = 0; i < FFT_SIZE; i++) {
            float v = mono1024[i];
            energySum += v * v;
        }
        double frameRms = Math.sqrt(energySum / FFT_SIZE);
        if (frameRms < 0.0012) {
            Arrays.fill(out16, 0f);
            return;
        }

        synchronized (FFT_LOCK) {
            for (int i = 0; i < FFT_SIZE; i++) {
                FFT_RE[BIT_REV[i]] = mono1024[i] * HANN[i];
                FFT_IM[BIT_REV[i]] = 0f;
            }

            for (int len = 2; len <= FFT_SIZE; len <<= 1) {
                int half = len >> 1;
                double ang = -2.0 * Math.PI / len;
                float wStepRe = (float) Math.cos(ang);
                float wStepIm = (float) Math.sin(ang);

                for (int start = 0; start < FFT_SIZE; start += len) {
                    float wRe = 1f;
                    float wIm = 0f;
                    for (int k = 0; k < half; k++) {
                        int i = start + k;
                        int j = i + half;
                        float tRe = wRe * FFT_RE[j] - wIm * FFT_IM[j];
                        float tIm = wRe * FFT_IM[j] + wIm * FFT_RE[j];
                        FFT_RE[j] = FFT_RE[i] - tRe;
                        FFT_IM[j] = FFT_IM[i] - tIm;
                        FFT_RE[i] += tRe;
                        FFT_IM[i] += tIm;
                        float nextWRe = wRe * wStepRe - wIm * wStepIm;
                        wIm = wRe * wStepIm + wIm * wStepRe;
                        wRe = nextWRe;
                    }
                }
            }

            int sr = Math.max(8000, sampleRate);
            double minFreq = 45.0;
            double maxFreq = Math.min(15500.0, sr * 0.45);
            double ratio = maxFreq / minFreq;
            float normFactor = 4.0f / FFT_SIZE;

            for (int b = 0; b < BAND_COUNT; b++) {
                double f0 = minFreq * Math.pow(ratio, (double) b / BAND_COUNT);
                double f1 = minFreq * Math.pow(ratio, (double) (b + 1) / BAND_COUNT);
                int bin0 = Math.max(1, (int) Math.floor((f0 * FFT_SIZE) / sr));
                int bin1 = Math.max(bin0, Math.min((FFT_SIZE / 2) - 1, (int) Math.ceil((f1 * FFT_SIZE) / sr)));

                double sqSum = 0.0;
                float peakMag = 0f;
                int count = (bin1 - bin0) + 1;
                for (int k = bin0; k <= bin1; k++) {
                    float re = FFT_RE[k];
                    float im = FFT_IM[k];
                    float mag = (float) Math.hypot(re, im) * normFactor;
                    sqSum += mag * mag;
                    if (mag > peakMag) peakMag = mag;
                }
                float rmsMag = (float) Math.sqrt(sqSum / Math.max(1, count));
                float combined = 0.62f * peakMag + 0.38f * rmsMag;

                if (combined < 1e-4f) {
                    SPECTRUM_TMP[b] = 0f;
                } else {
                    float db = (float) (20.0 * Math.log10(combined));
                    if (db > -52f) {
                        db += 0.55f * b; // gentle perceptual treble tilt above noise floor
                    }
                    float norm = (db + 52f) / 48f; // [-52 dB .. -4 dB] -> [0 .. 1]
                    norm = Math.max(0f, Math.min(1f, norm));
                    SPECTRUM_TMP[b] = (float) Math.pow(norm, 0.85);
                }
            }
            System.arraycopy(SPECTRUM_TMP, 0, out16, 0, BAND_COUNT);
        }
    }

    // ============================================================
    // FALLBACK PATH: ANDROID MEDIAPLAYER FOR EXOTIC CONTAINERS
    // ============================================================
    private void tryFallbackMediaPlayer(String path) throws Exception {
        MediaPlayer mp = new MediaPlayer();
        mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        mp.setDataSource(path);
        mp.prepare();

        synchronized (stateLock) {
            if (released) {
                mp.release();
                return;
            }
            fallbackPlayer = mp;
            useFallbackPlayer = true;
            durationMs = Math.max(0L, mp.getDuration());
            positionMs = 0L;
            prepared = true;
            playing = false;
        }

        mp.setOnCompletionListener(m -> {
            playing = false;
            completed = true;
            positionMs = durationMs;
            abandonAudioFocus();
            mainHandler.removeCallbacksAndMessages(null);
            notifySpectrumZero();
            if (!released && listener != null) {
                listener.onPosition(positionMs, durationMs);
                listener.onStateChanged(false);
                listener.onCompleted();
            }
        });

        final long dur = durationMs;
        mainHandler.post(() -> {
            if (!released && listener != null) {
                listener.onPrepared(dur, sampleRateHz, bitrateKbps, false);
            }
        });
    }

    private void scheduleFallbackPoll() {
        mainHandler.removeCallbacksAndMessages(null);
        fallbackPollRunnable = new Runnable() {
            @Override
            public void run() {
                if (released || !playing || !useFallbackPlayer) return;
                MediaPlayer mp = fallbackPlayer;
                if (mp == null) return;
                try {
                    long pos = Math.max(0L, mp.getCurrentPosition());
                    positionMs = pos;
                    if (listener != null) listener.onPosition(pos, durationMs);
                    float[] gentle = new float[BAND_COUNT];
                    fallbackTrackOffsetMs += 60L;
                    for (int i = 0; i < BAND_COUNT; i++) {
                        double wave = Math.abs(Math.sin(fallbackTrackOffsetMs * 0.0045 + i * 0.62));
                        gentle[i] = (float) (0.20 + 0.55 * wave);
                    }
                    if (listener != null) listener.onSpectrum(gentle);
                } catch (Throwable ignored) {
                }
                mainHandler.postDelayed(this, 60L);
            }
        };
        mainHandler.post(fallbackPollRunnable);
    }

    // ============================================================
    // AUDIO FOCUS & THREAD-SAFE CALLBACKS
    // ============================================================
    private boolean requestAudioFocus() {
        if (audioManager == null) return true;
        if (focusRequest == null) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setOnAudioFocusChangeListener(focusListener, mainHandler)
                    .build();
        }
        int res = audioManager.requestAudioFocus(focusRequest);
        return res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonAudioFocus() {
        if (audioManager != null && focusRequest != null) {
            try {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } catch (Throwable ignored) {
            }
        }
    }

    private void notifyStateChanged(boolean nowPlaying) {
        mainHandler.post(() -> {
            if (!released && listener != null) listener.onStateChanged(nowPlaying);
        });
    }

    private void notifyPosition(long posMs, long durMs) {
        mainHandler.post(() -> {
            if (!released && listener != null) listener.onPosition(posMs, durMs);
        });
    }

    private void notifySpectrumZero() {
        final float[] zeros = new float[BAND_COUNT];
        mainHandler.post(() -> {
            if (!released && listener != null) listener.onSpectrum(zeros);
        });
    }

    private void notifyError(String msg) {
        mainHandler.post(() -> {
            if (!released && listener != null) {
                listener.onError(msg != null ? msg : "Audio error");
            }
        });
    }
}
