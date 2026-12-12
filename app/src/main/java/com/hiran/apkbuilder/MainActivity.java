package com.hiran.apkbuilder;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final int REQ_SITE = 1;
    private static final int REQ_ICON = 2;

    private static final int BG = 0xFF0B0F1A;
    private static final int CARD = 0xFF141B2D;
    private static final int NEON = 0xFF00E5FF;
    private static final int TEXT = 0xFFE6F1FF;
    private static final int MUTED = 0xFF8FA3BF;

    private EditText etName, etPkg, etUrl, etHtml;
    private RadioButton rbUrl, rbHtml;
    private LinearLayout urlBox, htmlBox;
    private TextView tvFile, tvStatus;
    private ImageView ivIcon;
    private Button btnBuild, btnInstall;

    private byte[] pickedHtml, pickedZip, iconPng;
    private File lastApk;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(28), dp(16), dp(36));
        sv.addView(root);
        setContentView(sv);

        root.addView(label("Hiran APK Builder", 26, NEON, true));
        root.addView(label("HTML বা সাইটের URL থেকে APK বানাও (ফোনের ভেতরেই)", 14, MUTED, false), lp(4));

        root.addView(label("১. অ্যাপের নাম", 15, TEXT, true), lp(22));
        etName = edit("যেমন: My App");
        root.addView(etName, lp(6));

        root.addView(label("২. Package name (খালি রাখলে নিজে বানাবে)", 15, TEXT, true), lp(18));
        etPkg = edit("com.hiran.myapp");
        etPkg.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(etPkg, lp(6));

        root.addView(label("৩. আইকন (ঐচ্ছিক)", 15, TEXT, true), lp(18));
        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);
        ivIcon = new ImageView(this);
        ivIcon.setBackground(box(CARD, NEON, 12));
        ivIcon.setPadding(dp(4), dp(4), dp(4), dp(4));
        iconRow.addView(ivIcon, new LinearLayout.LayoutParams(dp(64), dp(64)));
        Button btnIcon = button("আইকন বাছো");
        btnIcon.setOnClickListener(v -> pick("image/*", REQ_ICON));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(12);
        iconRow.addView(btnIcon, ilp);
        root.addView(iconRow, lp(6));

        root.addView(label("৪. কী থেকে বানাবে?", 15, TEXT, true), lp(18));
        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.HORIZONTAL);
        rbUrl = radio("সাইটের URL");
        rbHtml = radio("HTML / ZIP");
        rg.addView(rbUrl);
        rg.addView(rbHtml);
        root.addView(rg, lp(4));

        urlBox = new LinearLayout(this);
        urlBox.setOrientation(LinearLayout.VERTICAL);
        etUrl = edit("https://example.com");
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlBox.addView(etUrl);
        root.addView(urlBox, lp(6));

        htmlBox = new LinearLayout(this);
        htmlBox.setOrientation(LinearLayout.VERTICAL);
        etHtml = edit("এখানে HTML কোড পেস্ট করো");
        etHtml.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etHtml.setMinLines(6);
        etHtml.setGravity(Gravity.TOP | Gravity.START);
        htmlBox.addView(etHtml);
        TextView or = label("অথবা ফাইল বাছো (.html বা পুরো সাইটের .zip)", 13, MUTED, false);
        htmlBox.addView(or, lp(8));
        Button btnFile = button("HTML / ZIP ফাইল বাছো");
        btnFile.setOnClickListener(v -> pick("*/*", REQ_SITE));
        htmlBox.addView(btnFile, lp(6));
        tvFile = label("", 13, NEON, false);
        htmlBox.addView(tvFile, lp(6));
        root.addView(htmlBox, lp(6));

        rg.setOnCheckedChangeListener((g, id) -> {
            boolean u = id == rbUrl.getId();
            urlBox.setVisibility(u ? View.VISIBLE : View.GONE);
            htmlBox.setVisibility(u ? View.GONE : View.VISIBLE);
        });
        rbUrl.setChecked(true);

        btnBuild = button("APK বানাও");
        btnBuild.setTextSize(17);
        btnBuild.setTypeface(Typeface.DEFAULT_BOLD);
        btnBuild.setOnClickListener(v -> startBuild());
        root.addView(btnBuild, lp(26));

        tvStatus = label("", 14, TEXT, false);
        root.addView(tvStatus, lp(14));

        btnInstall = button("ইনস্টল করো");
        btnInstall.setVisibility(View.GONE);
        btnInstall.setOnClickListener(v -> install());
        root.addView(btnInstall, lp(10));
    }

    // ---------------------------------------------------------------- build

    private void startBuild() {
        final String name = etName.getText().toString().trim();
        if (name.isEmpty()) { status("অ্যাপের নাম দাও"); return; }

        String pkg = etPkg.getText().toString().trim();
        if (pkg.isEmpty()) pkg = "com.hiran.app" + (100000 + new Random().nextInt(900000));
        if (!Pattern.matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+", pkg)) {
            status("Package name ঠিক নেই। ছোট হাতের ইংরেজি অক্ষর, সংখ্যা ও ডট ব্যবহার করো (যেমন com.hiran.myapp)");
            return;
        }

        ApkBuilder.Options o = new ApkBuilder.Options();
        o.appName = name;
        o.packageName = pkg;
        o.iconPng = iconPng;
        if (rbUrl.isChecked()) {
            String u = etUrl.getText().toString().trim();
            if (u.isEmpty()) { status("সাইটের URL দাও"); return; }
            if (!u.startsWith("http")) u = "https://" + u;
            o.url = u;
        } else {
            String pasted = etHtml.getText().toString();
            if (!pasted.trim().isEmpty()) {
                o.html = pasted.getBytes(StandardCharsets.UTF_8);
            } else if (pickedZip != null) {
                o.siteZip = pickedZip;
            } else if (pickedHtml != null) {
                o.html = pickedHtml;
            } else {
                status("HTML কোড পেস্ট করো অথবা ফাইল বাছো");
                return;
            }
        }

        btnBuild.setEnabled(false);
        btnInstall.setVisibility(View.GONE);
        status("বানানো হচ্ছে...");
        final String fileName = name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".apk";

        new Thread(() -> {
            try {
                File apk = ApkBuilder.build(getApplicationContext(), o);
                saveToDownloads(apk, fileName);
                lastApk = apk;
                runOnUiThread(() -> {
                    status("তৈরি হয়েছে!\nDownloads ফোল্ডারে সেভ হয়েছে: " + fileName);
                    btnInstall.setVisibility(View.VISIBLE);
                    btnBuild.setEnabled(true);
                });
            } catch (Throwable t) {
                final String msg = t.toString();
                runOnUiThread(() -> {
                    status("ব্যর্থ: " + msg);
                    btnBuild.setEnabled(true);
                });
            }
        }).start();
    }

    private void saveToDownloads(File apk, String fileName) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        v.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("Downloads এ সেভ করা যায়নি");
        try (OutputStream out = getContentResolver().openOutputStream(uri);
             InputStream in = new FileInputStream(apk)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private void install() {
        if (lastApk == null || !lastApk.exists()) { status("আগে APK বানাও"); return; }
        if (!getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "এই অ্যাপকে ইনস্টলের অনুমতি দাও, তারপর আবার ইনস্টল চাপো", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", lastApk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(i);
    }

    // ---------------------------------------------------------------- pickers

    private void pick(String mime, int req) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        startActivityForResult(i, req);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (req == REQ_ICON) {
                InputStream in = getContentResolver().openInputStream(uri);
                Bitmap src = BitmapFactory.decodeStream(in);
                in.close();
                int w = src.getWidth(), h = src.getHeight(), s = Math.min(w, h);
                Bitmap sq = Bitmap.createBitmap(src, (w - s) / 2, (h - s) / 2, s, s);
                Bitmap icon = Bitmap.createScaledBitmap(sq, 192, 192, true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                icon.compress(Bitmap.CompressFormat.PNG, 100, bo);
                iconPng = bo.toByteArray();
                ivIcon.setImageBitmap(icon);
            } else if (req == REQ_SITE) {
                String name = displayName(uri);
                InputStream in = getContentResolver().openInputStream(uri);
                byte[] bytes = ApkBuilderBridge.readAll(in);
                if (name.toLowerCase().endsWith(".zip")) {
                    pickedZip = bytes;
                    pickedHtml = null;
                } else {
                    pickedHtml = bytes;
                    pickedZip = null;
                }
                tvFile.setText("বাছাই করা: " + name + " (" + (bytes.length / 1024) + " KB)");
            }
        } catch (Throwable t) {
            status("ফাইল পড়া যায়নি: " + t);
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Throwable ignored) { }
        return "file";
    }

    // ---------------------------------------------------------------- ui helpers

    private void status(String s) { tvStatus.setText(s); }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private LinearLayout.LayoutParams lp(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        return p;
    }

    private GradientDrawable box(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView label(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUTED);
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setBackground(box(CARD, 0xFF2A3A5A, 12));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        return e;
    }

    private Button button(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextColor(NEON);
        b.setBackground(box(CARD, NEON, 12));
        return b;
    }

    private RadioButton radio(String t) {
        RadioButton r = new RadioButton(this);
        r.setText(t);
        r.setTextColor(TEXT);
        r.setId(View.generateViewId());
        r.setPadding(dp(4), dp(4), dp(16), dp(4));
        return r;
    }
}
