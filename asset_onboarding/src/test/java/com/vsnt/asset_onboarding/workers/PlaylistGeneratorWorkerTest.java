package com.vsnt.asset_onboarding.workers;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.ResolutionEnum;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaylistGeneratorWorkerTest {

    @Test
    void masterPlaylistContainsSubtitleGroupAndAttributes() {
        PlaylistGeneratorWorker worker = new PlaylistGeneratorWorker(null, null);

        Asset asset = new Asset();
        asset.setId(42L);
        Media media = new Media();
        media.setVideoAsset(asset);

        List<PlaylistGeneratorWorker.VariantPlaylistResult> variants = List.of(
                new PlaylistGeneratorWorker.VariantPlaylistResult(
                        800_000L, ResolutionEnum.RESOLUTION_360P,
                        "https://cdn.example.com/transcoded/42/playlists/360p/index.m3u8"
                ),
                new PlaylistGeneratorWorker.VariantPlaylistResult(
                        5_000_000L, ResolutionEnum.RESOLUTION_1080P,
                        "https://cdn.example.com/transcoded/42/playlists/1080p/index.m3u8"
                )
        );

        String master = worker.generateMasterPlaylist(media, variants);

        assertTrue(master.contains(
                "#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",NAME=\"English\",LANGUAGE=\"en\","
                        + "DEFAULT=NO,AUTOSELECT=YES,FORCED=NO,"
                        + "URI=\"transcoded/42/subtitles/en/captions.m3u8\""
        ), master);

        assertEqualsCount(master, "SUBTITLES=\"subs\"", 2);
        assertTrue(master.contains(
                "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,SUBTITLES=\"subs\""
        ), master);
    }

    private static void assertEqualsCount(String haystack, String needle, int expected) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        org.junit.jupiter.api.Assertions.assertEquals(expected, count);
    }
}
