package com.github.tvbox.osc.bean;

import com.android.cast.dlna.core.ICast;
import com.android.cast.dlna.dmc.control.CastSession;
import com.android.cast.dlna.dmc.control.CastSession.Result;
import com.android.cast.dlna.dmc.control.IServiceAction.IServiceActionCallback;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class CastSessionTest {
    private static final class TV implements CastSession.Receiver {
        IServiceActionCallback<String> media;
        IServiceActionCallback<Void> play;
        int stops;

        @Override public void setMedia(ICast video, IServiceActionCallback<String> callback) { media = callback; }
        @Override public void play(IServiceActionCallback<Void> callback) { play = callback; }
        @Override public void stop() { stops++; }
    }

    private Runnable timeout;
    private final CastSession<TV> session = new CastSession<>(task -> {
        timeout = task;
        return () -> timeout = null;
    });
    private final CastVideo video = new CastVideo("clip", "https://media.example/v");
    private final TV a = new TV(), b = new TV();
    private final List<Result> events = new ArrayList<>();
    private final CastSession.Listener owner = events::add;

    @Test public void waitsForPlayAndIgnoresUnrelatedRemoval() {
        session.start("A", a, video, owner);
        Runnable late = timeout;
        assertNull(a.play);
        a.media.onSuccess("");
        assertTrue(events.isEmpty());
        a.play.onSuccess(null);
        assertNull(timeout);
        late.run();
        session.removed("B");
        assertSame(a, session.current());
        session.removed("A");
        assertNull(session.current());
        assertEquals(Arrays.asList(Result.PLAYING, Result.DISCONNECTED), events);
    }

    @Test public void timeoutInvalidatesUriAndRetryWorks() {
        session.start("A", a, video, owner);
        timeout.run();
        a.media.onSuccess("");
        assertNull(a.play);
        session.start("A", a, video, owner);
        a.media.onSuccess("");
        a.play.onFailed("rejected");
        session.start("B", b, video, owner);
        b.media.onSuccess("");
        b.play.onSuccess(null);
        assertEquals(Arrays.asList(Result.TIMED_OUT, Result.FAILED, Result.PLAYING), events);
    }

    @Test public void switchingInvalidatesOldPlayAndDeadline() {
        session.start("A", a, video, owner);
        a.media.onSuccess("");
        Runnable stale = timeout;
        session.start("B", b, video, events::add);
        assertEquals(1, a.stops);
        session.detach(owner);
        stale.run();
        a.play.onFailed("late");
        b.media.onSuccess("");
        b.play.onSuccess(null);
        assertEquals(Arrays.asList(Result.PLAYING), events);
        session.start("B", b, video, owner);
        assertEquals(0, b.stops);
    }

    @Test public void losingOnlyReceiverCancelsTimeoutUntilUserRetries() {
        session.start("A", a, video, owner);
        Runnable stale = timeout;
        IServiceActionCallback<String> oldReply = a.media;
        session.removed("A");
        session.removed("A");
        stale.run();
        assertNull(timeout);
        assertEquals(Arrays.asList(Result.DISCONNECTED), events);
        session.start("A", a, video, owner);
        oldReply.onSuccess("");
        assertNull(a.play);
        a.media.onSuccess("");
        a.play.onSuccess(null);
        assertEquals(Arrays.asList(Result.DISCONNECTED, Result.PLAYING), events);
    }

    @Test public void closingOrLosingServiceSuppressesLateStarts() {
        session.start("A", a, video, owner);
        session.detach(owner);
        a.media.onSuccess("");
        assertNull(a.play);
        session.start("B", b, video, owner);
        session.close();
        b.media.onSuccess("");
        assertNull(b.play);
        assertTrue(events.isEmpty());
    }
}
