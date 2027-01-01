package com.android.cast.dlna.dmc.control;

import com.android.cast.dlna.core.ICast;
import com.android.cast.dlna.dmc.control.IServiceAction.IServiceActionCallback;

/** A renderer needs SetAVTransportURI followed by Play. All events run on the UI thread. */
public final class CastSession<T extends CastSession.Receiver> {
    public interface Receiver {
        void setMedia(ICast media, IServiceActionCallback<String> callback);
        void play(IServiceActionCallback<Void> callback);
        void stop();
    }

    public enum Result { PLAYING, FAILED, TIMED_OUT, DISCONNECTED }
    public interface Listener { void onResult(Result result); }
    public interface Timer { Runnable schedule(Runnable timeout); }

    private enum Phase { SETTING_URI, STARTING, PLAYING }
    private final Timer timer;
    private long generation;
    private Phase phase;
    private String deviceId;
    private T receiver;
    private Listener listener;
    private Runnable cancelTimeout;

    public CastSession(Timer timer) {
        this.timer = timer;
    }

    public T current() {
        return receiver;
    }

    public void start(String id, T target, ICast media, Listener observer) {
        // A late Stop on the same renderer could stop the new video.
        T previous = receiver != null && !id.equals(deviceId) && phase != Phase.SETTING_URI ? receiver : null;
        close();
        if (previous != null) {
            try {
                previous.stop();
            } catch (RuntimeException unavailable) {
                // Losing the old renderer must not prevent switching to a new one.
            }
        }
        deviceId = id;
        receiver = target;
        listener = observer;
        phase = Phase.SETTING_URI;
        long request = generation;
        cancelTimeout = timer.schedule(() -> {
            if (request == generation && phase != Phase.PLAYING) finish(Result.TIMED_OUT);
        });
        try {
            target.setMedia(media, new Reply<String>(request, Phase.SETTING_URI));
        } catch (RuntimeException failure) {
            if (generation == request && phase == Phase.SETTING_URI) finish(Result.FAILED);
        }
    }

    private final class Reply<V> implements IServiceActionCallback<V> {
        private final long request;
        private final Phase expected;

        Reply(long request, Phase expected) {
            this.request = request;
            this.expected = expected;
        }

        @Override public void onSuccess(V ignored) {
            if (request != generation || phase != expected) return;
            if (phase == Phase.SETTING_URI) {
                phase = Phase.STARTING;
                try {
                    receiver.play(new Reply<Void>(request, Phase.STARTING));
                } catch (RuntimeException failure) {
                    if (request == generation && phase == Phase.STARTING) finish(Result.FAILED);
                }
            } else {
                phase = Phase.PLAYING;
                cancelTimer();
                listener.onResult(Result.PLAYING);
            }
        }

        @Override public void onFailed(String ignored) {
            if (request == generation && phase == expected) finish(Result.FAILED);
        }
    }

    public void removed(String id) {
        if (deviceId != null && deviceId.equals(id)) finish(Result.DISCONNECTED);
    }

    public void detach(Listener owner) {
        if (owner == listener) close();
    }

    private void finish(Result result) {
        Listener callback = listener;
        close();
        callback.onResult(result);
    }

    private void cancelTimer() {
        if (cancelTimeout != null) cancelTimeout.run();
        cancelTimeout = null;
    }

    /** Dismissing the chooser releases callbacks without stopping playback on the TV. */
    public void close() {
        generation++;
        cancelTimer();
        receiver = null;
        deviceId = null;
        phase = null;
        listener = null;
    }
}
