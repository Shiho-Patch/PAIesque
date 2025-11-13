package org.ojrandom.paiesque;

import android.os.Bundle;
import android.webkit.WebView;

import androidx.appcompat.app.AppCompatActivity;

public class HelpActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help);

        WebView webView = findViewById(R.id.webview_help);

        // Load appropriate language HTML
        String currentLanguage = getResources().getConfiguration().locale.getLanguage();
        if (currentLanguage.equals("de")) {
            webView.loadUrl("file:///android_asset/gadgetbridge_help_de.html");
        } else {
            webView.loadUrl("file:///android_asset/gadgetbridge_help.html");
        }
    }
}