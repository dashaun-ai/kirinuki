package ai.dashaun.kirinuki.publish;

import ai.dashaun.kirinuki.content.ClipContent;
import ai.dashaun.kirinuki.video.Video;

public interface SocialPublisher {

    String platform();

    void publish(Video video, PublishableClip clip, ClipContent content);

    default boolean enabled() {
        return true;
    }
}
