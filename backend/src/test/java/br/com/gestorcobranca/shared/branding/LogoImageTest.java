package br.com.gestorcobranca.shared.branding;

import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Remoção de metadados por lista branca de blocos e dimensões lidas do cabeçalho (RS-154, SEG-20261202-08). */
class LogoImageTest {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void pngKeepsOnlyTheWhitelistedChunks() {
        byte[] png = png(120, 40, chunk("tEXt", ascii("Author\0Pessoa Real")), chunk("eXIf", ascii("MM\0*gps")),
                chunk("gAMA", new byte[]{0, 0, (byte) 0xB1, (byte) 0x8F}));
        LogoImage image = LogoImage.sanitize(png);
        assertThat(image.contentType()).isEqualTo("image/png");
        assertThat(image.width()).isEqualTo(120);
        assertThat(image.height()).isEqualTo(40);
        String text = new String(image.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(text).doesNotContain("tEXt").doesNotContain("Pessoa Real").doesNotContain("eXIf").contains("gAMA")
                .contains("IDAT").endsWith("IEND" + new String(crc("IEND", new byte[0]), StandardCharsets.ISO_8859_1));
    }

    @Test
    void jpegDropsExifXmpAndCommentsButKeepsTheIccProfile() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8});
        segment(out, 0xE0, ascii("JFIF\0\1\1\0\0\1\0\1\0\0"));
        segment(out, 0xE1, ascii("Exif\0\0GPS-SECRETO"));
        segment(out, 0xE1, ascii("http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>autor</x:xmpmeta>"));
        segment(out, 0xE2, concat(ascii("ICC_PROFILE\0"), new byte[]{1, 1, 9, 9}));
        segment(out, 0xFE, ascii("comentario pessoal"));
        segment(out, 0xC0, new byte[]{8, 0, 50, 0, (byte) 200, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1});
        segment(out, 0xDA, new byte[]{1, 1, 0, 0, 0x3F, 0});
        out.writeBytes(new byte[]{0x12, 0x34, (byte) 0xFF, 0x00, 0x56, (byte) 0xFF, (byte) 0xD9});
        LogoImage image = LogoImage.sanitize(out.toByteArray());
        String text = new String(image.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(image.contentType()).isEqualTo("image/jpeg");
        assertThat(image.width()).isEqualTo(200);
        assertThat(image.height()).isEqualTo(50);
        assertThat(text).doesNotContain("GPS-SECRETO").doesNotContain("xmpmeta").doesNotContain("comentario")
                .contains("JFIF").contains("ICC_PROFILE");
        assertThat(image.bytes()[image.size() - 1]).isEqualTo((byte) 0xD9);
    }

    @Test
    void progressiveJpegKeepsTheScansDropsCommentsBetweenThemAndEverythingAfterEoi() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8});
        segment(out, 0xC2, new byte[]{8, 0, 10, 0, 20, 1, 1, 0x11, 0});
        segment(out, 0xDA, new byte[]{1, 1, 0, 0, 0x3F, 0});
        out.writeBytes(new byte[]{0x11, (byte) 0xFF, 0x00, 0x22, (byte) 0xFF, (byte) 0xD0, 0x33});
        segment(out, 0xFE, ascii("comentario entre varreduras"));
        segment(out, 0xE1, ascii("Exif\0\0GPS-SECRETO"));
        segment(out, 0xDA, new byte[]{1, 1, 0, 0, 0x3F, 0});
        out.writeBytes(new byte[]{0x44, 0x55});
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD9});
        out.writeBytes(ascii("PK-anexo-escondido-depois-do-EOI"));
        LogoImage image = LogoImage.sanitize(out.toByteArray());
        String text = new String(image.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(text).doesNotContain("comentario").doesNotContain("GPS-SECRETO").doesNotContain("PK-anexo");
        assertThat(text).contains(new String(new byte[]{0x11, (byte) 0xFF, 0x00, 0x22, (byte) 0xFF, (byte) 0xD0, 0x33},
                StandardCharsets.ISO_8859_1)).contains(new String(new byte[]{0x44, 0x55}, StandardCharsets.ISO_8859_1));
        assertThat(image.bytes()[image.size() - 2]).isEqualTo((byte) 0xFF);
        assertThat(image.bytes()[image.size() - 1]).isEqualTo((byte) 0xD9);
        assertThat(image.width()).isEqualTo(20);
    }

    @Test
    void jpegWithoutEoiOrWithoutScanIsRefused() {
        ByteArrayOutputStream noEoi = new ByteArrayOutputStream();
        noEoi.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8});
        segment(noEoi, 0xC0, new byte[]{8, 0, 10, 0, 20, 1, 1, 0x11, 0});
        segment(noEoi, 0xDA, new byte[]{1, 1, 0, 0, 0x3F, 0});
        noEoi.writeBytes(new byte[]{1, 2, 3});
        assertThatThrownBy(() -> LogoImage.sanitize(noEoi.toByteArray()))
                .hasFieldOrPropertyWithValue("code", "creditor_portal.logo_invalid");
        ByteArrayOutputStream noScan = new ByteArrayOutputStream();
        noScan.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8});
        segment(noScan, 0xC0, new byte[]{8, 0, 10, 0, 20, 1, 1, 0x11, 0});
        noScan.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD9});
        assertThatThrownBy(() -> LogoImage.sanitize(noScan.toByteArray()))
                .hasFieldOrPropertyWithValue("code", "creditor_portal.logo_invalid");
    }

    @Test
    void webpKeepsOnlyWhitelistedChunksAndClearsTheMetadataFlags() {
        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        chunks.writeBytes(ascii("WEBP"));
        // VP8X com as marcas de EXIF (0x08) e XMP (0x04) ligadas; tela de 300 × 100
        byte[] vp8x = {0x0C, 0, 0, 0, (byte) (299 & 0xFF), (byte) (299 >> 8), 0, 99, 0, 0};
        riffChunk(chunks, "VP8X", vp8x);
        riffChunk(chunks, "VP8L", new byte[]{0x2F, 0, 0, 0, 0});
        riffChunk(chunks, "EXIF", ascii("GPS-SECRETO"));
        riffChunk(chunks, "XMP ", ascii("<x:xmpmeta/>"));
        riffChunk(chunks, "ZZZZ", ascii("bloco-desconhecido"));
        byte[] body = chunks.toByteArray();
        ByteArrayOutputStream webp = new ByteArrayOutputStream();
        webp.writeBytes(ascii("RIFF"));
        le32(webp, body.length);
        webp.writeBytes(body);
        LogoImage image = LogoImage.sanitize(webp.toByteArray());
        String text = new String(image.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(image.contentType()).isEqualTo("image/webp");
        assertThat(image.width()).isEqualTo(300);
        assertThat(image.height()).isEqualTo(100);
        assertThat(text).doesNotContain("GPS-SECRETO").doesNotContain("EXIF").doesNotContain("xmpmeta")
                .doesNotContain("bloco-desconhecido").doesNotContain("ZZZZ").contains("VP8L");
        assertThat(image.bytes()[20] & 0x0C).isZero();
        int riff = (image.bytes()[4] & 0xFF) | ((image.bytes()[5] & 0xFF) << 8);
        assertThat(riff).isEqualTo(image.size() - 8);
    }

    @Test
    void refusesOversizedDimensionsMalformedFilesAndOtherTypes() {
        assertThatThrownBy(() -> LogoImage.sanitize(png(4096, 10)))
                .isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "creditor_portal.logo_dimensions");
        byte[] truncated = Arrays.copyOf(png(10, 10), 30);
        assertThatThrownBy(() -> LogoImage.sanitize(truncated)).hasFieldOrPropertyWithValue("code", "creditor_portal.logo_invalid");
        byte[] badCrc = png(10, 10);
        badCrc[29] ^= 0x01;
        assertThatThrownBy(() -> LogoImage.sanitize(badCrc)).hasFieldOrPropertyWithValue("code", "creditor_portal.logo_invalid");
        assertThatThrownBy(() -> LogoImage.sanitize(ascii("<svg onload=alert(1)>")))
                .hasFieldOrPropertyWithValue("code", "portal.logo_type_invalid");
        assertThatThrownBy(() -> LogoImage.sanitize(new byte[0])).hasFieldOrPropertyWithValue("code", "portal.logo_required");
        assertThatThrownBy(() -> LogoImage.sanitize(new byte[BrandingRules.MAX_LOGO_BYTES + 1]))
                .hasFieldOrPropertyWithValue("code", "portal.logo_too_large");
    }

    // ------------------------------------------------------------------ apoio

    private static byte[] png(int width, int height, byte[]... extra) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(PNG_SIGNATURE);
        byte[] ihdr = new byte[13];
        be32(ihdr, 0, width);
        be32(ihdr, 4, height);
        ihdr[8] = 8;
        ihdr[9] = 6;
        out.writeBytes(chunk("IHDR", ihdr));
        for (byte[] chunk : extra) {
            out.writeBytes(chunk);
        }
        out.writeBytes(chunk("IDAT", new byte[]{0x78, (byte) 0x9C, 0x63, 0, 0, 0, 1, 0, 1}));
        out.writeBytes(chunk("IEND", new byte[0]));
        return out.toByteArray();
    }

    private static byte[] chunk(String type, byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] length = new byte[4];
        be32(length, 0, data.length);
        out.writeBytes(length);
        out.writeBytes(ascii(type));
        out.writeBytes(data);
        out.writeBytes(crc(type, data));
        return out.toByteArray();
    }

    private static byte[] crc(String type, byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(ascii(type));
        crc.update(data);
        byte[] value = new byte[4];
        be32(value, 0, (int) crc.getValue());
        return value;
    }

    private static void segment(ByteArrayOutputStream out, int marker, byte[] data) {
        out.write(0xFF);
        out.write(marker);
        out.write((data.length + 2) >> 8);
        out.write((data.length + 2) & 0xFF);
        out.writeBytes(data);
    }

    private static void riffChunk(ByteArrayOutputStream out, String fourcc, byte[] data) {
        out.writeBytes(ascii(fourcc));
        le32(out, data.length);
        out.writeBytes(data);
        if ((data.length & 1) == 1) {
            out.write(0);
        }
    }

    private static void be32(byte[] b, int i, int v) {
        b[i] = (byte) (v >>> 24);
        b[i + 1] = (byte) (v >>> 16);
        b[i + 2] = (byte) (v >>> 8);
        b[i + 3] = (byte) v;
    }

    private static void le32(ByteArrayOutputStream out, int v) {
        out.write(v);
        out.write(v >>> 8);
        out.write(v >>> 16);
        out.write(v >>> 24);
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
