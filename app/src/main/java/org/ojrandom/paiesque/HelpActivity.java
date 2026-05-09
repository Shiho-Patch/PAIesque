package org.ojrandom.paiesque;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.webkit.WebView;
import android.webkit.WebSettings;
import android.content.res.TypedArray;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;

public class HelpActivity extends AppCompatActivity {

    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help);

        // Set up the toolbar
        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Help");
        }

        webView = findViewById(R.id.webview_help);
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

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.help_menu, menu);

        // Find the SearchView and configure it
        SearchView searchView = (SearchView) menu.findItem(R.id.action_search).getActionView();
        searchView.setQueryHint("Search help…");
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                // When user presses the search key, just call findAllAsync again
                webView.findAllAsync(query);
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                if (newText.isEmpty()) {
                    webView.clearMatches();
                } else {
                    webView.findAllAsync(newText);
                }
                return true;
            }
        });

        // Clear highlights when the search view is closed
        searchView.setOnCloseListener(() -> {
            webView.clearMatches();
            return false;  // let the system handle the close animation
        });

        return true;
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