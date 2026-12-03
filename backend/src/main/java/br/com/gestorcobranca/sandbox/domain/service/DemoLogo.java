package br.com.gestorcobranca.sandbox.domain.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Logotipo fictício do sandbox, gerado por código (nunca marca real): um PNG 240 × 80 com fundo transparente, um sol
 * nascente na cor primária sobre uma faixa na cor de destaque e três barras. Codificador PNG mínimo (IHDR, IDAT, IEND),
 * sem AWT nem fonte do sistema — o mesmo arquivo em qualquer imagem de contêiner.
 */
public final class DemoLogo {

    static final int WIDTH = 240;
    static final int HEIGHT = 80;

    private DemoLogo() {
    }

    /** @param primary e {@code accent} no formato {@code #RRGGBB} */
    public static byte[] png(String primary, String accent) {
        int p = Integer.parseInt(primary.substring(1), 16);
        int a = Integer.parseInt(accent.substring(1), 16);
        byte[] raw = new byte[HEIGHT * (1 + WIDTH * 4)];
        int i = 0;
        for (int y = 0; y < HEIGHT; y++) {
            raw[i++] = 0; // filtro "None"
            for (int x = 0; x < WIDTH; x++) {
                int color = pixel(x, y, p, a);
                raw[i++] = (byte) (color >> 16);
                raw[i++] = (byte) (color >> 8);
                raw[i++] = (byte) color;
                raw[i++] = (byte) (color == -1 ? 0 : 0xFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        int32(ihdr, WIDTH);
        int32(ihdr, HEIGHT);
        ihdr.writeBytes(new byte[]{8, 6, 0, 0, 0}); // 8 bits, RGBA, deflate, filtro padrão, sem entrelaçamento
        chunk(out, "IHDR", ihdr.toByteArray());
        chunk(out, "IDAT", deflate(raw));
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /** Cor do pixel (RGB) ou -1 para transparente. */
    private static int pixel(int x, int y, int primary, int accent) {
        int dx = x - 40;
        int dy = y - 52;
        boolean sun = dx * dx + dy * dy <= 26 * 26 && y <= 52;
        boolean horizon = y >= 56 && y <= 62 && x >= 8 && x <= 72;
        boolean bars = y >= 18 && y <= 62 && ((x >= 92 && x <= 104 && y >= 38) || (x >= 112 && x <= 124 && y >= 28)
                || (x >= 132 && x <= 144));
        boolean line = y >= 66 && y <= 69 && x >= 92 && x <= 230;
        if (sun || bars) {
            return primary;
        }
        if (horizon || line) {
            return accent;
        }
        return -1;
    }

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        int32(out, data.length);
        out.writeBytes(name);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        int32(out, (int) crc.getValue());
    }

    private static void int32(ByteArrayOutputStream out, int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }
}
