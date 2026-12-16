package ai.dashaun.kirinuki.publish;

public interface SocialPublisher {

    SocialPlatform platform();

    SocialPublication publish(SocialPublishContext context);
}
