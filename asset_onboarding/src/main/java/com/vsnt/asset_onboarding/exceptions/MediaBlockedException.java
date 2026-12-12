package com.vsnt.asset_onboarding.exceptions;

import org.springframework.http.HttpStatus;

public class MediaBlockedException extends APIException {

    public MediaBlockedException(String mediaId) {
        super(
                String.format("Media %s is blocked due to moderation violation", mediaId),
                HttpStatus.FORBIDDEN
        );
    }
}
