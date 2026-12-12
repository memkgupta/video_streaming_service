package com.vsnt.asset_onboarding.mapper;

import com.vsnt.asset_onboarding.dtos.media.response.MediaDTO;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.MediaPushKey;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MediaMapperTest {

    @Test
    void mapsCaptionFields() {
        MediaPushKey pushKey = new MediaPushKey();
        pushKey.setKey("push-key");

        Media media = new Media();
        media.setPushKey(pushKey);
        media.setCaptionsUrl("https://cdn.example.com/transcoded/1/subtitles/en/captions.m3u8");
        media.setCaptionsSrtUrl("https://cdn.example.com/transcoded/1/subtitles/en/captions.srt");
        media.setCaptionsLanguage("en");

        MediaDTO dto = new MediaMapper().toMediaDTO(media);

        assertEquals(media.getCaptionsUrl(), dto.getCaptionsUrl());
        assertEquals(media.getCaptionsSrtUrl(), dto.getCaptionsSrtUrl());
        assertEquals(media.getCaptionsLanguage(), dto.getCaptionsLanguage());
    }
}
