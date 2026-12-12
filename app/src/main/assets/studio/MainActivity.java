package studio.app;

import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends ProbeActivity {
    private int count;

    @Override protected void build(Bundle state) {
        if (state != null) count = state.getInt("count");
        final LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.WHITE);

        TextView header = new TextView(this);
        header.setText("COUNTER");
        header.setTextSize(16);
        header.setTextColor(Color.DKGRAY);
        header.setGravity(Gravity.CENTER);
        layout.addView(header);

        final TextView value = new TextView(this);
        value.setText(String.valueOf(count));
        value.setTextSize(80);
        value.setTextColor(Color.BLACK);
        value.setGravity(Gravity.CENTER);
        layout.addView(value);

        Button add = new Button(this);
        add.setText("+");
        add.setTextSize(24);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                value.setText(String.valueOf(++count));
            }
        });
        layout.addView(add, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(layout);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("count", count);
        super.onSaveInstanceState(state);
    }
}
