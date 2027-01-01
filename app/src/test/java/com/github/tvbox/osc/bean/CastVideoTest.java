package com.github.tvbox.osc.bean;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CastVideoTest {
    @Test public void stripsKodiHeadersAndPreservesQuery() {
        String url = "https://media.example/live.m3u8?id=7&quality=high&part=a%2Bb";
        CastVideo video = new CastVideo("live", url + "|User-Agent=demo&Authorization=secret");
        assertEquals(url, video.getUri());
        assertEquals(url, new CastVideo("live", url + "#private").getUri());
        assertEquals(video.getId(), video.getId());
    }

    @Test public void privateLinksNeverBecomeCastUris() {
        for (String path : new String[]{"user:secret@media.example/v", "media.example/v?access_token=a",
                "media.example/v?x=1&%74oken=a", "media.example/v?API-Key=123",
                "media.example/v?url=https%3A%2F%2Fother.example%2Fv%3Fcookie%3Dabc"}) {
            CastVideo video = new CastVideo("live", "https://" + path);
            assertEquals(CastVideo.Problem.PRIVATE, video.problem());
            assertEquals("", video.getUri());
        }
    }

    @Test public void encodedHeadersArePrivateButOrdinaryEncodedPathsStillWork() {
        for (String suffix : new String[]{"%7CAuthorization%3Dabc", "%7CUser-Agent%3Dapp", "?X-API-Key=demo"}) {
            CastVideo video = new CastVideo("live", "https://media.example/v" + suffix);
            assertEquals(CastVideo.Problem.PRIVATE, video.problem());
            assertEquals("", video.getUri());
        }
        String url = "https://media.example/v%20folder/A%7CB.mp4?quality=hd&episode=1";
        assertEquals(url, new CastVideo("live", url).getUri());
    }

    @Test public void rejectsPhoneOnlyAndUnsupportedStreams() {
        for (String address : new String[]{null, "", "file:///clip", "content://video",
                "rtmp://media.example/live", "http://127.0.0.1:9900/stream", "http://[::1]/", "http://localhost./"}) {
            CastVideo video = new CastVideo(null, address);
            assertEquals(CastVideo.Problem.UNSUPPORTED, video.problem());
            assertEquals("", video.getUri());
        }
    }
}
