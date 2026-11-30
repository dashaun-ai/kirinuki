package ai.dashaun.kirinuki.editor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.stereotype.Component;

@Component
public class FontMetadata {

    public String family(Path path) {
        try {
            return readFamily(Files.readAllBytes(path));
        } catch (IOException exception) {
            throw new InvalidProjectException("Could not read font file");
        }
    }

    String readFamily(byte[] data) {
        if (data.length < 12 || !validSignature(data)) {
            throw new InvalidProjectException("The uploaded file is not a valid TTF or OTF font");
        }
        int tables = unsignedShort(data, 4);
        for (int index = 0; index < tables; index++) {
            int record = 12 + index * 16;
            if (record + 16 > data.length) {
                break;
            }
            if (tag(data, record).equals("name")) {
                int offset = (int) unsignedInt(data, record + 8);
                int length = (int) unsignedInt(data, record + 12);
                return readNameTable(data, offset, length);
            }
        }
        throw new InvalidProjectException("The font does not contain a readable family name");
    }

    private String readNameTable(byte[] data, int offset, int length) {
        if (offset < 0 || length < 6 || offset + length > data.length) {
            throw new InvalidProjectException("The font has an invalid name table");
        }
        int count = unsignedShort(data, offset + 2);
        int storage = offset + unsignedShort(data, offset + 4);
        String fallback = null;
        for (int index = 0; index < count; index++) {
            int record = offset + 6 + index * 12;
            if (record + 12 > offset + length) {
                break;
            }
            int nameId = unsignedShort(data, record + 6);
            if (nameId != 1 && nameId != 16) {
                continue;
            }
            int platform = unsignedShort(data, record);
            int textLength = unsignedShort(data, record + 8);
            int textOffset = storage + unsignedShort(data, record + 10);
            if (textOffset < 0 || textLength < 0 || textOffset + textLength > data.length) {
                continue;
            }
            String value = decode(data, textOffset, textLength, platform);
            if (value.isBlank()) {
                continue;
            }
            if (nameId == 16) {
                return value;
            }
            if (fallback == null || platform == 3) {
                fallback = value;
            }
        }
        if (fallback == null) {
            throw new InvalidProjectException("The font does not contain a readable family name");
        }
        return fallback;
    }

    private String decode(byte[] data, int offset, int length, int platform) {
        if (platform == 0 || platform == 3) {
            return new String(data, offset, length, StandardCharsets.UTF_16BE).strip();
        }
        return new String(data, offset, length, StandardCharsets.ISO_8859_1).strip();
    }

    private boolean validSignature(byte[] data) {
        String signature = tag(data, 0);
        return signature.equals("OTTO") || signature.equals("true")
                || ByteBuffer.wrap(data, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt() == 0x00010000;
    }

    private String tag(byte[] data, int offset) {
        return new String(data, offset, 4, StandardCharsets.ISO_8859_1);
    }

    private int unsignedShort(byte[] data, int offset) {
        return ((data[offset] & 0xff) << 8) | (data[offset + 1] & 0xff);
    }

    private long unsignedInt(byte[] data, int offset) {
        return Integer.toUnsignedLong(ByteBuffer.wrap(data, offset, 4).order(ByteOrder.BIG_ENDIAN).getInt());
    }
}
