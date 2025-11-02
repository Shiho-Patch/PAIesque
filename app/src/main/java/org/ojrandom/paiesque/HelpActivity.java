package org.ojrandom.paiesque;

import android.os.Bundle;
import android.webkit.WebView;

import androidx.appcompat.app.AppCompatActivity;

public class HelpActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help); // This will be a simple layout with just a WebView

        WebView webView = findViewById(R.id.webview_help);
        webView.loadUrl("file:///android_asset/gadgetbridge_help.html");
    }
}