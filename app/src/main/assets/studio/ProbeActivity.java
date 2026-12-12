package studio.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;

/** Runs inside the generated app. Only an explicit test launch returns this window's content. */
public abstract class ProbeActivity extends Activity {
    private boolean testing;
    private boolean done;
    private int visible;
    private int issues;
    private boolean matched;
    private final StringBuilder report = new StringBuilder();

    protected abstract void build(Bundle state);

    @Override protected final void onCreate(Bundle state) {
        super.onCreate(state);
        testing = "com.droidrig.app".equals(getCallingPackage()) &&
            "com.droidrig.app.STUDIO_PREVIEW".equals(getIntent().getAction());
        if (!testing) {
            build(state);
            return;
        }
        try {
            build(state);
            final View root = getWindow().getDecorView();
            root.postDelayed(new Runnable() {
                @Override public void run() {
                    try {
                        String click = getIntent().getStringExtra("click");
                        if (click != null && click.length() > 0 && !clickLabel(root, click)) {
                            problem("No clickable label: " + click);
                        }
                        root.postDelayed(new Runnable() {
                            @Override public void run() {
                                try { capture(root); }
                                catch (RuntimeException error) { fail(error); }
                            }
                        }, 500);
                    } catch (RuntimeException error) { fail(error); }
                }
            }, 700);
        } catch (RuntimeException error) { fail(error); }
    }

    private boolean clickLabel(View v, String label) {
        if (!v.isShown()) return false;
        if (v instanceof TextView && !(v instanceof EditText) && v.isEnabled() && v.isClickable() &&
            label.equalsIgnoreCase(((TextView) v).getText().toString().trim())) return v.performClick();
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int n = 0; n < group.getChildCount(); n++) {
                if (clickLabel(group.getChildAt(n), label)) return true;
            }
        }
        return false;
    }

    private void problem(String message) {
        issues++;
        if (report.length() < 4500) report.append("Issue: ").append(message).append('\n');
    }

    private void inspect(View v, String expected) {
        Rect bounds = new Rect();
        if (!v.isShown() || !v.getGlobalVisibleRect(bounds)) return;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int n = 0; n < group.getChildCount(); n++) inspect(group.getChildAt(n), expected);
            return;
        }
        visible++;
        String label = "";
        if (v instanceof TextView && !(v instanceof EditText)) {
            TextView text = (TextView) v;
            label = text.getText().toString();
            if (expected != null && label.contains(expected)) matched = true;
            if (label.length() > 90) label = label.substring(0, 90);
            if (text.getLayout() != null && text.getLayout().getHeight() >
                    text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom() + 2 &&
                    !text.canScrollVertically(1)) problem("Possible clipped text: " + label);
        }
        if (v.isClickable() && Math.min(v.getWidth(), v.getHeight()) < 40 * getResources().getDisplayMetrics().density) {
            problem("Small tap target: " + label);
        }
        if (report.length() < 3600) report.append(v.getClass().getSimpleName()).append(' ')
            .append(bounds.toShortString()).append(' ').append(label).append('\n');
    }

    private void capture(View root) {
        if (done || isFinishing()) return;
        String expected = getIntent().getStringExtra("expect");
        inspect(findViewById(android.R.id.content), expected);
        if (visible == 0) problem("No visible content");
        if (expected != null && expected.length() > 0 && !matched) problem("Missing text: " + expected);
        float scale = Math.min(1f, 800f / Math.max(root.getWidth(), root.getHeight()));
        Bitmap image = Bitmap.createBitmap(Math.max(1, (int)(root.getWidth() * scale)),
            Math.max(1, (int)(root.getHeight() * scale)), Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            Canvas canvas = new Canvas(image);
            canvas.scale(scale, scale);
            root.draw(canvas);
            image.compress(Bitmap.CompressFormat.JPEG, 78, bytes);
        } finally { image.recycle(); }
        reply("Rendered " + visible + " views, " + issues + " issues.\n" + report,
            issues == 0, bytes.size() < 400000 ? bytes.toByteArray() : null);
    }

    private void fail(RuntimeException failure) {
        String trace = android.util.Log.getStackTraceString(failure);
        reply("Crash: " + trace.substring(0, Math.min(3000, trace.length())), false, null);
    }

    private void reply(String text, boolean passed, byte[] jpeg) {
        if (done) return;
        done = true;
        setResult(RESULT_OK, new Intent().putExtra("report", text).putExtra("passed", passed).putExtra("image", jpeg));
        finish();
    }
}
