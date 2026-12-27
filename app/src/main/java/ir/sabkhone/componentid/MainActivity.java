package ir.sabkhone.componentid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_GALLERY = 1;
    private static final int REQ_CAMERA = 2;

    private final List<LinearLayout> sections = new ArrayList<>();
    private Spinner bandCountSpinner;
    private final Spinner[] bandSpinners = new Spinner[6];
    private final View[] bandSwatches = new View[6];
    private final LinearLayout[] bandRows = new LinearLayout[6];
    private TextView resistorResult;
    private TextView photoStatus;
    private ImageView photoView;
    private Bitmap currentPhoto;
    private EditText smdInput, capInput;
    private TextView smdResult, capResult, updateStatus;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(0xFFF7F3EC);

        TextView title = new TextView(this);
        title.setText("قطعه‌شناس");
        title.setTextSize(26);
        title.setTextColor(0xFF4E342E);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(14), 0, dp(2));
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("شناسایی مقدار قطعات الکترونیکی از روی رنگ و کد — آفلاین");
        sub.setTextSize(13);
        sub.setTextColor(0xFF6D4C41);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, dp(8));
        root.addView(sub);

        // tab bar
        String[] tabs = {"مقاومت رنگی", "از روی عکس", "مقاومت SMD", "خازن سرامیکی", "درباره و به‌روزرسانی"};
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button[] tabBtns = new Button[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(tabs[i]);
            b.setOnClickListener(v -> showSection(idx, tabBtns));
            tabBtns[i] = b;
            tabRow.addView(b);
        }
        hsv.addView(tabRow);
        root.addView(hsv);

        ScrollView scroll = new ScrollView(this);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(holder);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        holder.addView(buildResistorSection());
        holder.addView(buildPhotoSection());
        holder.addView(buildSmdSection());
        holder.addView(buildCapSection());
        holder.addView(buildAboutSection());
        showSection(0, tabBtns);
        setContentView(root);

        recalcResistor();
        checkForUpdate(false); // silent on launch; dialog only if newer
    }

    private void showSection(int idx, Button[] tabBtns) {
        for (int i = 0; i < sections.size(); i++)
            sections.get(i).setVisibility(i == idx ? View.VISIBLE : View.GONE);
        for (int i = 0; i < tabBtns.length; i++)
            tabBtns[i].setTextColor(i == idx ? 0xFF1565C0 : 0xFF424242);
    }

    private LinearLayout section() {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        sections.add(s);
        return s;
    }

    private TextView label(String text, float size) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(0xFF3E2723);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private TextView resultBox() {
        TextView t = new TextView(this);
        t.setTextSize(20);
        t.setTextColor(0xFF1B5E20);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(14), dp(8), dp(14));
        t.setBackgroundColor(0xFFE8F5E9);
        return t;
    }

    // ---------- resistor (manual + corrected detection share these spinners) ----------
    private LinearLayout buildResistorSection() {
        LinearLayout s = section();
        s.addView(label("تعداد نوارها:", 16));
        bandCountSpinner = new Spinner(this);
        bandCountSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"۴ نوار", "۵ نوار", "۶ نوار"}));
        bandCountSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { refreshBandRows(); recalcResistor(); }
            public void onNothingSelected(AdapterView<?> p) {}
        });
        s.addView(bandCountSpinner);

        String[] names = new String[BandColor.values().length];
        for (int i = 0; i < names.length; i++) names[i] = BandColor.values()[i].faName;
        String[] roles = {"نوار ۱ (رقم)", "نوار ۲ (رقم)", "نوار ۳", "نوار ۴", "نوار ۵", "نوار ۶ (ضریب دمایی)"};
        BandColor[] defaults = {BandColor.BROWN, BandColor.BLACK, BandColor.RED,
                BandColor.GOLD, BandColor.BROWN, BandColor.RED};
        for (int i = 0; i < 6; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView role = label(roles[i], 15);
            role.setLayoutParams(new LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(role);
            View sw = new View(this);
            sw.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
            row.addView(sw);
            bandSwatches[i] = sw;
            Spinner sp = new Spinner(this);
            sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
            sp.setSelection(defaults[i].ordinal());
            final int idx = i;
            sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    bandSwatches[idx].setBackgroundColor(BandColor.values()[pos].argb);
                    recalcResistor();
                }
                public void onNothingSelected(AdapterView<?> p) {}
            });
            sp.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(sp);
            bandSpinners[i] = sp;
            bandRows[i] = row;
            s.addView(row);
        }
        Button reverse = new Button(this);
        reverse.setText("برعکس کن (اگر جهت خواندن اشتباه است)");
        reverse.setOnClickListener(v -> reverseBands());
        s.addView(reverse);
        resistorResult = resultBox();
        s.addView(resistorResult);
        s.addView(label("نکته: نوار تلرانس (معمولاً طلایی یا نقره‌ای) باید آخرین نوار باشد. "
                + "اگر از عکس تشخیص داده شود و رنگی اشتباه بود، همان‌جا از این فهرست اصلاحش کن؛ مقدار زنده حساب می‌شود.", 13));
        refreshBandRows();
        return s;
    }

    private int bandCount() { return bandCountSpinner.getSelectedItemPosition() + 4; }

    private void refreshBandRows() {
        int n = bandCount();
        String[][] rolesByCount = {
                {"نوار ۱ (رقم)", "نوار ۲ (رقم)", "نوار ۳ (ضریب)", "نوار ۴ (تلرانس)"},
                {"نوار ۱ (رقم)", "نوار ۲ (رقم)", "نوار ۳ (رقم)", "نوار ۴ (ضریب)", "نوار ۵ (تلرانس)"},
                {"نوار ۱ (رقم)", "نوار ۲ (رقم)", "نوار ۳ (رقم)", "نوار ۴ (ضریب)", "نوار ۵ (تلرانس)", "نوار ۶ (ضریب دمایی)"}};
        for (int i = 0; i < 6; i++) {
            bandRows[i].setVisibility(i < n ? View.VISIBLE : View.GONE);
            if (i < n) ((TextView) bandRows[i].getChildAt(0)).setText(rolesByCount[n - 4][i]);
            bandSwatches[i].setBackgroundColor(
                    BandColor.values()[bandSpinners[i].getSelectedItemPosition()].argb);
        }
    }

    private BandColor[] selectedBands() {
        int n = bandCount();
        BandColor[] out = new BandColor[n];
        for (int i = 0; i < n; i++)
            out[i] = BandColor.values()[bandSpinners[i].getSelectedItemPosition()];
        return out;
    }

    private void setBands(BandColor[] bands) {
        if (bands.length >= 4 && bands.length <= 6)
            bandCountSpinner.setSelection(bands.length - 4);
        for (int i = 0; i < bands.length && i < 6; i++)
            bandSpinners[i].setSelection(bands[i].ordinal());
        refreshBandRows();
        recalcResistor();
    }

    private void reverseBands() {
        BandColor[] b = selectedBands();
        for (int i = 0, j = b.length - 1; i < j; i++, j--) {
            BandColor t = b[i]; b[i] = b[j]; b[j] = t;
        }
        setBands(b);
    }

    private void recalcResistor() {
        if (resistorResult == null) return;
        try {
            resistorResult.setTextColor(0xFF1B5E20);
            resistorResult.setText(ResistorCode.decode(selectedBands()).describeFa());
        } catch (IllegalArgumentException e) {
            resistorResult.setTextColor(0xFFB71C1C);
            resistorResult.setText(e.getMessage());
        }
    }

    // ---------- photo ----------
    private LinearLayout buildPhotoSection() {
        LinearLayout s = section();
        s.addView(label("مقاومت را افقی و وسط کادر، روی پس‌زمینه ساده و با نور خوب بگذار؛ "
                + "نوارها باید عمودی دیده شوند. بعد از تشخیص، رنگ‌ها در بخش «مقاومت رنگی» قابل اصلاح‌اند.", 15));
        Button gallery = new Button(this);
        gallery.setText("انتخاب عکس از گالری");
        gallery.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "انتخاب عکس"), REQ_GALLERY);
        });
        s.addView(gallery);
        Button camera = new Button(this);
        camera.setText("گرفتن عکس با دوربین");
        camera.setOnClickListener(v -> {
            File dir = new File(getCacheDir(), "shared");
            if (!dir.exists()) dir.mkdirs();
            Uri uri = SimpleFileProvider.uriFor("camera.jpg");
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivityForResult(i, REQ_CAMERA); }
            catch (Exception e) { toast("برنامه دوربین پیدا نشد."); }
        });
        s.addView(camera);
        photoView = new ImageView(this);
        photoView.setAdjustViewBounds(true);
        photoView.setMaxHeight(dp(280));
        s.addView(photoView);
        photoStatus = label("", 15);
        s.addView(photoStatus);
        Button again = new Button(this);
        again.setText("تشخیص دوباره با تعداد نوار فعلی");
        again.setOnClickListener(v -> { if (currentPhoto != null) runDetection(); });
        s.addView(again);
        return s;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;
        try {
            Bitmap bmp;
            if (requestCode == REQ_GALLERY && data != null && data.getData() != null) {
                bmp = decodeSampled(data.getData());
            } else if (requestCode == REQ_CAMERA) {
                bmp = decodeSampled(SimpleFileProvider.uriFor("camera.jpg"));
            } else return;
            if (bmp == null) { photoStatus.setText("عکس خوانده نشد."); return; }
            currentPhoto = bmp;
            photoView.setImageBitmap(bmp);
            runDetection();
        } catch (Exception e) {
            photoStatus.setText("خطا در خواندن عکس: " + e.getMessage());
        }
    }

    private Bitmap decodeSampled(Uri uri) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        int sample = 1;
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap bmp;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            bmp = BitmapFactory.decodeStream(in, null, opts);
        }
        if (bmp == null) return null;
        // apply EXIF rotation when available
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            ExifInterface exif = new ExifInterface(in);
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int deg = o == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                    : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            }
        } catch (Exception ignored) {}
        return bmp;
    }

    private void runDetection() {
        try {
            int targetW = 800;
            Bitmap scaled = currentPhoto.getWidth() > targetW
                    ? Bitmap.createScaledBitmap(currentPhoto, targetW,
                            Math.max(1, currentPhoto.getHeight() * targetW / currentPhoto.getWidth()), true)
                    : currentPhoto;
            int w = scaled.getWidth(), h = scaled.getHeight();
            int[] px = new int[w * h];
            scaled.getPixels(px, 0, w, 0, 0, w, h);
            ColorDetector.Detection d = ColorDetector.detect(px, w, h, bandCount());
            setBands(d.bands);
            StringBuilder sb = new StringBuilder("رنگ‌های تشخیص‌داده‌شده: ");
            for (int i = 0; i < d.bands.length; i++) {
                if (i > 0) sb.append("، ");
                sb.append(d.bands[i].faName)
                  .append(" (").append(Math.round(d.confidence[i] * 100)).append("٪)");
            }
            if (d.reversedLikely) sb.append("\nجهت مقاومت برعکس بود و خودکار اصلاح شد.");
            sb.append("\nاگر رنگی اشتباه است در بخش «مقاومت رنگی» اصلاحش کن؛ مقدار آنجا زنده حساب می‌شود.");
            photoStatus.setText(sb.toString());
            toast("تشخیص انجام شد؛ نتیجه در بخش مقاومت رنگی است.");
        } catch (IllegalArgumentException e) {
            photoStatus.setText(e.getMessage());
        } catch (Exception e) {
            photoStatus.setText("تشخیص انجام نشد: " + e.getMessage());
        }
    }

    // ---------- SMD / capacitor (typed code in v0.1; OCR is phase 2) ----------
    private LinearLayout buildSmdSection() {
        LinearLayout s = section();
        s.addView(label("کد روی مقاومت SMD را تایپ کن (مثل 103 یعنی ۱۰ کیلواهم، 4R7 یعنی ۴٫۷ اهم). "
                + "خواندن خودکار کد از عکس در نسخه بعد می‌آید.", 15));
        smdInput = codeInput("مثلاً 103");
        s.addView(smdInput);
        Button b = new Button(this);
        b.setText("حساب کن");
        b.setOnClickListener(v -> {
            try { smdResult.setTextColor(0xFF1B5E20); smdResult.setText(SmdCode.decode(smdInput.getText().toString()).describeFa()); }
            catch (IllegalArgumentException e) { smdResult.setTextColor(0xFFB71C1C); smdResult.setText(e.getMessage()); }
        });
        s.addView(b);
        smdResult = resultBox();
        s.addView(smdResult);
        return s;
    }

    private LinearLayout buildCapSection() {
        LinearLayout s = section();
        s.addView(label("کد روی خازن سرامیکی را تایپ کن (مثل 104 یعنی ۱۰۰ نانوفاراد؛ حرف آخر تلرانس است، مثل 104K). "
                + "خواندن خودکار کد از عکس در نسخه بعد می‌آید.", 15));
        capInput = codeInput("مثلاً 104");
        s.addView(capInput);
        Button b = new Button(this);
        b.setText("حساب کن");
        b.setOnClickListener(v -> {
            try { capResult.setTextColor(0xFF1B5E20); capResult.setText(CapacitorCode.decode(capInput.getText().toString()).describeFa()); }
            catch (IllegalArgumentException e) { capResult.setTextColor(0xFFB71C1C); capResult.setText(e.getMessage()); }
        });
        s.addView(b);
        capResult = resultBox();
        s.addView(capResult);
        return s;
    }

    private EditText codeInput(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(20);
        e.setGravity(Gravity.CENTER);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        e.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        return e;
    }

    // ---------- about / update ----------
    private LinearLayout buildAboutSection() {
        LinearLayout s = section();
        s.addView(label("قطعه‌شناس — نسخه " + currentVersion() + "\n"
                + "شناسایی مقدار مقاومت از روی نوارهای رنگی و عکس، کد مقاومت SMD و کد خازن سرامیکی. "
                + "کاملاً آفلاین کار می‌کند؛ فقط بررسی به‌روزرسانی به اینترنت نیاز دارد.\n"
                + "ساخته sabkhone", 15));
        Button check = new Button(this);
        check.setText("بررسی به‌روزرسانی");
        check.setOnClickListener(v -> checkForUpdate(true));
        s.addView(check);
        updateStatus = label("", 14);
        s.addView(updateStatus);
        return s;
    }

    private String currentVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "0.1.0"; }
    }

    private void checkForUpdate(final boolean manual) {
        if (manual) updateStatus.setText("در حال بررسی…");
        new Thread(() -> {
            String error = null;
            UpdateChecker.Release rel = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(UpdateChecker.latestReleaseUrl()).openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", "component-identifier-android");
                c.setRequestProperty("Accept", "application/vnd.github+json");
                int code = c.getResponseCode();
                if (code == 404) {
                    error = "هنوز نسخه‌ای برای دانلود منتشر نشده است.";
                } else if (code != 200) {
                    error = "سرور به‌روزرسانی پاسخ نداد (کد " + code + ").";
                } else {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    rel = UpdateChecker.parseReleaseJson(sb.toString());
                    if (rel == null) error = "پاسخ سرور به‌روزرسانی خوانده نشد.";
                }
            } catch (Exception e) {
                error = "اتصال به اینترنت برقرار نشد؛ بعداً دوباره تلاش کن.";
            }
            final String err = error;
            final UpdateChecker.Release release = rel;
            runOnUiThread(() -> {
                if (err != null) {
                    if (manual) updateStatus.setText(err);
                    return;
                }
                if (UpdateChecker.isNewer(release.tag, currentVersion())) {
                    updateStatus.setText("نسخه جدید " + release.tag + " آماده است.");
                    showUpdateDialog(release);
                } else if (manual) {
                    updateStatus.setText("همین نسخه (" + currentVersion() + ") آخرین نسخه است.");
                }
            });
        }).start();
    }

    private void showUpdateDialog(UpdateChecker.Release rel) {
        String notes = rel.notes == null ? "" : rel.notes.trim();
        if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
        String msg = "نسخه " + rel.tag + " منتشر شده است (نسخه فعلی: " + currentVersion() + ")."
                + (notes.isEmpty() ? "" : "\n\n" + notes);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("به‌روزرسانی قطعه‌شناس")
                .setMessage(msg)
                .setNegativeButton("بعداً", null);
        if (rel.apkUrl != null) {
            b.setPositiveButton("دانلود و نصب", (d, w) -> downloadAndInstall(rel.apkUrl));
        } else {
            b.setPositiveButton("باشه", null);
            b.setMessage(msg + "\n\nفایل نصب در این نسخه پیدا نشد.");
        }
        b.show();
    }

    private void downloadAndInstall(String url) {
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("در حال دانلود به‌روزرسانی…")
                .setView(bar)
                .setCancelable(false)
                .create();
        dialog.show();
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "shared");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "update.apk");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "component-identifier-android");
                c.setInstanceFollowRedirects(true);
                int total = c.getContentLength();
                try (InputStream in = c.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            runOnUiThread(() -> bar.setProgress(pct));
                        }
                    }
                }
                runOnUiThread(() -> { dialog.dismiss(); installApk(out); });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    dialog.dismiss();
                    updateStatus.setText("دانلود به‌روزرسانی انجام نشد؛ اینترنت را بررسی کن و دوباره تلاش کن.");
                });
            }
        }).start();
    }

    private void installApk(File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle("اجازه نصب لازم است")
                    .setMessage("برای نصب به‌روزرسانی، در صفحه بعد اجازه «نصب برنامه‌های ناشناخته» را برای قطعه‌شناس روشن کن، بعد دوباره «بررسی به‌روزرسانی» را بزن.")
                    .setPositiveButton("رفتن به تنظیمات", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) { toast("صفحه تنظیمات باز نشد."); }
                    })
                    .setNegativeButton("بعداً", null)
                    .show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(SimpleFileProvider.uriFor(apk.getName()),
                "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); }
        catch (Exception e) { updateStatus.setText("نصب‌کننده اندروید باز نشد."); }
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); }
}
