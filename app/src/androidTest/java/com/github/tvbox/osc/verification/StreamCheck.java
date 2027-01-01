package com.github.tvbox.osc.verification;

import android.app.Instrumentation;
import android.graphics.ImageFormat;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper;

/** 通过应用的 Exo 路径解码回环 RTMP 流，记录送到输出表面的帧。 */
final class StreamCheck {
    private static final String URL = "rtmp://127.0.0.1:19358/luma/test";
    private StreamCheck() {}

    static String run(Instrumentation test) throws Exception {
        CountDownLatch decoded = new CountDownLatch(1);
        AtomicReference<Exception> error = new AtomicReference<>();
        AtomicReference<ExoPlayer> player = new AtomicReference<>();
        try (ImageReader output = ImageReader.newInstance(320, 180, ImageFormat.PRIVATE, 3)) {
            output.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                int count;
                @Override public void onImageAvailable(ImageReader reader) {
                    try (Image frame = reader.acquireLatestImage()) {
                        if (frame != null && ++count >= 3) decoded.countDown();
                    }
                }
            }, new Handler(Looper.getMainLooper()));
            try {
                test.runOnMainSync(() -> {
                    ExoPlayer exo = new ExoPlayer.Builder(test.getTargetContext())
                            .setLoadControl(new DefaultLoadControl.Builder()
                                    .setBufferDurationsMs(1000, 5000, 500, 750).build()).build();
                    player.set(exo);
                    exo.addListener(new Player.Listener() {
                        @Override public void onPlayerError(PlaybackException e) {
                            error.set(e);
                            decoded.countDown();
                        }
                    });
                    exo.setVideoSurface(output.getSurface());
                    exo.setMediaSource(ExoMediaSourceHelper.getInstance(test.getTargetContext()).getMediaSource(URL));
                    exo.prepare();
                    exo.play();
                });
                if (!decoded.await(45, TimeUnit.SECONDS)) throw new AssertionError("No RTMP video output");
                if (error.get() != null) throw error.get();
                return "RTMP playback through Exo delivered at least three decoded frames";
            } finally {
                test.runOnMainSync(() -> {
                    if (player.get() != null) player.get().release();
                    output.setOnImageAvailableListener(null, null);
                });
            }
        }
    }
}
