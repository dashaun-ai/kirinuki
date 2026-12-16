package ai.dashaun.kirinuki.publish;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;

@Component
public class SocialTokenCipher {

    private final KirinukiSocialProperties properties;
    private final SecureRandom random = new SecureRandom();

    public SocialTokenCipher(KirinukiSocialProperties properties) {
        this.properties = properties;
    }

    public String encrypt(String value) {
        if (value == null) {
            return null;
        }
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length)
                    .put(nonce).put(encrypted).array());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not encrypt social credentials", exception);
        }
    }

    public String decrypt(String value) {
        if (value == null) {
            return null;
        }
        try {
            ByteBuffer bytes = ByteBuffer.wrap(Base64.getUrlDecoder().decode(value));
            byte[] nonce = new byte[12];
            bytes.get(nonce);
            byte[] encrypted = new byte[bytes.remaining()];
            bytes.get(encrypted);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new SocialPublishingException("Social credentials cannot be decrypted. Reconnect this account.", exception);
        }
    }

    public void requireConfigured() {
        key();
    }

    private SecretKeySpec key() {
        try {
            byte[] key = Base64.getDecoder().decode(properties.tokenEncryptionKey());
            if (key.length != 32) {
                throw new IllegalArgumentException("Incorrect key length");
            }
            return new SecretKeySpec(key, "AES");
        } catch (IllegalArgumentException exception) {
            throw new SocialPublishingException(
                    "Set SOCIAL_TOKEN_ENCRYPTION_KEY to a Base64-encoded 32-byte key before connecting social accounts.",
                    exception);
        }
    }
}
