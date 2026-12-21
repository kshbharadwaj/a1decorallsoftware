package com.a1decoration.admin;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Native in-app video compression using only Android's built-in
 * MediaCodec/MediaMuxer (no FFmpeg, no extra APK size).
 * Any-size input is copied to cache, transcoded to max 720p H.264
 * targeting ~2 MB so the base64 upload succeeds on mobile data,
 * audio track copied.
 */
final class VideoCompressor {
    interface Progress { void onProgress(int percent); }

    static final class Result {
        final File file; final long originalBytes; final String thumbDataUri;
        final boolean audioDropped;
        Result(File f, long o, String t) { this(f, o, t, false); }
        Result(File f, long o, String t, boolean a) {
            file = f; originalBytes = o; thumbDataUri = t; audioDropped = a;
        }
    }

    private static final long KEEP_AS_IS = 2_200_000L;
    private static final long TARGET = 2_000_000L;
    private static final long MAX_OUT = 3_800_000L;

    static Result compress(Context ctx, Uri uri, String mime, Progress progress) throws Exception {
        File dir = new File(ctx.getCacheDir(), "video");
        if (!dir.exists()) dir.mkdirs();
        // Any-size inputs are copied here; without cleanup the cache
        // grows by the full original video on every add.
        File[] stale = dir.listFiles();
        if (stale != null) {
            long cutoff = System.currentTimeMillis() - 6L * 3600_000L;
            for (File f : stale) if (f.lastModified() < cutoff) f.delete();
        }
        File input = new File(dir, "in_" + System.currentTimeMillis() + ".mp4");
        long total = 0;
        InputStream is = ctx.getContentResolver().openInputStream(uri);
        if (is == null) throw new Exception("Could not open video.");
        try (InputStream in = is; FileOutputStream fos = new FileOutputStream(input)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) >= 0) { if (n > 0) { fos.write(buf, 0, n); total += n; } }
        } catch (Exception e) {
            input.delete();
            throw new Exception("Could not copy this video (phone storage may be full).");
        }

        String thumb = makeThumb(input);
        // Only true MP4/M4V may skip transcoding: a small MOV/WebM/MKV
        // kept as-is was uploaded labelled video/mp4 and would not play
        // on many phones/browsers. Those now transcode like large files.
        boolean isMp4 = mime != null && (mime.contains("mp4") || mime.contains("m4v"));
        if (total <= KEEP_AS_IS && isMp4) return new Result(input, total, thumb);

        long durationUs = 0; int rotation = 0;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(input.getAbsolutePath());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) durationUs = Long.parseLong(d) * 1000L;
            String rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rot != null) rotation = Integer.parseInt(rot);
        } catch (Exception ignored) { } finally { try { r.release(); } catch (Exception ignored) { } }

        Exception last = null;
        int[][] sizes = {{1280, 720}, {854, 480}, {640, 360}};
        double[] bitrateScale = {1.0, 0.6, 0.4};
        for (int attempt = 0; attempt < sizes.length; attempt++) {
            try {
                File out = new File(dir, "out_" + System.currentTimeMillis() + "_" + attempt + ".mp4");
                transcode(input, out, sizes[attempt][0], sizes[attempt][1],
                        durationUs, rotation, progress, bitrateScale[attempt]);
                boolean[] audioDropped = new boolean[1];
                File withAudio = copyAudio(input, out, dir, rotation, audioDropped);
                File finalFile = withAudio != null ? withAudio : out;
                if (finalFile.length() <= MAX_OUT || attempt == sizes.length - 1) {
                    if (finalFile.length() > MAX_OUT) {
                        long outMB = finalFile.length() / 1048576;
                        finalFile.delete(); if (withAudio != null) out.delete();
                        throw new Exception("Video is too long to compress enough ("
                                + outMB + " MB after compression). "
                                + "Please use a shorter video (under about 2 minutes).");
                    }
                    if (withAudio != null) out.delete();
                    input.delete();
                    return new Result(finalFile, total, thumb, audioDropped[0]);
                }
                finalFile.delete(); if (withAudio != null) out.delete();
            } catch (Exception e) { last = e; }
        }
        input.delete();
        throw last != null ? last : new Exception("Video compression failed on this phone.");
    }

    private static String makeThumb(File input) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(input.getAbsolutePath());
            Bitmap b = r.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) return "";
            int max = 320;
            if (Math.max(b.getWidth(), b.getHeight()) > max) {
                float s = (float) max / Math.max(b.getWidth(), b.getHeight());
                Bitmap scaled = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * s),
                        Math.round(b.getHeight() * s), true);
                if (scaled != b) b.recycle();
                b = scaled;
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 70, o);
            b.recycle();
            return "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
        finally { try { r.release(); } catch (Exception ignored) { } }
    }

    private static int bitrateFor(long durationUs, double scale) {
        if (durationUs <= 0) return (int) (900_000 * scale);
        double secs = durationUs / 1_000_000.0;
        long bps = (long) ((TARGET * 8.0 / secs) * 0.90) - 48_000;
        bps = (long) (bps * scale);
        // Floor drops with the retry scale too: a fixed 120 kbps floor
        // made every attempt of a long video produce the same too-big
        // file, so it failed after 3 full transcodes instead of fitting.
        long floor = Math.max(60_000L, (long) (120_000 * scale));
        if (bps < floor) bps = floor;
        if (bps > 1_800_000) bps = 1_800_000;
        return (int) bps;
    }

    private static void transcode(File input, File output, int maxW, int maxH,
                                  long durationUs, int rotation, Progress progress,
                                  double bitrateScale) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(input.getAbsolutePath());
        int videoTrack = -1; MediaFormat inFormat = null;
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat f = extractor.getTrackFormat(i);
            String m = f.getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith("video/")) { videoTrack = i; inFormat = f; break; }
        }
        if (videoTrack < 0) { extractor.release(); throw new Exception("No video track found."); }
        extractor.selectTrack(videoTrack);
        int inW = inFormat.getInteger(MediaFormat.KEY_WIDTH);
        int inH = inFormat.getInteger(MediaFormat.KEY_HEIGHT);
        float scale = Math.min(1f, Math.min((float) maxW / inW, (float) maxH / inH));
        int outW = Math.max(2, Math.round(inW * scale / 2f) * 2);
        int outH = Math.max(2, Math.round(inH * scale / 2f) * 2);
        int fps = 30;
        try { fps = inFormat.getInteger(MediaFormat.KEY_FRAME_RATE); } catch (Exception ignored) { }
        if (fps <= 0 || fps > 30) fps = 30;

        MediaFormat encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH);
        encFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        encFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitrateFor(durationUs, bitrateScale));
        encFormat.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        encFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);

        MediaCodec decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME));
        MediaCodec encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaMuxer muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        if (rotation == 90 || rotation == 180 || rotation == 270) muxer.setOrientationHint(rotation);
        int muxTrack = -1; boolean muxStarted = false;
        int framesWritten = 0;
        try {
            decoder.configure(inFormat, null, null, 0);
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            decoder.start(); encoder.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false, decoderDone = false, encoderDone = false;
            boolean encoderEosPending = false;
            long lastProgressPts = 0;
            long deadlineMs = System.currentTimeMillis()
                    + Math.max(90_000L, durationUs / 1000L * 3L + 60_000L);
            long lastFrameMs = System.currentTimeMillis();
            while (!encoderDone) {
                if (System.currentTimeMillis() > deadlineMs)
                    throw new Exception("Video compression timed out on this phone. "
                            + "Please use a shorter video.");
                if (System.currentTimeMillis() - lastFrameMs > 20_000L)
                    throw new Exception("Video compression stalled (unsupported format?). "
                            + "Please try another video.");
                if (!inputDone) {
                    int idx = decoder.dequeueInputBuffer(10_000);
                    if (idx >= 0) {
                        ByteBuffer b = decoder.getInputBuffer(idx);
                        int size = extractor.readSampleData(b, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(idx, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                if (encoderEosPending) {
                    int eidx = encoder.dequeueInputBuffer(10_000);
                    if (eidx >= 0) {
                        encoder.queueInputBuffer(eidx, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        encoderEosPending = false;
                        lastFrameMs = System.currentTimeMillis();
                    }
                }
                if (!decoderDone) {
                    int idx = decoder.dequeueOutputBuffer(info, 10_000);
                    if (idx >= 0) {
                        boolean decoderEos =
                                (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        if (info.size > 0) {
                            Image img = decoder.getOutputImage(idx);
                            if (img == null) {
                                decoder.releaseOutputBuffer(idx, false);
                                throw new Exception("This phone could not decode "
                                        + "the video picture. Please try another video.");
                            }
                            int eidx = encoder.dequeueInputBuffer(50_000);
                            if (eidx >= 0) {
                                Image encImg = encoder.getInputImage(eidx);
                                copyImageScaled(img, encImg, outW, outH);
                                encoder.queueInputBuffer(eidx, 0, outW * outH * 3 / 2,
                                        info.presentationTimeUs, 0);
                            }
                            // eidx < 0: encoder busy, this frame is dropped
                            // (pts gap) rather than stalling the transcode.
                            lastFrameMs = System.currentTimeMillis();
                            if (progress != null && durationUs > 0
                                    && info.presentationTimeUs - lastProgressPts > 200_000) {
                                lastProgressPts = info.presentationTimeUs;
                                int pct = (int) Math.min(99, info.presentationTimeUs * 100 / durationUs);
                                progress.onProgress(pct);
                            }
                        }
                        if (decoderEos) {
                            encoderEosPending = true; // queued above, retried
                            decoderDone = true;
                        }
                        decoder.releaseOutputBuffer(idx, false);
                    }
                }
                int eidx = encoder.dequeueOutputBuffer(info, 10_000);
                if (eidx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    muxTrack = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start(); muxStarted = true;
                } else if (eidx >= 0) {
                    ByteBuffer b = encoder.getOutputBuffer(eidx);
                    if (muxStarted && info.size > 0
                            && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        b.position(info.offset); b.limit(info.offset + info.size);
                        muxer.writeSampleData(muxTrack, b, info);
                        framesWritten++;
                    }
                    encoder.releaseOutputBuffer(eidx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encoderDone = true;
                }
            }
            if (!muxStarted || framesWritten == 0 || output.length() == 0)
                throw new Exception("This video could not be converted on this "
                        + "phone. Please try another video.");
            if (progress != null) progress.onProgress(100);
        } finally {
            try { decoder.stop(); } catch (Exception ignored) { }
            try { encoder.stop(); } catch (Exception ignored) { }
            decoder.release(); encoder.release(); extractor.release();
            try { if (muxStarted) muxer.stop(); } catch (Exception ignored) { }
            muxer.release();
        }
    }

    /** Nearest-neighbour YUV420 copy+scale between decoder and encoder Images. */
    private static void copyImageScaled(Image src, Image dst, int outW, int outH) {
        android.graphics.Rect crop = src.getCropRect();
        int srcW = crop.width(), srcH = crop.height();
        Image.Plane[] sp = src.getPlanes(), dp = dst.getPlanes();
        for (int plane = 0; plane < 3; plane++) {
            int pw = plane == 0 ? outW : outW / 2;
            int ph = plane == 0 ? outH : outH / 2;
            int sw = plane == 0 ? srcW : (srcW + 1) / 2;
            int sh = plane == 0 ? srcH : (srcH + 1) / 2;
            int cropX = plane == 0 ? crop.left : crop.left / 2;
            int cropY = plane == 0 ? crop.top : crop.top / 2;
            android.graphics.Rect dstCrop = dst.getCropRect();
            int dstX = plane == 0 ? dstCrop.left : dstCrop.left / 2;
            int dstY = plane == 0 ? dstCrop.top : dstCrop.top / 2;
            ByteBuffer sb = sp[plane].getBuffer(), db = dp[plane].getBuffer();
            int sRow = sp[plane].getRowStride(), sPix = sp[plane].getPixelStride();
            int dRow = dp[plane].getRowStride(), dPix = dp[plane].getPixelStride();
            for (int y = 0; y < ph; y++) {
                int sy = Math.min(sh - 1, y * sh / ph);
                for (int x = 0; x < pw; x++) {
                    int sx = Math.min(sw - 1, x * sw / pw);
                    db.put((dstY + y) * dRow + (dstX + x) * dPix,
                            sb.get((cropY + sy) * sRow + (cropX + sx) * sPix));
                }
            }
        }
    }

    /** Copy original audio track alongside transcoded video. Null if no audio. */
    private static File copyAudio(File original, File videoOnly, File dir, int rotation,
                                  boolean[] audioDropped) {
        MediaExtractor aEx = new MediaExtractor(), vEx = new MediaExtractor();
        MediaMuxer muxer = null;
        File partial = null;
        try {
            aEx.setDataSource(original.getAbsolutePath());
            int aTrack = -1; MediaFormat aFormat = null;
            for (int i = 0; i < aEx.getTrackCount(); i++) {
                MediaFormat f = aEx.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { aTrack = i; aFormat = f; break; }
            }
            if (aTrack < 0) return null; // genuinely silent video
            vEx.setDataSource(videoOnly.getAbsolutePath());
            int vTrack = -1; MediaFormat vFormat = null;
            for (int i = 0; i < vEx.getTrackCount(); i++) {
                MediaFormat f = vEx.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { vTrack = i; vFormat = f; break; }
            }
            if (vTrack < 0) return null;
            aEx.selectTrack(aTrack); vEx.selectTrack(vTrack);
            File out = new File(dir, "final_" + System.currentTimeMillis() + ".mp4");
            partial = out;
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (rotation == 90 || rotation == 180 || rotation == 270) muxer.setOrientationHint(rotation);
            int mv = muxer.addTrack(vFormat), ma = muxer.addTrack(aFormat);
            muxer.start();
            ByteBuffer buf = ByteBuffer.allocate(1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean vDone = false, aDone = false;
            while (!vDone || !aDone) {
                long vPts = vDone ? Long.MAX_VALUE : vEx.getSampleTime();
                long aPts = aDone ? Long.MAX_VALUE : aEx.getSampleTime();
                if (vPts < 0) vDone = true;
                if (aPts < 0) aDone = true;
                if (vDone && aDone) break;
                if (!vDone && (aDone || vPts <= aPts)) {
                    if (vEx.getSampleSize() > buf.capacity())
                        buf = ByteBuffer.allocate((int) vEx.getSampleSize());
                    int size = vEx.readSampleData(buf, 0);
                    if (size < 0) { vDone = true; continue; }
                    info.set(0, size, vPts, vEx.getSampleFlags());
                    muxer.writeSampleData(mv, buf, info); vEx.advance();
                } else {
                    if (aEx.getSampleSize() > buf.capacity())
                        buf = ByteBuffer.allocate((int) aEx.getSampleSize());
                    int size = aEx.readSampleData(buf, 0);
                    if (size < 0) { aDone = true; continue; }
                    info.set(0, size, aPts, aEx.getSampleFlags());
                    muxer.writeSampleData(ma, buf, info); aEx.advance();
                }
            }
            muxer.stop(); muxer.release(); muxer = null;
            if (out.length() == 0) { out.delete(); if (audioDropped != null) audioDropped[0] = true; return null; }
            return out;
        } catch (Exception e) {
            // Audio existed but could not be muxed (e.g. Opus/Vorbis in
            // MP4): caller warns instead of silently uploading mute video.
            if (audioDropped != null) audioDropped[0] = true;
            if (partial != null) partial.delete();
            return null;
        } finally {
            try { aEx.release(); } catch (Exception ignored) { }
            try { vEx.release(); } catch (Exception ignored) { }
            if (muxer != null) try { muxer.release(); } catch (Exception ignored) { }
        }
    }

    static String toDataUri(File f) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (InputStream is = new FileInputStream(f)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = is.read(buf)) >= 0) if (n > 0) o.write(buf, 0, n);
        }
        return "data:video/mp4;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }
}
