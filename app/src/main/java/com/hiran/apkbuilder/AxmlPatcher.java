package com.hiran.apkbuilder;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Replaces whole strings inside the string pool of a compiled (binary) AndroidManifest.xml. */
public class AxmlPatcher {
    private static final int XML_TYPE = 0x0003;
    private static final int POOL_TYPE = 0x0001;
    private static final int UTF8_FLAG = 0x100;
    private static final int SORTED_FLAG = 0x1;

    public static byte[] replaceStrings(byte[] data, Map<String, String> repl) {
        ByteBuffer in = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if ((in.getShort(0) & 0xFFFF) != XML_TYPE) throw new IllegalArgumentException("Not a binary XML file");
        int fileHeader = in.getShort(2) & 0xFFFF;
        int poolStart = fileHeader;
        if ((in.getShort(poolStart) & 0xFFFF) != POOL_TYPE) throw new IllegalArgumentException("String pool not found");

        int poolHeader = in.getShort(poolStart + 2) & 0xFFFF;
        int poolSize = in.getInt(poolStart + 4);
        int count = in.getInt(poolStart + 8);
        int styleCount = in.getInt(poolStart + 12);
        int flags = in.getInt(poolStart + 16);
        int stringsStart = in.getInt(poolStart + 20);
        int stylesStart = in.getInt(poolStart + 24);
        boolean utf8 = (flags & UTF8_FLAG) != 0;
        int offsetsPos = poolStart + poolHeader;

        Set<String> used = new HashSet<>();
        String[] strs = new String[count];
        for (int i = 0; i < count; i++) {
            int off = in.getInt(offsetsPos + 4 * i);
            int pos = poolStart + stringsStart + off;
            strs[i] = utf8 ? readUtf8(data, pos) : readUtf16(data, pos);
            String r = repl.get(strs[i]);
            if (r != null) {
                used.add(strs[i]);
                strs[i] = r;
            }
        }
        for (String k : repl.keySet()) {
            if (!used.contains(k)) throw new IllegalStateException("Placeholder not found in manifest: " + k);
        }

        byte[] styleOffsets = new byte[4 * styleCount];
        System.arraycopy(data, offsetsPos + 4 * count, styleOffsets, 0, styleOffsets.length);
        byte[] styles = new byte[0];
        if (styleCount > 0 && stylesStart > 0) {
            styles = Arrays.copyOfRange(data, poolStart + stylesStart, poolStart + poolSize);
        }

        ByteArrayOutputStream strData = new ByteArrayOutputStream();
        int[] offs = new int[count];
        for (int i = 0; i < count; i++) {
            offs[i] = strData.size();
            byte[] enc = utf8 ? encodeUtf8(strs[i]) : encodeUtf16(strs[i]);
            strData.write(enc, 0, enc.length);
        }
        while (strData.size() % 4 != 0) strData.write(0);

        int newStringsStart = poolHeader + 4 * count + 4 * styleCount;
        int newPoolSize = newStringsStart + strData.size() + styles.length;
        int newStylesStart = styles.length > 0 ? newStringsStart + strData.size() : 0;
        int total = data.length - poolSize + newPoolSize;

        ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        out.put(data, 0, fileHeader);
        out.putShort((short) POOL_TYPE);
        out.putShort((short) poolHeader);
        out.putInt(newPoolSize);
        out.putInt(count);
        out.putInt(styleCount);
        out.putInt(flags & ~SORTED_FLAG);
        out.putInt(newStringsStart);
        out.putInt(newStylesStart);
        if (poolHeader > 28) out.put(data, poolStart + 28, poolHeader - 28);
        for (int i = 0; i < count; i++) out.putInt(offs[i]);
        out.put(styleOffsets);
        out.put(strData.toByteArray());
        out.put(styles);
        int restStart = poolStart + poolSize;
        out.put(data, restStart, data.length - restStart);
        out.putInt(4, total);
        return out.array();
    }

    private static String readUtf8(byte[] d, int pos) {
        int b = d[pos] & 0xFF;
        pos += (b & 0x80) != 0 ? 2 : 1;               // UTF-16 length (skipped)
        b = d[pos] & 0xFF;
        int len;
        if ((b & 0x80) != 0) {
            len = ((b & 0x7F) << 8) | (d[pos + 1] & 0xFF);
            pos += 2;
        } else {
            len = b;
            pos += 1;
        }
        return new String(d, pos, len, StandardCharsets.UTF_8);
    }

    private static String readUtf16(byte[] d, int pos) {
        int len = (d[pos] & 0xFF) | ((d[pos + 1] & 0xFF) << 8);
        if ((len & 0x8000) != 0) {
            int low = (d[pos + 2] & 0xFF) | ((d[pos + 3] & 0xFF) << 8);
            len = ((len & 0x7FFF) << 16) | low;
            pos += 4;
        } else {
            pos += 2;
        }
        return new String(d, pos, len * 2, StandardCharsets.UTF_16LE);
    }

    private static void writeLen8(ByteArrayOutputStream o, int len) {
        if (len > 0x7F) {
            o.write(0x80 | ((len >> 8) & 0x7F));
            o.write(len & 0xFF);
        } else {
            o.write(len);
        }
    }

    private static byte[] encodeUtf8(String s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        writeLen8(o, s.length());
        writeLen8(o, bytes.length);
        o.write(bytes, 0, bytes.length);
        o.write(0);
        return o.toByteArray();
    }

    private static byte[] encodeUtf16(String s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int len = s.length();
        if (len > 0x7FFF) {
            int hi = 0x8000 | (len >> 16);
            o.write(hi & 0xFF);
            o.write((hi >> 8) & 0xFF);
        }
        int lo = len & 0xFFFF;
        o.write(lo & 0xFF);
        o.write((lo >> 8) & 0xFF);
        byte[] chars = s.getBytes(StandardCharsets.UTF_16LE);
        o.write(chars, 0, chars.length);
        o.write(0);
        o.write(0);
        return o.toByteArray();
    }
}
