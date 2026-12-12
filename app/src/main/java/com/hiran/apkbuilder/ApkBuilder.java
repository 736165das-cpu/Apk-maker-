package com.hiran.apkbuilder;

import android.content.Context;

import com.android.apksig.ApkSigner;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class ApkBuilder {

    public static class Options {
        public String appName;
        public String packageName;
        public String url;      // site URL (null when building from HTML)
        public byte[] html;     // single HTML file
        public byte[] siteZip;  // zip of a whole website
        public byte[] iconPng;  // optional icon (PNG bytes)
    }

    private static final String NAME_PLACEHOLDER = "HiranTemplateAppName";
    private static final String PKG_PLACEHOLDER = "com.hiran.tplapp.placeholder";

    /** Counts bytes written, needed to align stored entries. */
    private static class CountingOut extends FilterOutputStream {
        long count = 0;
        CountingOut(OutputStream o) { super(o); }
        @Override public void write(int b) throws IOException { out.write(b); count++; }
        @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); count += len; }
    }

    public static File build(Context ctx, Options o) throws Exception {
        File cache = ctx.getCacheDir();
        File template = new File(cache, "template.apk");
        File unsigned = new File(cache, "unsigned.apk");
        File signed = new File(cache, "signed.apk");
        copyAsset(ctx, "template.apk", template);
        if (unsigned.exists()) unsigned.delete();
        if (signed.exists()) signed.delete();

        // files that get added to / replaced in the template
        Map<String, byte[]> extra = new LinkedHashMap<>();
        String url = o.url == null ? "" : o.url;
        extra.put("assets/app_config.txt", url.getBytes(StandardCharsets.UTF_8));
        if (o.siteZip != null) {
            addSiteZip(extra, o.siteZip);
        } else if (o.html != null) {
            extra.put("assets/www/index.html", o.html);
        }

        Map<String, String> repl = new HashMap<>();
        repl.put(NAME_PLACEHOLDER, o.appName);
        repl.put(PKG_PLACEHOLDER, o.packageName);

        try (ZipFile zf = new ZipFile(template);
             CountingOut co = new CountingOut(new BufferedOutputStream(new FileOutputStream(unsigned)));
             ZipOutputStream zos = new ZipOutputStream(co)) {

            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                if (e.isDirectory() || name.startsWith("META-INF/") || extra.containsKey(name)) continue;
                byte[] bytes = readAll(zf.getInputStream(e));
                if (name.equals("AndroidManifest.xml")) {
                    bytes = AxmlPatcher.replaceStrings(bytes, repl);
                } else if (o.iconPng != null && name.startsWith("res/") && name.endsWith(".png")) {
                    bytes = o.iconPng;
                }
                writeEntry(zos, co, name, bytes, e.getMethod() == ZipEntry.STORED);
            }
            for (Map.Entry<String, byte[]> x : extra.entrySet()) {
                writeEntry(zos, co, x.getKey(), x.getValue(), false);
            }
        }

        // sign (v1 + v2) with the key bundled in this app
        byte[] keyBytes = readAll(ctx.getAssets().open("sign_key.pk8"));
        byte[] certBytes = readAll(ctx.getAssets().open("sign_cert.der"));
        PrivateKey pk = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(certBytes));
        ApkSigner.SignerConfig sc = new ApkSigner.SignerConfig.Builder("hiran", pk, Collections.singletonList(cert)).build();
        new ApkSigner.Builder(Collections.singletonList(sc))
                .setInputApk(unsigned)
                .setOutputApk(signed)
                .setMinSdkVersion(21)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .build()
                .sign();
        unsigned.delete();
        return signed;
    }

    private static void writeEntry(ZipOutputStream zos, CountingOut co, String name, byte[] b, boolean stored) throws IOException {
        ZipEntry ze = new ZipEntry(name);
        if (stored) {
            ze.setMethod(ZipEntry.STORED);
            ze.setSize(b.length);
            ze.setCompressedSize(b.length);
            CRC32 crc = new CRC32();
            crc.update(b);
            ze.setCrc(crc.getValue());
            int nameLen = name.getBytes(StandardCharsets.UTF_8).length;
            int pad = (int) ((4 - ((co.count + 30 + nameLen) % 4)) % 4);
            if (pad > 0) {
                int extraLen = pad + 4;
                byte[] ex = new byte[extraLen];
                ex[0] = (byte) 0x35;
                ex[1] = (byte) 0xD9;
                ex[2] = (byte) (extraLen - 4);
                ex[3] = 0;
                ze.setExtra(ex);
            }
        } else {
            ze.setMethod(ZipEntry.DEFLATED);
        }
        zos.putNextEntry(ze);
        zos.write(b);
        zos.closeEntry();
    }

    private static void addSiteZip(Map<String, byte[]> extra, byte[] zip) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String n = e.getName().replace('\\', '/');
                while (n.startsWith("/")) n = n.substring(1);
                if (n.isEmpty() || n.contains("../") || n.startsWith("__MACOSX/")) continue;
                files.put(n, readNoClose(zin));
            }
        }
        // zip made from a folder: index.html sits inside one top-level folder
        String prefix = "";
        if (!files.containsKey("index.html")) {
            for (String k : files.keySet()) {
                if (k.endsWith("/index.html") && k.indexOf('/') == k.lastIndexOf('/')) {
                    prefix = k.substring(0, k.indexOf('/') + 1);
                    break;
                }
            }
        }
        if (!files.containsKey("index.html") && prefix.isEmpty()) {
            throw new IOException("ZIP এর ভেতরে index.html পাওয়া যায়নি");
        }
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            String k = f.getKey();
            if (!prefix.isEmpty()) {
                if (!k.startsWith(prefix)) continue;
                k = k.substring(prefix.length());
            }
            extra.put("assets/www/" + k, f.getValue());
        }
    }

    private static void copyAsset(Context ctx, String asset, File dst) throws IOException {
        try (InputStream in = ctx.getAssets().open(asset); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static byte[] readNoClose(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }
}
