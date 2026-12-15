package com.starpos.enterprise;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.PrintWriter;
import java.io.StringWriter;

public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final SharedPreferences prefs = getSharedPreferences("crash", MODE_PRIVATE);

        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            prefs.edit().putString("trace", sw.toString()).commit();
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(1);
        });

        String trace = prefs.getString("trace", null);
        if (trace != null) {
            prefs.edit().remove("trace").commit();
            TextView err = new TextView(this);
            err.setText("CRASH LOG:\n\n" + trace);
            err.setTextSize(11);
            err.setPadding(16, 16, 16, 16);
            ScrollView sv = new ScrollView(this);
            sv.addView(err);
            setContentView(sv);
            return;
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(24, 24, 24, 24);
        layout.setBackgroundColor(Color.rgb(242, 245, 250));

        TextView title = new TextView(this);
        title.setText("STAR POS");
        title.setTextSize(32);
        title.setTextColor(Color.rgb(20, 50, 90));
        title.setGravity(Gravity.CENTER);

        TextView subtitle = new TextView(this);
        subtitle.setText("Enterprise Smart Distribution System");
        subtitle.setTextSize(16);
        subtitle.setTextColor(Color.DKGRAY);
        subtitle.setGravity(Gravity.CENTER);

        layout.addView(title);
        layout.addView(subtitle);

        setContentView(layout);
    }
}
