package org.ojrandom.paiesque;

import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebSettings;
import android.content.res.TypedArray;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;

public class HelpActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help);

        WebView webView = findViewById(R.id.webview_help);
        configureWebViewSecurity(webView);

        // Get current theme colors
        TypedArray ta = obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                com.google.android.material.R.attr.colorSurface,
                com.google.android.material.R.attr.colorPrimary
        });

        String textColor = String.format("#%06X", (0xFFFFFF & ta.getColor(0, 0xFFFFFFFF)));
        String bgColor = String.format("#%06X", (0xFFFFFF & ta.getColor(1, 0xFF000000)));
        String linkColor = String.format("#%06X", (0xFFFFFF & ta.getColor(2, 0xFF2196F3)));
        ta.recycle();

        // Inject colors into HTML
        String html = loadHelpHtml();
        html = html.replace("${textColor}", textColor)
                .replace("${bgColor}", bgColor)
                .replace("${linkColor}", linkColor);

        webView.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
    }

    private String loadHelpHtml() {
        // Simple helper to load the HTML file
        try {
            java.io.InputStream is = getAssets().open("help.html");
            int size = is.available();
            byte[] buffer = new byte[size];
            is.read(buffer);
            is.close();
            return new String(buffer, "UTF-8");
        } catch (Exception e) {
            return "<html><body>Error loading help</body></html>";
        }
    }

    private void configureWebViewSecurity(WebView webView) {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
    }
}