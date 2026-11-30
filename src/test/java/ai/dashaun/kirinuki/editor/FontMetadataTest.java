package ai.dashaun.kirinuki.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class FontMetadataTest {

    private final FontMetadata metadata = new FontMetadata();

    @Test
    void should_read_the_preferred_family_from_a_font_name_table() {
        assertThat(metadata.readFamily(font("Brand Sans", 16))).isEqualTo("Brand Sans");
    }

    @Test
    void should_reject_a_file_without_a_font_signature() {
        assertThatThrownBy(() -> metadata.readFamily(new byte[32]))
                .isInstanceOf(InvalidProjectException.class)
                .hasMessageContaining("valid TTF or OTF");
    }

    private byte[] font(String family, int nameId) {
        byte[] text = family.getBytes(StandardCharsets.UTF_16BE);
        int nameLength = 18 + text.length;
        ByteBuffer data = ByteBuffer.allocate(28 + nameLength).order(ByteOrder.BIG_ENDIAN);
        data.putInt(0x00010000).putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        data.put("name".getBytes(StandardCharsets.ISO_8859_1));
        data.putInt(0).putInt(28).putInt(nameLength);
        data.putShort((short) 0).putShort((short) 1).putShort((short) 18);
        data.putShort((short) 3).putShort((short) 1).putShort((short) 0x409).putShort((short) nameId)
                .putShort((short) text.length).putShort((short) 0);
        data.put(text);
        return data.array();
    }
}
