
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    LinearLayout layout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 30, 20, 20);
        layout.setBackgroundColor(Color.rgb(242, 245, 250));

        TextView title = new TextView(this);
        title.setText("STAR POS");
        title.setTextSize(30);
        title.setTextColor(Color.rgb(20, 50, 90));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 10, 0, 5);
        layout.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Enterprise Smart Distribution System");
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        layout.addView(subtitle);

        addCard("Today's Sales", "Rs. 0");
        addCard("Today's Profit", "Rs. 0");
        addCard("Total Products", "0");
        addCard("Low Stock Products", "0");

        addButton("NEW SALE");
        addButton("PRODUCTS & INVENTORY");
        addButton("PURCHASE MANAGEMENT");
        addButton("CUSTOMERS & SUPPLIERS");
        addButton("ACCOUNTS & REPORTS");
        addButton("BRANCH & WAREHOUSE");

        setContentView(layout);
    }

    void addCard(String heading, String value) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(18, 12, 18, 12);
        card.setBackgroundColor(Color.WHITE);

        TextView name = new TextView(this);
        name.setText(heading);
        name.setTextSize(14);
        name.setTextColor(Color.DKGRAY);

        TextView amount = new TextView(this);
        amount.setText(value);
        amount.setTextSize(23);
        amount.setTextColor(Color.rgb(20, 50, 90));

        card.addView(name);
        card.addView(amount);

        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
        params.setMargins(0, 8, 0, 8);

        layout.addView(card, params);
    }

    void addButton(String text) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(15);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER);
        button.setPadding(12, 16, 12, 16);
        button.setBackgroundColor(Color.rgb(20, 65, 110));

        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
        params.setMargins(0, 5, 0, 5);

        layout.addView(button, params);
    }
}

      
