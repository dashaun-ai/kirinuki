package ai.dashaun.kirinuki.publish;

import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.video.Video;

public record SocialPublishContext(Video video, PublishableClip clip, ClipContent content, String accessToken,
        String externalAccountId, String mediaUrl) {
}
