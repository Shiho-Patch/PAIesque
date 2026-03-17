package org.ojrandom.paiesque;

import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebSettings;

import androidx.appcompat.app.AppCompatActivity;

public class HelpActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help);

        WebView webView = findViewById(R.id.webview_help);
        configureWebViewSecurity(webView);

        // Load the single English help file
        webView.loadUrl("file:///android_asset/help.html");
    }

    private void configureWebViewSecurity(WebView webView) {
        WebSettings settings = webView.getSettings();

        // Security: Disable JavaScript for local content
        settings.setJavaScriptEnabled(false);

        // Security: Restrict file access
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);

        // Performance
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
    }
}