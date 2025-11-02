package org.ojrandom.paiesque;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.BounceInterpolator;
import android.view.animation.ScaleAnimation;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

public class ImportActivity extends AppCompatActivity {

    private ActivityResultLauncher<Intent> filePickerLauncher;
    private FloatingActionButton fab;
    private TextView fabLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_import);

        // Setup WebView
        WebView webView = findViewById(R.id.webview_import);
        webView.setWebViewClient(new WebViewClient());
        webView.loadUrl("file:///android_asset/gadgetbridge_import.html");

        // Get FAB and label
        fab = findViewById(R.id.fab_choose_db);
        fabLabel = findViewById(R.id.fab_label);

        // Setup FAB click listener
        fab.setOnClickListener(v -> openFilePicker());

        // Make FAB super prominent
        makeFabProminent();

        // Initialize file picker launcher
        filePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            Intent resultIntent = new Intent();
                            resultIntent.setData(uri);
                            setResult(RESULT_OK, resultIntent);
                            finish();
                        }
                    }
                }
        );
    }

    private void makeFabProminent() {
        // Initial animation
        animateFabEntrance();

        // Pulsating animation to draw attention
        startPulsatingAnimation();

        // Show temporary instruction snackbar
        showInitialInstruction();
    }

    private void animateFabEntrance() {
        fab.setScaleX(0);
        fab.setScaleY(0);
        fabLabel.setAlpha(0);

        fab.animate()
                .scaleX(1)
                .scaleY(1)
                .setDuration(800)
                .setInterpolator(new BounceInterpolator())
                .setStartDelay(500)
                .withEndAction(() -> {
                    fabLabel.animate()
                            .alpha(1)
                            .setDuration(500)
                            .start();
                })
                .start();
    }

    private void startPulsatingAnimation() {
        // Scale Animation
        ScaleAnimation scaleAnimation = new ScaleAnimation(
                1.0f, 1.15f, // fromX, toX
                1.0f, 1.15f, // fromY, toY
                Animation.RELATIVE_TO_SELF, 0.5f, // pivotXType, pivotXValue
                Animation.RELATIVE_TO_SELF, 0.5f  // pivotYType, pivotYValue
        );
        scaleAnimation.setDuration(800);
        scaleAnimation.setRepeatCount(Animation.INFINITE);
        scaleAnimation.setRepeatMode(Animation.REVERSE);

        // Alpha Animation
        AlphaAnimation alphaAnimation = new AlphaAnimation(1.0f, 0.7f);
        alphaAnimation.setDuration(800);
        alphaAnimation.setRepeatCount(Animation.INFINITE);
        alphaAnimation.setRepeatMode(Animation.REVERSE);

        // Animation Set
        AnimationSet animationSet = new AnimationSet(true);
        animationSet.addAnimation(scaleAnimation);
        animationSet.addAnimation(alphaAnimation);

        // Start animation
        fab.startAnimation(animationSet);

        // Label animation
        AlphaAnimation labelAnimation = new AlphaAnimation(0.6f, 1.0f);
        labelAnimation.setDuration(1200);
        labelAnimation.setRepeatCount(Animation.INFINITE);
        labelAnimation.setRepeatMode(Animation.REVERSE);
        fabLabel.startAnimation(labelAnimation);
    }

    private void showInitialInstruction() {
        Snackbar.make(fab, "Tap the button to load your data", Snackbar.LENGTH_LONG)
                .setAction("GOT IT", v -> {
                    // Stop animations when user acknowledges
                    fab.clearAnimation();
                    fabLabel.clearAnimation();
                })
                .show();
    }

    private void openFilePicker() {
        // Stop animations when user interacts
        fab.clearAnimation();
        fabLabel.clearAnimation();

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");

        String[] mimeTypes = {
                "application/octet-stream",
                "application/sqlite",
                "application/x-sqlite3",
                "application/vnd.sqlite3"
        };
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        intent.putExtra(Intent.EXTRA_TITLE, "Select Your Data File");

        filePickerLauncher.launch(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Restart animations if they were stopped
        if (fab != null && fab.getAnimation() == null) {
            startPulsatingAnimation();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Clean up animations
        if (fab != null) {
            fab.clearAnimation();
        }
        if (fabLabel != null) {
            fabLabel.clearAnimation();
        }
    }

    @Override
    public void onBackPressed() {
        setResult(RESULT_CANCELED);
        super.onBackPressed();
    }
}