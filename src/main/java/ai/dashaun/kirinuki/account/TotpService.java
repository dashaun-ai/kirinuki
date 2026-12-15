package ai.dashaun.kirinuki.account;

import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Service;

@Service
public class TotpService {
    private static final char[] BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public TotpService(Clock clock) { this.clock = clock; }

    public String newSecret() {
        byte[] bytes = new byte[20];
        random.nextBytes(bytes);
        return encode(bytes);
    }

    public boolean verify(String secret, String code) {
        if (secret == null || code == null || !code.matches("\\d{6}")) return false;
        long step = clock.instant().getEpochSecond() / 30;
        for (long offset = -1; offset <= 1; offset++) {
            if (constantTimeEquals(code, generate(secret, step + offset))) return true;
        }
        return false;
    }

    public String enrollmentUri(String email, String secret) {
        return "otpauth://totp/" + URLEncoder.encode("Kirinuki:" + email, StandardCharsets.UTF_8)
                + "?secret=" + secret + "&issuer=Kirinuki&algorithm=SHA1&digits=6&period=30";
    }

    private String generate(String secret, long counter) {
        try {
            byte[] key = decode(secret);
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16)
                    | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
            return String.format(Locale.ROOT, "%06d", binary % 1_000_000);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            return "";
        }
    }

    private boolean constantTimeEquals(String left, String right) {
        return java.security.MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8),
                right.getBytes(StandardCharsets.UTF_8));
    }

    private String encode(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff);
            bits += 8;
            while (bits >= 5) {
                result.append(BASE32[(buffer >> (bits - 5)) & 31]);
                bits -= 5;
            }
        }
        if (bits > 0) result.append(BASE32[(buffer << (5 - bits)) & 31]);
        return result.toString();
    }

    private byte[] decode(String value) {
        ByteBuffer result = ByteBuffer.allocate(value.length() * 5 / 8 + 1);
        int buffer = 0, bits = 0;
        for (char character : value.toUpperCase(Locale.ROOT).replace("=", "").toCharArray()) {
            int index = new String(BASE32).indexOf(character);
            if (index < 0) throw new IllegalArgumentException("Invalid Base32 secret");
            buffer = (buffer << 5) | index;
            bits += 5;
            if (bits >= 8) {
                result.put((byte) (buffer >> (bits - 8)));
                bits -= 8;
            }
        }
        return java.util.Arrays.copyOf(result.array(), result.position());
    }
}
