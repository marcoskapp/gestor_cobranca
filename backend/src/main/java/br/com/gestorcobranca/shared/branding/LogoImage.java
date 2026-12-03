package br.com.gestorcobranca.shared.branding;

import br.com.gestorcobranca.shared.domain.BusinessRuleException;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Logotipo de marca já conferido (puro, sem dependência nova — decisão 1702): tipo pela assinatura, tamanho, dimensões
 * lidas do cabeçalho (≤ {@value BrandingRules#MAX_LOGO_DIMENSION} px por lado) e <b>remoção de metadados por lista
 * branca de blocos</b>, sem recodificar a imagem (RS-154, SEG-20261202-08):
 * <ul>
 *   <li>PNG: só {@code IHDR, PLTE, tRNS, IDAT, IEND, gAMA, sRGB, iCCP} (sai {@code tEXt/iTXt/zTXt/eXIf/tIME}...);</li>
 *   <li>JPEG: segmento a segmento até o {@code EOI} — também entre as varreduras de um JPEG progressivo —, sem
 *       {@code APP1}–{@code APP15} (EXIF, XMP, Photoshop...) exceto o perfil de cor ICC ({@code APP2 ICC_PROFILE}),
 *       sem comentários ({@code COM}) e sem nada depois do {@code EOI}; sem varredura antes do {@code EOI}, ou sem
 *       {@code EOI}, é recusado (SEG-20261202-10);</li>
 *   <li>WebP: só {@code VP8 , VP8L, VP8X, ALPH, ANIM, ANMF, ICCP} (lista branca), com as marcas de EXIF e XMP do
 *       {@code VP8X} desligadas.</li>
 * </ul>
 * Estrutura malformada (bloco que passa do fim, PNG sem {@code IHDR}, JPEG sem quadro) é recusada.
 */
public final class LogoImage {

    private static final Set<String> PNG_KEEP = Set.of("IHDR", "PLTE", "tRNS", "IDAT", "IEND", "gAMA", "sRGB", "iCCP");
    private static final byte[] ICC = "ICC_PROFILE\0".getBytes(StandardCharsets.US_ASCII);
    /** WebP: só os blocos da imagem, da transparência, da animação e do perfil de cor (lista branca — SEG-20261202-10). */
    private static final Set<String> WEBP_KEEP = Set.of("VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ANMF", "ICCP");

    private final byte[] bytes;
    private final String contentType;
    private final int width;
    private final int height;

    private LogoImage(byte[] bytes, String contentType, int width, int height) {
        this.bytes = bytes;
        this.contentType = contentType;
        this.width = width;
        this.height = height;
    }

    /**
     * Confere e limpa o logotipo recebido (já limitado a {@value BrandingRules#MAX_LOGO_BYTES} bytes por quem leu).
     *
     * @throws BusinessRuleException tipo fora da lista, arquivo malformado ou dimensões acima do teto
     */
    public static LogoImage sanitize(byte[] raw) {
        if (raw == null || raw.length == 0) {
            throw new BusinessRuleException("portal.logo_required", "Arquivo vazio");
        }
        if (raw.length > BrandingRules.MAX_LOGO_BYTES) {
            throw new BusinessRuleException("portal.logo_too_large", "Logotipo até 256 KB");
        }
        String type = BrandingRules.detectImageType(raw).orElseThrow(() -> new BusinessRuleException(
                "portal.logo_type_invalid", "Logotipo em PNG, JPEG ou WebP"));
        LogoImage image;
        try {
            image = switch (type) {
                case "image/png" -> png(raw);
                case "image/jpeg" -> jpeg(raw);
                default -> webp(raw);
            };
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            throw invalid();
        }
        if (image.width <= 0 || image.height <= 0) {
            throw invalid();
        }
        if (image.width > BrandingRules.MAX_LOGO_DIMENSION || image.height > BrandingRules.MAX_LOGO_DIMENSION) {
            throw new BusinessRuleException("creditor_portal.logo_dimensions",
                    "Logotipo de até %d × %d pixels".formatted(BrandingRules.MAX_LOGO_DIMENSION,
                            BrandingRules.MAX_LOGO_DIMENSION));
        }
        return image;
    }

    public byte[] bytes() {
        return bytes.clone();
    }

    public int size() {
        return bytes.length;
    }

    public String contentType() {
        return contentType;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    // ------------------------------------------------------------------ PNG

    private static LogoImage png(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(in, 0, 8);
        int pos = 8;
        int width = -1;
        int height = -1;
        boolean end = false;
        while (!end) {
            require(pos + 12 <= in.length);
            long length = u32be(in, pos);
            require(length <= in.length - pos - 12);
            String type = new String(in, pos + 4, 4, StandardCharsets.US_ASCII);
            int total = 12 + (int) length;
            if (pos == 8) {
                require("IHDR".equals(type) && length == 13);
                width = (int) u32be(in, pos + 8);
                height = (int) u32be(in, pos + 12);
            }
            if (PNG_KEEP.contains(type)) {
                require(crcOk(in, pos + 4, 4 + (int) length, u32be(in, pos + 8 + (int) length)));
                out.write(in, pos, total);
            }
            end = "IEND".equals(type);
            pos += total;
        }
        return new LogoImage(out.toByteArray(), "image/png", width, height);
    }

    private static boolean crcOk(byte[] in, int offset, int length, long expected) {
        CRC32 crc = new CRC32();
        crc.update(in, offset, length);
        return crc.getValue() == expected;
    }

    // ------------------------------------------------------------------ JPEG

    private static LogoImage jpeg(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(in, 0, 2); // SOI
        int pos = 2;
        int width = -1;
        int height = -1;
        boolean scanned = false;
        while (true) {
            require(pos + 2 <= in.length && (in[pos] & 0xFF) == 0xFF);
            int marker = in[pos + 1] & 0xFF;
            if (marker == 0xFF) { // preenchimento entre marcadores
                pos++;
                continue;
            }
            if (marker == 0xD9) { // EOI: fim da imagem; o que vier depois (anexos, texto) é descartado
                require(scanned);
                out.write(0xFF);
                out.write(0xD9);
                return new LogoImage(out.toByteArray(), "image/jpeg", width, height);
            }
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { // marcadores sem tamanho
                out.write(in, pos, 2);
                pos += 2;
                continue;
            }
            require(pos + 4 <= in.length);
            int length = u16be(in, pos + 2);
            require(length >= 2 && pos + 2 + length <= in.length);
            if (isStartOfFrame(marker)) {
                require(length >= 7);
                height = u16be(in, pos + 5);
                width = u16be(in, pos + 7);
            }
            boolean metadata = marker == 0xFE || (marker >= 0xE1 && marker <= 0xEF && !isIccProfile(in, pos, marker, length));
            if (!metadata) {
                out.write(in, pos, 2 + length);
            }
            pos += 2 + length;
            if (marker == 0xDA) { // SOS: dados da varredura até o próximo marcador real (FF00 e RST fazem parte deles)
                require(width > 0);
                int data = pos;
                while (pos + 1 < in.length && !isRealMarker(in, pos)) {
                    pos++;
                }
                require(pos + 1 < in.length);
                out.write(in, data, pos - data);
                scanned = true;
            }
        }
    }

    /** {@code FF} seguido de algo que não é {@code 00} (byte escapado), {@code FF} (preenchimento) nem RST. */
    private static boolean isRealMarker(byte[] in, int pos) {
        if ((in[pos] & 0xFF) != 0xFF) {
            return false;
        }
        int next = in[pos + 1] & 0xFF;
        return next != 0x00 && next != 0xFF && !(next >= 0xD0 && next <= 0xD7);
    }

    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    private static boolean isIccProfile(byte[] in, int pos, int marker, int length) {
        return marker == 0xE2 && length >= 2 + ICC.length
                && Arrays.equals(in, pos + 4, pos + 4 + ICC.length, ICC, 0, ICC.length);
    }

    // ------------------------------------------------------------------ WebP

    private static LogoImage webp(byte[] in) {
        long riffSize = u32le(in, 4);
        require(riffSize >= 4 && riffSize <= in.length - 8L);
        int limit = 8 + (int) riffSize;
        ByteArrayOutputStream body = new ByteArrayOutputStream(in.length);
        body.write(in, 8, 4); // "WEBP"
        int pos = 12;
        int width = -1;
        int height = -1;
        int vp8xFlagsAt = -1;
        while (pos < limit) {
            require(pos + 8 <= limit);
            String fourcc = new String(in, pos, 4, StandardCharsets.US_ASCII);
            long size = u32le(in, pos + 4);
            require(size <= limit - pos - 8L);
            int padded = (int) size + ((int) size & 1);
            int total = 8 + Math.min(padded, limit - pos - 8);
            int data = pos + 8;
            switch (fourcc) {
                case "VP8X" -> {
                    require(size >= 10);
                    vp8xFlagsAt = body.size() + 8;
                    width = 1 + u24le(in, data + 4);
                    height = 1 + u24le(in, data + 7);
                }
                case "VP8 " -> {
                    require(size >= 10 && (in[data + 3] & 0xFF) == 0x9D && (in[data + 4] & 0xFF) == 0x01
                            && (in[data + 5] & 0xFF) == 0x2A);
                    if (width < 0) {
                        width = u16le(in, data + 6) & 0x3FFF;
                        height = u16le(in, data + 8) & 0x3FFF;
                    }
                }
                case "VP8L" -> {
                    require(size >= 5 && (in[data] & 0xFF) == 0x2F);
                    if (width < 0) {
                        long bits = u32le(in, data + 1);
                        width = 1 + (int) (bits & 0x3FFF);
                        height = 1 + (int) ((bits >> 14) & 0x3FFF);
                    }
                }
                default -> {
                    // outros blocos seguem como vieram
                }
            }
            if (WEBP_KEEP.contains(fourcc)) {
                body.write(in, pos, total);
            }
            pos += total;
        }
        byte[] chunks = body.toByteArray();
        if (vp8xFlagsAt >= 0) {
            chunks[vp8xFlagsAt] = (byte) (chunks[vp8xFlagsAt] & ~0x0C); // sem as marcas de EXIF (0x08) e XMP (0x04)
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(chunks.length + 8);
        out.write(in, 0, 4); // "RIFF"
        int size = chunks.length;
        out.write(size & 0xFF);
        out.write((size >> 8) & 0xFF);
        out.write((size >> 16) & 0xFF);
        out.write((size >> 24) & 0xFF);
        out.write(chunks, 0, chunks.length);
        return new LogoImage(out.toByteArray(), "image/webp", width, height);
    }

    // ------------------------------------------------------------------ utilitários

    private static void require(boolean condition) {
        if (!condition) {
            throw invalid();
        }
    }

    private static BusinessRuleException invalid() {
        return new BusinessRuleException("creditor_portal.logo_invalid",
                "Não foi possível ler o logotipo. Salve a imagem de novo em PNG, JPEG ou WebP e envie outra vez.");
    }

    private static long u32be(byte[] b, int i) {
        return ((long) (b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }

    private static int u16be(byte[] b, int i) {
        return ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
    }

    private static long u32le(byte[] b, int i) {
        return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | ((long) (b[i + 3] & 0xFF) << 24);
    }

    private static int u24le(byte[] b, int i) {
        return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16);
    }

    private static int u16le(byte[] b, int i) {
        return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8);
    }
}
